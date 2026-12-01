# -*- coding: utf-8 -*-
"""테스트 공통 준비물."""
import io
import json
import os
import sys

import pytest
from fastapi.testclient import TestClient

API_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
if API_ROOT not in sys.path:
    sys.path.insert(0, API_ROOT)

from app import core_loader          # noqa: E402
from app.main import app             # noqa: E402

DATA_DIR = os.path.join(API_ROOT, 'tests', 'data')
GU_NAMES = ('guro', 'yangcheon', 'yeongdeungpo')


def read_json(file_name):
    with io.open(os.path.join(DATA_DIR, file_name), encoding='utf-8') as opened_file:
        return json.load(opened_file)


def simulation_request(gu_name):
    """1단계가 만든 12월 1일 추천 요청 (가상 기록 기준)."""
    return read_json('request_20261201_%s.json' % gu_name)


def simulation_response(gu_name):
    """1단계가 만든 12월 1일 추천 응답 (기대값)."""
    return read_json('response_20261201_%s.json' % gu_name)


def without_api_block(response_body):
    """API 가 붙인 api 칸을 뺀 나머지 = 1단계 함수가 돌려준 내용."""
    copied = dict(response_body)
    copied.pop('api', None)
    return copied


def small_request(candidate_count):
    """구로구청 주변에 후보를 candidate_count 곳 놓은 작은 요청."""
    candidates = []
    for number in range(candidate_count):
        candidates.append({'bld_id': 'TEST-%03d' % number,
                           'lat': 37.4900 + 0.0010 * number,
                           'lng': 126.8850 + 0.0007 * number,
                           'saved_score': 95 - number,
                           'absent_count': 1 if number == 1 else 0,
                           'revisit_needed': number == 1,
                           'revisit_due': False})
    return {'request_id': 'small-%d' % candidate_count,
            'target_date': '2026-12-01',
            'start_point': {'name': '구로구청', 'lat': 37.4954, 'lng': 126.8874},
            'candidates': candidates}


@pytest.fixture(scope='session')
def client():
    return TestClient(app)


@pytest.fixture(scope='session')
def core():
    return core_loader
