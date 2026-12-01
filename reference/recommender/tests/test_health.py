# -*- coding: utf-8 -*-
"""GET /health : 서비스 상태와 버전, 실제로 scikit-learn 을 쓰는지."""
import sklearn


def test_health_is_up(client):
    response = client.get('/health')
    assert response.status_code == 200
    assert response.json()['status'] == 'UP'


def test_health_reports_library_versions(client):
    body = client.get('/health').json()
    assert body['versions']['scikit-learn'] == sklearn.__version__
    assert body['versions']['python'].startswith('3.')
    assert body['versions']['numpy']
    assert body['versions']['fastapi']


def test_health_says_sklearn_kmeans_with_agreed_settings(client):
    kmeans = client.get('/health').json()['kmeans']
    assert kmeans['is_sklearn'] is True
    assert kmeans['backend'] == 'sklearn'
    assert kmeans['init'] == 'k-means++'
    assert kmeans['n_init'] == 10
    assert kmeans['max_iter'] == 300
    assert kmeans['random_state'] == 202611


def test_health_defaults_are_stage1_values(client):
    defaults = client.get('/health').json()['defaults']
    assert defaults == {'visit_count': 5, 'radius_m': 1000, 'high_score': 90}


def test_core_files_are_unchanged_copies_of_stage1(client):
    core = client.get('/health').json()['core']
    assert core['matches'] is True, core['changed_files']


def test_service_is_loopback_only(client):
    assert client.get('/health').json()['loopback_only'] is True
