# -*- coding: utf-8 -*-
"""방문 추천 3종 (업무 규칙).

A  점수순            : 규칙. 저장 당시 환산 점수가 높은 순.
B  거리 중심         : 규칙. 직전에 방문한 묶음의 중심(없으면 구청)에서 가까운 순.
C  공간 군집화 + 규칙 : scikit-learn K-means 로 나눈 군집 위에 업무 규칙을 얹는다. ← 최종 추천 방식
     1순위 고정 → 1km 안의 재방문·부재 이력·90점 이상 → 같은 군집 우선순위순 → 1km 안 다른 군집 → (부족하면) 가까운 순 보충

"군집화"와 "우선순위 규칙"은 서로 다른 일이고, 파일도 나눠 뒀다.
  spatial_clustering.py  좌표만 보고 "어느 건물들이 서로 가까운 동네인가"를 나눈다. 점수 · 부재 이력은 보지 않는다.
  priority_rules.py      "누구부터 가야 하나"를 정한다. 좌표는 보지 않는다.
  recommend.py (이 파일) 둘을 합쳐 하루치 방문 목록을 만든다.
C 는 규칙으로 1순위를 정한 다음, 군집을 "1순위와 같은 날 묶어 갈 만한 건물"을 찾는 데만 쓴다.

거리는 전부 위경도 직선거리다 (도로 거리 · 이동시간 아님).

이 파일을 읽는 순서
  1. 추천 A · B           recommend_by_score · recommend_by_distance
  2. 추천 C               recommend_by_cluster_and_rules  (군집 결과를 받아서 규칙만 적용)
  3. 한 번에               recommend_all                   (군집화 → A · B · C)
  4. 비교 수치             metrics
"""
import collections
import math

import common
import priority_rules
import spatial_clustering

METHODS = [('A', '점수순', '규칙'), ('B', '거리 중심', '규칙'), ('C', '공간 군집화 + 업무 규칙', '비지도 군집화(K-means) + 규칙')]
METHOD_NAME = dict((code, name) for code, name, _kind in METHODS)
METHOD_KIND = dict((code, kind) for code, _name, kind in METHODS)

# 추천 1곳 = (건물 줄, 어느 단계에서 골랐는지, 사유 글)
Pick = collections.namedtuple('Pick', ['row', 'step', 'reason'])

# 추천 C 의 규칙에 쓰는 숫자
RuleSettings = collections.namedtuple('RuleSettings', [
    'radius_m',        # 1순위 건물에서 이 거리 안을 "가까운 곳"으로 본다. 1000
    'high_score',      # 이 점수 이상이면 급한 건물로 본다. 90
])

STEP_FIRST = 'C1 1순위 고정'
STEP_NEAR_URGENT = 'C2 반경 안 우선'
STEP_SAME_CLUSTER = 'C3 같은 군집'
STEP_NEAR_OTHER_CLUSTER = 'C4 반경 안 다른 군집'
STEP_SUPPLEMENT = 'C5 보충'


def rule_settings_from_config(cfg, radius_m=None):
    """설정 파일에서 규칙 숫자를 꺼낸다. radius_m 을 주면 반경만 그 값으로 바꾼다 (민감도 비교용)."""
    recommend_settings = cfg['recommend']
    return RuleSettings(radius_m=radius_m if radius_m is not None else recommend_settings['radius_m'],
                        high_score=recommend_settings['high_score'])


def backend_in_use(cfg):
    """설정에 적힌 K-means 구현 이름."""
    return cfg['recommend']['kmeans_backend']


# ======================================================================
# 1. 추천 A · B (규칙만)
# ======================================================================
def recommend_by_score(rows, visit_count):
    """A 점수순 : 저장 당시 점수가 높은 순으로 visit_count 곳."""
    by_score = sorted(rows, key=priority_rules.score_key)
    picks = []
    for position, row in enumerate(by_score[:visit_count]):
        rank = position + 1
        picks.append(Pick(row, 'A%d' % rank, '저장 점수 %d점 (점수순 %d위)' % (row['saved_display'], rank)))
    return picks


