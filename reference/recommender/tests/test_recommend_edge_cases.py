# -*- coding: utf-8 -*-
"""후보가 적을 때, 재방문 예정일을 모를 때."""
import copy

from conftest import simulation_request, small_request, without_api_block


def test_no_candidates_is_not_an_error(client):
    request = small_request(0)
    response = client.post('/recommend', json=request)
    assert response.status_code == 200
    body = response.json()
    assert body['api']['status'] == 'NO_CANDIDATES'
    assert body['recommendations'] == []
    assert body['candidate_count'] == 0
    assert body['visit_count'] == 0
    assert body['warnings']


def test_one_candidate(client):
    body = client.post('/recommend', json=small_request(1)).json()
    assert body['visit_count'] == 1
    assert [pick['bld_id'] for pick in body['recommendations']] == ['TEST-000']
    assert body['clustering']['cluster_count'] == 1
    assert any('1곳' in warning for warning in body['warnings'])


def test_fewer_candidates_than_visit_count(client):
    body = client.post('/recommend', json=small_request(3)).json()
    assert body['visit_count'] == 3
    assert sorted(pick['bld_id'] for pick in body['recommendations']) == ['TEST-000', 'TEST-001', 'TEST-002']
    assert any('3곳' in warning for warning in body['warnings'])


def test_exactly_five_candidates(client):
    body = client.post('/recommend', json=small_request(5)).json()
    assert body['visit_count'] == 5
    assert body['warnings'] == []


def test_visit_count_option_is_respected(client):
    request = small_request(8)
    request['options'] = {'visit_count': 3}
    body = client.post('/recommend', json=request).json()
    assert body['visit_count'] == 3


def test_absent_building_is_first_priority(client):
    """부재 이력이 있는 건물이 점수가 더 높은 건물보다 우선순위가 앞선다 (1단계 규칙 그대로)."""
    body = client.post('/recommend', json=small_request(6)).json()
    absent_pick = [pick for pick in body['recommendations'] if pick['bld_id'] == 'TEST-001']
    assert absent_pick and absent_pick[0]['priority_rank'] == 1


def test_revisit_due_can_be_left_empty(client):
    """실제 DB 에는 재방문 예정일이 없다. revisit_due 를 비워 보내면 False 로 계산하고 그 사실을 알려 준다."""
    request = small_request(6)
    for candidate in request['candidates']:
        del candidate['revisit_due']
    body = client.post('/recommend', json=request).json()
    assert body['api']['status'] == 'OK'
    assert body['api']['revisit_due_provided'] is False
    assert body['api']['notes'] and '재방문 예정일' in body['api']['notes'][0]

    with_false = client.post('/recommend', json=small_request(6)).json()
    assert without_api_block(body) == without_api_block(with_false)


def test_dropping_revisit_due_changes_only_what_it_should(client):
    """가상 기록의 revisit_due 를 지우면 (= 실시간 DB 조건) 결과가 달라질 수 있다. 달라지더라도 5곳은 나온다."""
    request = copy.deepcopy(simulation_request('guro'))
    for candidate in request['candidates']:
        candidate.pop('revisit_due', None)
    body = client.post('/recommend', json=request).json()
    assert body['visit_count'] == 5
    assert body['api']['revisit_due_provided'] is False
