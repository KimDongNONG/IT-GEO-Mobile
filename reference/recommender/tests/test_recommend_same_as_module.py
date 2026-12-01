# -*- coding: utf-8 -*-
"""POST /recommend 가 1단계 추천 함수와 같은 결과를 내는지."""
import copy

import pytest

from conftest import GU_NAMES, simulation_request, simulation_response, without_api_block


@pytest.mark.parametrize('gu_name', GU_NAMES)
def test_api_equals_direct_module_call(client, core, gu_name):
    """같은 요청을 API 로 보낸 결과 == 1단계 함수를 직접 부른 결과."""
    request = simulation_request(gu_name)
    direct = core.visit_recommender.recommend_visit_list(copy.deepcopy(request))
    response = client.post('/recommend', json=request)
    assert response.status_code == 200
    assert without_api_block(response.json()) == direct


@pytest.mark.parametrize('gu_name', GU_NAMES)
def test_api_reproduces_stage1_december_1_recommendation(client, gu_name):
    """12월 1일(가상 기록 기준) 구별 추천 5곳 : 건물 · 방문 순서 · 군집 · 사유 · 거리가 1단계 결과 파일과 같다."""
    body = client.post('/recommend', json=simulation_request(gu_name)).json()
    expected = simulation_response(gu_name)
    assert len(body['recommendations']) == 5
    assert body['recommendations'] == expected['recommendations']
    assert body['clustering'] == expected['clustering']
    assert body['route'] == expected['route']
    assert body['candidate_count'] == expected['candidate_count']


def test_same_request_gives_same_answer_every_time(client):
    request = simulation_request('guro')
    first = without_api_block(client.post('/recommend', json=request).json())
    for _ in range(4):
        again = without_api_block(client.post('/recommend', json=request).json())
        assert again == first


def test_candidate_order_does_not_change_the_answer(client):
    request = simulation_request('yeongdeungpo')
    reversed_request = copy.deepcopy(request)
    reversed_request['candidates'].reverse()
    first = client.post('/recommend', json=request).json()
    second = client.post('/recommend', json=reversed_request).json()
    assert first['recommendations'] == second['recommendations']


def test_response_has_everything_spring_needs(client):
    body = client.post('/recommend', json=simulation_request('guro')).json()
    first_pick = body['recommendations'][0]
    for key in ('visit_order', 'bld_id', 'cluster_id', 'priority_rank', 'saved_score', 'absent_count',
                'pick_step', 'reason', 'straight_km_from_previous'):
        assert key in first_pick
    assert [pick['visit_order'] for pick in body['recommendations']] == [1, 2, 3, 4, 5]
    assert body['route']['straight_km_total'] > 0
    assert '직선거리' in body['route']['distance_basis']
    assert body['algorithm']['kmeans']['library'] == 'scikit-learn'
    assert body['algorithm']['versions']['scikit-learn']
    assert body['api']['status'] == 'OK'
    assert body['api']['revisit_due_provided'] is True