def recommend_by_distance(rows, visit_count, anchor):
    """B 거리 중심 : 기준점(직전 방문 묶음 중심, 없으면 구청)에서 가까운 순으로 visit_count 곳."""
    by_distance = sorted(rows, key=lambda row: (common.dist_km(anchor, row), row['bld_id']))
    picks = []
    for position, row in enumerate(by_distance[:visit_count]):
        rank = position + 1
        reason = '%s에서 직선 %.2fkm (가까운 순 %d위)' % (anchor['name'], common.dist_km(anchor, row), rank)
        picks.append(Pick(row, 'B%d' % rank, reason))
    return picks


# ======================================================================
# 2. 추천 C (군집 결과 + 업무 규칙)
# ======================================================================
def recommend_by_cluster_and_rules(rows, visit_count, rule_settings, clustering):
    """C 공간 군집화 + 업무 규칙 → 추천 목록 (고른 순서).

    rows           후보 건물 줄 목록. 줄마다 priority_rank 가 적혀 있어야 한다
    visit_count    고를 건물 수
    rule_settings  RuleSettings (반경, 고득점 기준)
    clustering     spatial_clustering.cluster_buildings 의 결과. 여기서는 "어느 건물이 어느 군집인지"만 읽는다

    C1  우선순위 1위는 무조건 넣는다.
    C2  1순위에서 반경 안(기본 1km)이면서 급한 건물 : 재방문할 때가 됨 · 부재 이력 · 90점 이상
    C3  1순위와 같은 군집
    C4  반경 안의 다른 군집
    C5  그래도 모자라면 1순위에서 가까운 순으로 채운다
    단계 안에서는 언제나 우선순위순. 앞 단계에서 고른 건물은 건너뛴다."""
    radius_km = rule_settings.radius_m / 1000.0
    cluster_of = clustering.cluster_id_by_bld_id

    by_priority = priority_rules.sort_by_priority(rows)
    first = by_priority[0]

    def km_from_first(row):
        return common.dist_km(first, row)

    picks = [Pick(first, STEP_FIRST, '우선순위 1위 (' + priority_rules.describe_priority(first) + ')')]
    picked_ids = set([first['bld_id']])

    def add_step(candidates, step, describe):
        """candidates 를 순서대로, 아직 안 고른 건물만, visit_count 곳이 찰 때까지 넣는다."""
        for row in candidates:
            if len(picks) >= visit_count:
                return
            if row['bld_id'] in picked_ids:
                continue
            picked_ids.add(row['bld_id'])
            picks.append(Pick(row, step, describe(row)))

    # C2 반경 안의 급한 건물
    near_and_urgent = []
    for row in by_priority:
        if km_from_first(row) <= radius_km and priority_rules.is_urgent(row, rule_settings.high_score):
            near_and_urgent.append(row)
    add_step(near_and_urgent, STEP_NEAR_URGENT,
             lambda row: '1순위에서 직선 %.2fkm, %s' % (km_from_first(row), priority_rules.describe_priority(row)))

    # C3 1순위와 같은 군집
    first_cluster_id = cluster_of[first['bld_id']]
    same_cluster = [row for row in by_priority if cluster_of[row['bld_id']] == first_cluster_id]
    add_step(same_cluster, STEP_SAME_CLUSTER,
             lambda row: '1순위와 같은 군집(%d번), 우선순위 %d위, 직선 %.2fkm'
                         % (cluster_of[row['bld_id']], row['priority_rank'], km_from_first(row)))

    # C4 반경 안의 다른 군집
    within_radius = [row for row in by_priority if km_from_first(row) <= radius_km]
    add_step(within_radius, STEP_NEAR_OTHER_CLUSTER,
             lambda row: '1순위에서 직선 %.2fkm (군집 %d번), 우선순위 %d위'
                         % (km_from_first(row), cluster_of[row['bld_id']], row['priority_rank']))

    # C5 보충 : 반경 밖이라도 가까운 순
    nearest_first = sorted(by_priority, key=lambda row: (km_from_first(row), row['bld_id']))
    add_step(nearest_first, STEP_SUPPLEMENT,
             lambda row: '보충: 반경 밖에서 1순위와 가장 가까운 곳 (직선 %.2fkm)' % km_from_first(row))
    return picks


