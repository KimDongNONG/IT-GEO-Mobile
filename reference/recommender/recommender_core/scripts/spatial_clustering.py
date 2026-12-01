# -*- coding: utf-8 -*-
"""공간 군집화 : 건물 좌표만 보고 "서로 가까운 동네"로 나눈다.

이 파일에는 업무 규칙이 없다. 점수 · 부재 · 재방문은 보지 않는다. (그건 priority_rules.py 와 recommend.py 가 한다)
머신러닝인 부분은 이 파일의 K-means 하나뿐이고, 정답을 보고 배우는 지도학습이 아니다.

하는 일 세 가지
  1. 전처리     위도 · 경도 → 미터 좌표            project_buildings
  2. K 정하기   후보 수 ÷ 하루 방문 수 (올림)        choose_cluster_count
  3. 군집화     scikit-learn KMeans                cluster_buildings

입력   buildings : dict 목록. 건물마다 'bld_id', 'lat', 'lng' 칸이 있어야 한다.
출력   ClusteringResult (아래 설명)

노트북(notebooks/)과 추천 프로그램(recommend.py, visit_recommender.py)이 모두 이 파일의 같은 함수를 부른다.
"""
import collections
import math

import common
import legacy_kmeans

METERS_PER_LAT_DEGREE = 110540.0
METERS_PER_LNG_DEGREE_AT_EQUATOR = 111320.0

BACKEND_SKLEARN = 'sklearn'        # 실제 추천에 쓰는 구현
BACKEND_LEGACY = 'builtin'         # 11월 24일의 직접 구현 (비교용)

# K-means 설정. config/simulation_config.json 의 recommend 부분에서 읽는다
KMeansSettings = collections.namedtuple('KMeansSettings', [
    'backend',          # 'sklearn' 또는 'builtin'
    'init',             # 시작점 고르는 방법. 'k-means++'
    'n_init',           # 시작점을 몇 번 바꿔 돌릴지. 10
    'max_iter',         # 한 번 돌릴 때 최대 반복 수. 300
    'random_state',     # scikit-learn 난수 시드. 202611
    'legacy_seed',      # 직접 구현이 쓰던 시드 (비교용으로만 쓴다)
])

# 군집 하나의 요약
ClusterCenter = collections.namedtuple('ClusterCenter', [
    'cluster_id',       # 1부터
    'x_m', 'y_m',       # 중심의 미터 좌표 (건물들의 가운데가 원점)
    'lat', 'lng',       # 중심의 위도 · 경도
    'size',             # 이 군집의 건물 수
])

# 군집화 결과
ClusteringResult = collections.namedtuple('ClusteringResult', [
    'cluster_count',            # K
    'cluster_ids',              # 건물 순서대로 군집 번호 (1부터)
    'cluster_id_by_bld_id',     # {bld_id: 군집 번호}
    'centers',                  # [ClusterCenter, …] 군집 번호순
    'inertia',                  # 건물마다 자기 군집 중심까지 거리(m) 제곱의 합. 작을수록 촘촘하다
    'iterations',               # 가장 좋았던 실행이 몇 번 반복하고 끝났는지
    'backend',                  # 실제로 쓴 구현
])


# ======================================================================
# 1. 전처리 : 위도 · 경도 → 미터 좌표
# ======================================================================
class MeterProjection(object):
    """작은 지역을 평면으로 보고 위경도를 미터로 바꾼다.

    K-means 는 "거리"를 재야 하는데 위도 1도와 경도 1도는 실제 길이가 다르다.
    (서울에서 위도 1도 ≈ 110.5km, 경도 1도 ≈ 88km)
    그래서 건물들의 가운데를 (0, 0) 으로 놓고 동서(x) · 남북(y)을 미터로 바꾼다."""

    def __init__(self, center_lat, center_lng):
        self.center_lat = center_lat
        self.center_lng = center_lng
        self.meters_per_lng_degree = METERS_PER_LNG_DEGREE_AT_EQUATOR * math.cos(math.radians(center_lat))

    def to_xy(self, lat, lng):
        x = (lng - self.center_lng) * self.meters_per_lng_degree
        y = (lat - self.center_lat) * METERS_PER_LAT_DEGREE
        return (x, y)

    def to_lat_lng(self, x, y):
        lat = self.center_lat + y / METERS_PER_LAT_DEGREE
        lng = self.center_lng + x / self.meters_per_lng_degree
        return (lat, lng)


