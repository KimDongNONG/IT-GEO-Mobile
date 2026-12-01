# -*- coding: utf-8 -*-
"""직접 구현한 K-means (11월 24일 버전). 지금은 비교용으로만 남겨 둔다.

실제 추천은 scikit-learn 을 쓴다 (spatial_clustering.py).
이 파일은 "scikit-learn 으로 바꾸기 전에는 어떤 결과였는지"를 다시 계산해 보려고 그대로 둔 것이다.
(scripts/compare_kmeans_backends.py 가 두 구현을 나란히 돌린다)

알고리즘은 scikit-learn 과 같은 종류다.
  시작점  k-means++ : 이미 고른 중심에서 먼 점일수록 다음 중심으로 뽑힐 확률이 높다
  반복    ① 점마다 가장 가까운 중심에 배정 ② 중심을 자기 군집의 평균 위치로 옮김
  종료    배정이 직전과 똑같으면 끝. 아니면 max_iter 번에서 멈춘다
  선택    시작점을 n_init 번 바꿔 돌려 inertia(군집 안 거리 제곱의 합)가 가장 작은 결과
난수만 다르다. 여기서는 파이썬 기본 난수(common.Rng)를, scikit-learn 은 numpy 난수를 쓴다.
그래서 시드 숫자가 같아도 뽑히는 시작점이 다르고, 결과가 달라질 수 있다.
"""
import math

INERTIA_TIE_MARGIN = 1e-9          # 이보다 작은 차이는 같은 값으로 본다 (먼저 나온 결과를 유지)


def squared_distance(a, b):
    """두 점 사이 거리의 제곱. 크기 비교만 하면 되므로 제곱근은 구하지 않는다."""
    return (a[0] - b[0]) ** 2 + (a[1] - b[1]) ** 2


def _random_index(rng, count):
    """0 ~ count-1 중 하나."""
    return min(count - 1, int(rng.u() * count))


def _choose_start_centers(points, k, rng):
    """k-means++ : 시작 중심 k 개를 서로 멀리 떨어지게 고른다."""
    count = len(points)
    centers = [points[_random_index(rng, count)]]
    while len(centers) < k:
        # 점마다 : 가장 가까운 중심까지의 거리 제곱
        distance_to_nearest = []
        for point in points:
            nearest = min(squared_distance(point, center) for center in centers)
            distance_to_nearest.append(nearest)
        total = math.fsum(distance_to_nearest)
        if total <= 0:
            # 모든 점이 이미 중심과 겹친다 (같은 좌표가 많을 때) → 아무 점이나
            centers.append(points[_random_index(rng, count)])
            continue

        # 거리 제곱에 비례하는 확률로 한 점을 뽑는다 (룰렛 방식)
        threshold = rng.u() * total
        chosen_index = count - 1
        running_sum = 0.0
        for index in range(count):
            running_sum += distance_to_nearest[index]
            if threshold < running_sum:
                chosen_index = index
                break
        centers.append(points[chosen_index])
    return centers


def _nearest_center_index(point, centers):
    """point 와 가장 가까운 중심의 번호. 거리가 같으면 번호가 작은 쪽."""
    best_index = 0
    best_distance = squared_distance(point, centers[0])
    for index in range(1, len(centers)):
        distance = squared_distance(point, centers[index])
        if distance < best_distance:
            best_index = index
            best_distance = distance
    return best_index


def mean_point(points):
    count = len(points)
    mean_x = math.fsum(point[0] for point in points) / count
    mean_y = math.fsum(point[1] for point in points) / count
    return (mean_x, mean_y)


def _run_once(points, k, rng, max_iter):
    """시작점을 한 번 골라 끝까지 돌린다 → (점마다 군집 번호, inertia, 반복 횟수, 중심 목록)."""
    centers = _choose_start_centers(points, k, rng)
    labels = None
    iterations = 0
    for _iteration in range(max_iter):
        new_labels = [_nearest_center_index(point, centers) for point in points]
        if new_labels == labels:
            break
        labels = new_labels
        iterations += 1
        for cluster_index in range(k):
            members = [point for point, label in zip(points, labels) if label == cluster_index]
            if members:                       # 빈 군집이면 중심을 그대로 둔다
                centers[cluster_index] = mean_point(members)

    inertia = math.fsum(squared_distance(point, centers[label]) for point, label in zip(points, labels))
    return labels, inertia, iterations, centers


def fit(points, k, rng, n_init, max_iter):
    """시작점을 n_init 번 바꿔 돌려 inertia 가 가장 작은 결과를 돌려준다.
    → (점마다 군집 번호(0부터), inertia, 그 결과의 반복 횟수, 중심 목록)"""
    best = None
    for _attempt in range(n_init):
        labels, inertia, iterations, centers = _run_once(points, k, rng, max_iter)
        if best is None or inertia < best[1] - INERTIA_TIE_MARGIN:
            best = (labels, inertia, iterations, list(centers))
    return best