# ======================================================================
# 3. 한 번에 : 군집화 → A · B · C
# ======================================================================
def cluster_candidates(rows, cfg, random_name='', backend=None):
    """후보 건물을 군집으로 나눈다 (K 는 후보 수 ÷ 하루 방문 수) → ClusteringResult.
    backend 를 주지 않으면 설정 파일의 구현(scikit-learn)을 쓴다."""
    kmeans_settings = spatial_clustering.settings_from_config(cfg, backend)
    cluster_count = spatial_clustering.choose_cluster_count(len(rows), cfg['recommend']['per_day'])
    return spatial_clustering.cluster_buildings(rows, cluster_count, kmeans_settings, random_name)


def recommend_all(rows, visit_count, cfg, random_name, anchor, radius_m=None, backend=None):
    """→ ({'A': 추천 목록, 'B': 추천 목록, 'C': 추천 목록}, C 가 쓴 군집 결과). 목록은 고른 순서.

    rows         후보 건물 줄 (priority_rank 포함)
    visit_count  고를 건물 수
    random_name  직접 구현 K-means(비교용)의 난수 이름. scikit-learn 은 쓰지 않는다
    anchor       B 의 기준점 (직전 방문 묶음 중심 또는 구청)"""
    visit_count = min(visit_count, len(rows))
    clustering = cluster_candidates(rows, cfg, random_name, backend)
    rule_settings = rule_settings_from_config(cfg, radius_m)
    picks_by_method = {
        'A': recommend_by_score(rows, visit_count),
        'B': recommend_by_distance(rows, visit_count, anchor),
        'C': recommend_by_cluster_and_rules(rows, visit_count, rule_settings, clustering),
    }
    return picks_by_method, clustering


# ======================================================================
# 4. 비교 수치
# ======================================================================
def _pairwise_km(rows):
    """모든 건물 쌍의 직선거리."""
    distances = []
    for index, row in enumerate(rows):
        for other in rows[index + 1:]:
            distances.append(common.dist_km(row, other))
    return distances


def metrics(picked_rows, start):
    """한 묶음의 비교 수치 (직선거리 기준) → (방문 순서로 놓은 건물 목록, 수치).

    방문 순서는 common.route_order : 출발점에서 가까운 곳부터 잇고(최근접) 교차하는 구간을 풀어 준다(2-opt).
    최적 동선을 보장하지는 않는다. 도로 거리 · 이동시간도 아니다."""
    ordered = common.route_order(start, picked_rows)
    count = len(ordered)
    pair_km = _pairwise_km(ordered)
    saved_scores = [row['saved_display'] for row in ordered]
    return ordered, {
        'n': count,
        'route_km_from_office': round(common.path_km(start, ordered), 3),
        'route_km_between': round(common.path_km(ordered[0], ordered[1:]), 3) if count > 1 else 0.0,
        'max_pair_km': round(max(pair_km), 3) if pair_km else 0.0,
        'mean_saved_display': round(math.fsum(saved_scores) / float(count), 2),
        'min_saved_display': min(saved_scores),
        'n_revisit_due': sum(row['revisit_due'] for row in ordered),
        'n_revisit_needed': sum(row['revisit_needed'] for row in ordered),
        'n_absent_history': sum(1 for row in ordered if row['n_absent'] > 0),
        'n_score_90plus': sum(1 for row in ordered if row['saved_display'] >= 90),
        'top_priority_included': int(any(row['priority_rank'] == 1 for row in ordered)),
    }
