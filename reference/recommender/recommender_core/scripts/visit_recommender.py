# -*- coding: utf-8 -*-
"""방문 리스트 추천 함수 (입력 dict → 출력 dict).

최종 추천 방식 = scikit-learn K-means 공간 군집화 + 방문 이력을 활용한 규칙 기반 우선순위 선정.

이 파일은 "바깥에서 부르는 입구"다. 시뮬레이션의 표(World)를 몰라도 쓸 수 있게,
입력과 출력을 JSON 으로 바꿀 수 있는 dict 로 정해 뒀다. 나중에 Java 나 FastAPI 서버가 그대로 부를 수 있다.
(이번 단계에서는 서버 연동 · API 구현을 하지 않는다. 함수와 명령줄 실행만 있다)

안에서 하는 일은 시뮬레이션과 같은 함수를 그대로 부르는 것이다.
  1. priority_rules.assign_priority_rank          업무 규칙으로 우선순위를 매긴다
  2. recommend.cluster_candidates                 좌표를 미터로 바꿔 scikit-learn K-means 로 군집을 나눈다
  3. recommend.recommend_by_cluster_and_rules     군집 + 규칙으로 방문할 곳을 고른다 (C1 ~ C5)
  4. recommend.metrics                            출발점에서 방문 순서를 정하고 직선거리를 잰다

파이썬에서 부르기
    import visit_recommender
    response = visit_recommender.recommend_visit_list(request)

명령줄에서 부르기 (Java 는 이 방법으로 부를 수 있다)
    python scripts/visit_recommender.py --input examples/request_20261201_guro.json --output response.json

입력 (request)
    {
      "request_id": "아무 글자 (선택, 응답에 그대로 돌려준다)",
      "target_date": "2026-12-01",
      "start_point": {"name": "구로구청", "lat": 37.4954, "lng": 126.8874},
      "options": {"visit_count": 5, "radius_m": 1000, "high_score": 90},     ← 선택. 없으면 설정 파일 값
      "candidates": [
        {"bld_id": "…", "lat": 37.49, "lng": 126.88,
         "saved_score": 92,            저장 당시 환산 점수 (화면에 보이는 점수)
         "saved_raw_score": 61.25,     저장 당시 계산 점수 (선택. 동점을 가를 때만 쓴다)
         "absent_count": 1,            지금까지 부재였던 횟수
         "revisit_needed": true,       상태가 '재방문 필요'인가
         "revisit_due": true}          재방문할 때가 됐는가 (재방문 기간의 첫날 ≤ 방문 예정일)
      ]
    }
  후보(candidates)는 부르는 쪽이 미리 골라서 넘긴다 : 보관함에 있고, 완료 · 거부 · 보류가 아니고,
  다른 리스트에 담겨 방문을 기다리는 중이 아닌 건물. 이 함수는 후보를 더 걸러 내지 않는다.

출력 (response) : 아래 recommend_visit_list 설명과 examples/response_*.json 참고.
"""
import argparse
import io
import json
import sys

import common
import priority_rules
import recommend
import spatial_clustering

ALGORITHM_NAME = 'scikit-learn K-means 공간 군집화 + 방문 이력을 활용한 규칙 기반 우선순위 선정'
DISTANCE_BASIS = '위경도 직선거리 (도로 거리·이동시간 아님)'

REQUIRED_CANDIDATE_KEYS = ('bld_id', 'lat', 'lng', 'saved_score', 'absent_count', 'revisit_due')


class InvalidRequest(ValueError):
    """입력이 약속한 모양이 아닐 때."""


# ======================================================================
# 입력 확인 · 변환
# ======================================================================
def _check_request(request):
    if not isinstance(request, dict):
        raise InvalidRequest('request 는 dict 여야 합니다')
    for key in ('target_date', 'start_point', 'candidates'):
        if key not in request:
            raise InvalidRequest('request 에 "%s" 가 없습니다' % key)
    start_point = request['start_point']
    for key in ('lat', 'lng'):
        if key not in start_point:
            raise InvalidRequest('start_point 에 "%s" 가 없습니다' % key)
    candidates = request['candidates']
    if not candidates:
        raise InvalidRequest('candidates 가 비어 있습니다. 추천할 후보가 없습니다')

    seen_ids = set()
    for position, candidate in enumerate(candidates):
        for key in REQUIRED_CANDIDATE_KEYS:
            if candidate.get(key) is None:
                raise InvalidRequest('candidates[%d] 에 "%s" 가 없습니다' % (position, key))
        bld_id = str(candidate['bld_id'])
        if bld_id in seen_ids:
            raise InvalidRequest('같은 건물이 두 번 들어 있습니다: %s' % bld_id)
        seen_ids.add(bld_id)