def project_buildings(buildings):
    """→ (MeterProjection, 건물 순서대로 (x, y) 미터 좌표 목록).

    좌표만 쓰는 이유 : 군집의 목적이 "하루에 묶어 갈 동네"를 나누는 것이라서다.
    점수까지 넣으면 멀리 떨어진 고득점 건물끼리 한 군집이 될 수 있다."""
    count = len(buildings)
    center_lat = math.fsum(building['lat'] for building in buildings) / count
    center_lng = math.fsum(building['lng'] for building in buildings) / count
    projection = MeterProjection(center_lat, center_lng)

    points = []
    for building in buildings:
        points.append(projection.to_xy(building['lat'], building['lng']))
    return projection, points


# ======================================================================
# 2. K 정하기
# ======================================================================
def choose_cluster_count(building_count, per_day):
    """군집 수 K = 후보 수 ÷ 하루 방문 수 (올림). 군집 하나가 대략 하루치가 되게 한다.
    예) 후보 23곳, 하루 5곳 → K = 5.  후보보다 많을 수는 없고 최소 1."""
    cluster_count = int(math.ceil(building_count / float(per_day)))
    return max(1, min(building_count, cluster_count))


# ======================================================================
# 3. 군집화
# ======================================================================
def settings_from_config(cfg, backend=None):
    """설정 파일(cfg)에서 K-means 설정을 꺼낸다. backend 를 주면 그 구현으로 바꿔서 돌려준다."""
    recommend_settings = cfg['recommend']
    return KMeansSettings(
        backend=backend or recommend_settings['kmeans_backend'],
        init=recommend_settings['kmeans_init'],
        n_init=recommend_settings['kmeans_n_init'],
        max_iter=recommend_settings['kmeans_max_iter'],
        random_state=recommend_settings['kmeans_random_state'],
        legacy_seed=cfg['seed'])


def sklearn_available():
    try:
        import sklearn  # noqa: F401
        return True
    except ImportError:
        return False


def library_versions():
    """지금 실행 중인 파이썬과 라이브러리 버전 (보고서와 결과 파일에 남긴다)."""
    import platform
    import sys
    versions = {'python': platform.python_version(), 'python_executable': sys.executable, 'platform': platform.platform()}
    for module_name in ('sklearn', 'numpy', 'scipy', 'pandas', 'matplotlib'):
        try:
            module = __import__(module_name)
            versions[module_name] = module.__version__
        except ImportError:
            versions[module_name] = None
    return versions


def _fit_sklearn(points, cluster_count, settings):
    """scikit-learn KMeans 를 돌린다 → (점마다 군집 번호(0부터), 중심 목록, inertia, 반복 횟수).

    KMeans 가 하는 일
      1) k-means++ 로 시작 중심 K 개를 고른다 (서로 멀리 떨어지게)
      2) 점마다 가장 가까운 중심에 배정하고, 중심을 자기 군집의 평균 위치로 옮기기를 반복한다
      3) 1) ~ 2) 를 시작점을 바꿔 n_init 번 하고, inertia 가 가장 작은 결과를 고른다
    random_state 를 고정했으므로 같은 입력이면 늘 같은 결과가 나온다."""
    try:
        import numpy
        from sklearn.cluster import KMeans
    except ImportError:
        raise RuntimeError('scikit-learn 이 설치돼 있지 않습니다. 가상환경에서 "pip install -r requirements.txt" 를 먼저 실행하세요. '
                           '(자동으로 다른 구현으로 바꾸지 않습니다. 결과가 달라지기 때문입니다)')

    point_array = numpy.array(points, dtype=numpy.float64)
    model = KMeans(n_clusters=cluster_count,
                   init=settings.init,
                   n_init=settings.n_init,
                   max_iter=settings.max_iter,
                   random_state=settings.random_state)
    model.fit(point_array)

    labels = [int(label) for label in model.labels_]
    centers = [(float(center[0]), float(center[1])) for center in model.cluster_centers_]
    return labels, centers, float(model.inertia_), int(model.n_iter_)


