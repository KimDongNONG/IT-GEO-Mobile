# -*- coding: utf-8 -*-
"""잘못된 입력 · 한도 초과 · 시간 초과."""
import time

import pytest

from app import main as api_main
from app import service
from conftest import small_request


def assert_error(response, status_code, code):
    assert response.status_code == status_code
    body = response.json()
    assert body['error']['code'] == code
    assert body['error']['message']
    return body['error']


def test_missing_target_date(client):
    request = small_request(3)
    del request['target_date']
    error = assert_error(client.post('/recommend', json=request), 422, 'INVALID_REQUEST')
    assert any('target_date' in detail for detail in error['details'])


def test_bad_date_format(client):
    request = small_request(3)
    request['target_date'] = '2026/12/01'
    assert_error(client.post('/recommend', json=request), 422, 'INVALID_REQUEST')


def test_missing_start_point(client):
    request = small_request(3)
    del request['start_point']
    assert_error(client.post('/recommend', json=request), 422, 'INVALID_REQUEST')


def test_candidate_without_coordinates(client):
    request = small_request(3)
    del request['candidates'][1]['lat']
    error = assert_error(client.post('/recommend', json=request), 422, 'INVALID_REQUEST')
    assert any('candidates.1.lat' in detail for detail in error['details'])


def test_coordinates_outside_korea(client):
    request = small_request(3)
    request['candidates'][0]['lat'] = 0.0
    assert_error(client.post('/recommend', json=request), 422, 'INVALID_REQUEST')


def test_score_out_of_range(client):
    request = small_request(3)
    request['candidates'][0]['saved_score'] = 140
    assert_error(client.post('/recommend', json=request), 422, 'INVALID_REQUEST')


def test_negative_absent_count(client):
    request = small_request(3)
    request['candidates'][0]['absent_count'] = -1
    assert_error(client.post('/recommend', json=request), 422, 'INVALID_REQUEST')


def test_visit_count_zero(client):
    request = small_request(3)
    request['options'] = {'visit_count': 0}
    assert_error(client.post('/recommend', json=request), 422, 'INVALID_REQUEST')


def test_unknown_field_is_rejected(client):
    request = small_request(3)
    request['candidates'][0]['owner_name'] = '홍길동'
    assert_error(client.post('/recommend', json=request), 422, 'INVALID_REQUEST')


def test_same_building_twice(client):
    """같은 건물이 두 번 들어오면 1단계 함수가 거절한다 (400)."""
    request = small_request(3)
    request['candidates'][2]['bld_id'] = request['candidates'][0]['bld_id']
    error = assert_error(client.post('/recommend', json=request), 400, 'INVALID_REQUEST')
    assert '두 번' in error['message']


def test_body_is_not_json(client):
    response = client.post('/recommend', content='not json', headers={'Content-Type': 'application/json'})
    assert_error(response, 422, 'INVALID_REQUEST')


def test_too_many_candidates(client, monkeypatch):
    monkeypatch.setattr(api_main.settings, 'max_candidates', 4)
    assert_error(client.post('/recommend', json=small_request(5)), 413, 'TOO_MANY')


def test_timeout_returns_504(client, monkeypatch):
    """계산이 제한 시간을 넘기면 504 TIMEOUT 을 돌려준다."""
    def slow_recommendation(request_model, max_candidates):
        time.sleep(0.5)
        return {}

    monkeypatch.setattr(service, 'run_recommendation', slow_recommendation)
    monkeypatch.setattr(api_main.settings, 'timeout_seconds', 0.05)
    assert_error(client.post('/recommend', json=small_request(3)), 504, 'TIMEOUT')


def test_unexpected_error_hides_details(monkeypatch):
    """예상하지 못한 오류는 500 으로 돌려주고, 안쪽 오류 글자는 응답에 싣지 않는다."""
    from fastapi.testclient import TestClient

    def broken_recommendation(request_model, max_candidates):
        raise RuntimeError('secret-internal-detail')

    monkeypatch.setattr(service, 'run_recommendation', broken_recommendation)
    quiet_client = TestClient(api_main.app, raise_server_exceptions=False)
    response = quiet_client.post('/recommend', json=small_request(3))
    error = assert_error(response, 500, 'INTERNAL_ERROR')
    assert 'secret-internal-detail' not in str(error)


@pytest.mark.parametrize('method', ['get', 'put', 'delete'])
def test_recommend_accepts_post_only(client, method):
    assert getattr(client, method)('/recommend').status_code == 405