def _candidate_to_row(candidate):
    """입력의 후보 1곳 → 추천 코드가 쓰는 건물 줄.

    추천 코드는 시뮬레이션에서 쓰던 칸 이름(saved_display, n_absent …)을 그대로 쓴다.
    바깥에는 뜻이 드러나는 이름(saved_score, absent_count …)으로 받고 여기서 한 번만 바꾼다."""
    saved_score = int(candidate['saved_score'])
    saved_raw_score = candidate.get('saved_raw_score')
    if saved_raw_score is None:
        saved_raw_score = saved_score
    return {
        'bld_id': str(candidate['bld_id']),
        'lat': float(candidate['lat']),
        'lng': float(candidate['lng']),
        'saved_display': saved_score,
        'saved_raw': float(saved_raw_score),
        'n_absent': int(candidate['absent_count']),
        'revisit_due': 1 if candidate['revisit_due'] else 0,
        'revisit_needed': 1 if candidate.get('revisit_needed') else 0,
    }


def _options(request, cfg):
    """→ (고를 건물 수, 규칙 숫자). 요청에 없으면 설정 파일 값."""
    options = request.get('options') or {}
    recommend_settings = cfg['recommend']
    visit_count = int(options.get('visit_count', recommend_settings['per_day']))
    if visit_count < 1:
        raise InvalidRequest('visit_count 는 1 이상이어야 합니다')
    rule_settings = recommend.RuleSettings(radius_m=float(options.get('radius_m', recommend_settings['radius_m'])),
                                           high_score=int(options.get('high_score', recommend_settings['high_score'])))
    return visit_count, rule_settings


# ======================================================================
# 출력 만들기
# ======================================================================
def _clusters_output(clustering, rows):
    bld_ids_by_cluster = {}
    for row in rows:
        cluster_id = clustering.cluster_id_by_bld_id[row['bld_id']]
        bld_ids_by_cluster.setdefault(cluster_id, []).append(row['bld_id'])

    clusters = []
    for center in clustering.centers:
        clusters.append({'cluster_id': center.cluster_id,
                         'size': center.size,
                         'center_lat': round(center.lat, 6),
                         'center_lng': round(center.lng, 6),
                         'bld_ids': sorted(bld_ids_by_cluster[center.cluster_id])})
    return clusters


def _recommendations_output(picks, ordered_rows, start_point, clustering):
    pick_by_bld_id = dict((pick.row['bld_id'], pick) for pick in picks)
    recommendations = []
    previous = start_point
    for position, row in enumerate(ordered_rows):
        pick = pick_by_bld_id[row['bld_id']]
        recommendations.append({
            'visit_order': position + 1,
            'bld_id': row['bld_id'],
            'lat': row['lat'],
            'lng': row['lng'],
            'cluster_id': clustering.cluster_id_by_bld_id[row['bld_id']],
            'priority_rank': row['priority_rank'],
            'saved_score': row['saved_display'],
            'absent_count': row['n_absent'],
            'revisit_due': bool(row['revisit_due']),
            'pick_step': pick.step,
            'reason': pick.reason,
            'straight_km_from_previous': round(common.dist_km(previous, row), 3),
        })
        previous = row
    return recommendations