def _fit_legacy(points, cluster_count, settings, random_name):
    """직접 구현한 K-means (비교용). random_name 은 난수 이름이다 (추천 시점마다 다른 이름을 줬었다)."""
    rng = common.Rng(settings.legacy_seed, 'kmeans|' + random_name)
    labels, inertia, iterations, centers = legacy_kmeans.fit(points, cluster_count, rng, settings.n_init, settings.max_iter)
    return labels, centers, inertia, iterations


def _stable_cluster_numbers(labels, buildings):
    """{K-means 가 붙인 번호: 새 번호(1부터)}. 순서 = 군집 안에서 가장 작은 bld_id 가 작은 군집부터.

    K-means 가 붙이는 번호는 시작점에 따라 달라지고 아무 뜻이 없다.
    그래서 실행 환경이 달라도 같은 군집에는 같은 번호가 붙도록 다시 매긴다."""
    smallest_bld_id = {}
    for label, building in zip(labels, buildings):
        if label not in smallest_bld_id or building['bld_id'] < smallest_bld_id[label]:
            smallest_bld_id[label] = building['bld_id']

    labels_in_order = sorted(smallest_bld_id, key=lambda label: smallest_bld_id[label])
    new_number = {}
    for position, label in enumerate(labels_in_order):
        new_number[label] = position + 1
    return new_number


def cluster_buildings(buildings, cluster_count, settings, random_name=''):
    """건물들을 cluster_count 개 군집으로 나눈다 → ClusteringResult.

    buildings     dict 목록 ('bld_id', 'lat', 'lng')
    cluster_count K. 보통 choose_cluster_count 로 정한다
    settings      KMeansSettings
    random_name   직접 구현(비교용)만 쓴다. scikit-learn 은 settings.random_state 만 쓴다"""
    projection, points = project_buildings(buildings)

    if cluster_count <= 1:
        # 군집이 하나면 나눌 것이 없다. 중심은 원점(건물들의 가운데)이다
        labels = [0] * len(buildings)
        centers = [(0.0, 0.0)]
        inertia = math.fsum(legacy_kmeans.squared_distance(point, (0.0, 0.0)) for point in points)
        iterations = 0
    elif settings.backend == BACKEND_SKLEARN:
        labels, centers, inertia, iterations = _fit_sklearn(points, cluster_count, settings)
    elif settings.backend == BACKEND_LEGACY:
        labels, centers, inertia, iterations = _fit_legacy(points, cluster_count, settings, random_name)
    else:
        raise ValueError('kmeans_backend 는 sklearn 또는 builtin 이어야 합니다: %r' % (settings.backend,))

    new_number = _stable_cluster_numbers(labels, buildings)
    cluster_ids = [new_number[label] for label in labels]

    cluster_id_by_bld_id = {}
    for building, cluster_id in zip(buildings, cluster_ids):
        cluster_id_by_bld_id[building['bld_id']] = cluster_id

    size_by_cluster_id = collections.Counter(cluster_ids)
    center_list = []
    for label, new_cluster_id in new_number.items():
        x, y = centers[label]
        lat, lng = projection.to_lat_lng(x, y)
        center_list.append(ClusterCenter(new_cluster_id, x, y, lat, lng, size_by_cluster_id[new_cluster_id]))
    center_list.sort(key=lambda center: center.cluster_id)

    return ClusteringResult(cluster_count=cluster_count,
                            cluster_ids=cluster_ids,
                            cluster_id_by_bld_id=cluster_id_by_bld_id,
                            centers=center_list,
                            inertia=inertia,
                            iterations=iterations,
                            backend=settings.backend)


def cluster_size_spread(clustering):
    """군집 크기가 얼마나 고른지 → dict(min, max, mean, std). std 가 작을수록 크기가 비슷하다."""
    sizes = [center.size for center in clustering.centers]
    count = len(sizes)
    mean_size = math.fsum(sizes) / count
    variance = math.fsum((size - mean_size) ** 2 for size in sizes) / count
    return {'min': min(sizes), 'max': max(sizes), 'mean': round(mean_size, 2), 'std': round(math.sqrt(variance), 3)}