# ======================================================================
# 추천
# ======================================================================
def recommend_visit_list(request, cfg=None):
    """하루치 방문 리스트를 추천한다. request(dict) → response(dict).

    response
      request_id, target_date
      algorithm        이름, K-means 설정, 규칙 숫자, 라이브러리 버전
      candidate_count  후보 수
      visit_count      실제로 고른 수 (후보가 모자라면 요청보다 적다)
      clustering       cluster_count(K), inertia_m2, iterations, clusters[군집 번호 · 건물 수 · 중심 위경도 · 건물 ID]
      recommendations  방문 순서대로. bld_id, 군집 번호, 우선순위, 점수, 부재 횟수, 고른 단계(C1~C5), 사유, 앞 지점에서의 직선거리
      route            출발점, 직선거리 합(km), 거리 기준
      warnings         참고할 점 (없으면 빈 목록)

    같은 request 면 늘 같은 response 가 나온다. 후보를 넣는 순서가 달라도 결과는 같다
    (안에서 우선순위순으로 다시 놓은 뒤 군집화하기 때문이다)."""
    cfg = cfg or common.load_config()
    _check_request(request)
    visit_count, rule_settings = _options(request, cfg)
    warnings = []

    # 1. 업무 규칙 : 우선순위
    rows = [_candidate_to_row(candidate) for candidate in request['candidates']]
    priority_rules.assign_priority_rank(rows)
    if visit_count > len(rows):
        warnings.append('후보가 %d곳뿐이라 %d곳만 추천합니다' % (len(rows), len(rows)))
        visit_count = len(rows)

    # 2. 공간 군집화 (scikit-learn K-means)
    clustering = recommend.cluster_candidates(rows, cfg)

    # 3. 군집 + 규칙으로 고르기
    picks = recommend.recommend_by_cluster_and_rules(rows, visit_count, rule_settings, clustering)

    # 4. 방문 순서와 직선거리
    start_point = {'bld_id': 'START', 'name': request['start_point'].get('name', '출발점'),
                   'lat': float(request['start_point']['lat']), 'lng': float(request['start_point']['lng'])}
    ordered_rows, numbers = recommend.metrics([pick.row for pick in picks], start_point)

    kmeans_settings = spatial_clustering.settings_from_config(cfg)
    versions = spatial_clustering.library_versions()
    return {
        'request_id': request.get('request_id'),
        'target_date': request['target_date'],
        'algorithm': {
            'name': ALGORITHM_NAME,
            'kmeans': {'library': 'scikit-learn', 'init': kmeans_settings.init, 'n_init': kmeans_settings.n_init,
                       'max_iter': kmeans_settings.max_iter, 'random_state': kmeans_settings.random_state,
                       'cluster_count_rule': '후보 수 ÷ %d 올림' % cfg['recommend']['per_day'],
                       'input': '위경도를 미터 좌표로 바꾼 값 (좌표만 사용)'},
            'rules': {'radius_m': rule_settings.radius_m, 'high_score': rule_settings.high_score,
                      'priority': '재방문할 때가 됨 → 부재 이력 → 저장 점수 → 계산 점수 → bld_id'},
            'versions': {'python': versions['python'], 'scikit-learn': versions['sklearn'], 'numpy': versions['numpy']},
        },
        'candidate_count': len(rows),
        'visit_count': len(ordered_rows),
        'clustering': {
            'cluster_count': clustering.cluster_count,
            'inertia_m2': round(clustering.inertia, 1),
            'iterations': clustering.iterations,
            'clusters': _clusters_output(clustering, rows),
        },
        'recommendations': _recommendations_output(picks, ordered_rows, start_point, clustering),
        'route': {
            'start_point': {'name': start_point['name'], 'lat': start_point['lat'], 'lng': start_point['lng']},
            'straight_km_total': numbers['route_km_from_office'],
            'distance_basis': DISTANCE_BASIS,
        },
        'warnings': warnings,
    }


# ======================================================================
# 명령줄 실행
# ======================================================================
def main(argv=None):
    parser = argparse.ArgumentParser(description='IT-GEO 방문 리스트 추천 (scikit-learn K-means + 업무 규칙)')
    parser.add_argument('--input', required=True, help='요청 JSON 파일')
    parser.add_argument('--output', help='응답 JSON 을 쓸 파일. 없으면 화면에 출력')
    arguments = parser.parse_args(argv)

    with io.open(arguments.input, encoding='utf-8') as request_file:
        request = json.load(request_file)
    try:
        response = recommend_visit_list(request)
    except InvalidRequest as error:
        sys.stderr.write('입력 오류: %s\n' % error)
        return 2

    response_text = json.dumps(response, ensure_ascii=False, indent=2) + '\n'
    if arguments.output:
        with io.open(arguments.output, 'w', encoding='utf-8', newline='\n') as response_file:
            response_file.write(response_text)
    else:
        if hasattr(sys.stdout, 'reconfigure'):
            sys.stdout.reconfigure(encoding='utf-8')      # 윈도우 명령창에서도 한글이 깨지지 않게 UTF-8 로 내보낸다
        sys.stdout.write(response_text)
    return 0


if __name__ == '__main__':
    sys.exit(main())
