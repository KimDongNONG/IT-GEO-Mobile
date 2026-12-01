# -*- coding: utf-8 -*-
"""추천 실행. 요청(schemas.RecommendRequest) → 1단계 추천 함수 → 응답 dict.

여기에는 추천 알고리즘이 없다. 하는 일은 세 가지다.
  1. API 요청을 1단계 함수의 입력 dict 로 옮긴다 (이름은 같다. revisit_due 가 비어 있으면 False 로 넘기고 그 사실을 응답에 적는다)
  2. visit_recommender.recommend_visit_list 를 부른다
  3. 그 결과에 api 칸(상태 · 걸린 시간 · 참고)을 붙인다. 1단계 함수가 돌려준 칸은 고치지 않는다
"""
import time

from app import SERVICE_NAME, SERVICE_VERSION
from app import core_loader

STATUS_OK = 'OK'
STATUS_NO_CANDIDATES = 'NO_CANDIDATES'

NOTE_REVISIT_DUE_UNKNOWN = ('재방문 예정일 정보 없이 계산했습니다. 재방문 우선 규칙은 적용하지 않았고, '
                            '부재 횟수와 저장 점수로 우선순위를 정했습니다')
NOTE_NO_CANDIDATES = '추천할 후보가 없습니다'


class TooManyCandidates(ValueError):
    """후보 수가 한도를 넘었을 때."""


def to_core_request(request_model):
    """API 요청 → (1단계 함수의 입력 dict, revisit_due 를 모두 받았는지)."""
    revisit_due_provided = True
    candidates = []
    for candidate in request_model.candidates:
        if candidate.revisit_due is None:
            revisit_due_provided = False
        core_candidate = {
            'bld_id': candidate.bld_id,
            'lat': candidate.lat,
            'lng': candidate.lng,
            'saved_score': candidate.saved_score,
            'absent_count': candidate.absent_count,
            'revisit_needed': candidate.revisit_needed,
            'revisit_due': bool(candidate.revisit_due),
        }
        if candidate.saved_raw_score is not None:
            core_candidate['saved_raw_score'] = candidate.saved_raw_score
        candidates.append(core_candidate)

    core_request = {
        'request_id': request_model.request_id,
        'target_date': request_model.target_date.isoformat(),
        'start_point': {'name': request_model.start_point.name,
                        'lat': request_model.start_point.lat,
                        'lng': request_model.start_point.lng},
        'candidates': candidates,
    }
    if request_model.options is not None:
        options = {}
        if request_model.options.visit_count is not None:
            options['visit_count'] = request_model.options.visit_count
        if request_model.options.radius_m is not None:
            options['radius_m'] = request_model.options.radius_m
        if request_model.options.high_score is not None:
            options['high_score'] = request_model.options.high_score
        core_request['options'] = options
    return core_request, revisit_due_provided


def _api_block(status, started_at, revisit_due_provided, notes):
    return {
        'service': SERVICE_NAME,
        'service_version': SERVICE_VERSION,
        'status': status,
        'elapsed_ms': round((time.perf_counter() - started_at) * 1000.0, 1),
        'revisit_due_provided': revisit_due_provided,
        'notes': notes,
    }


def _empty_response(request_model, started_at):
    """후보가 0곳일 때. 오류가 아니라 '추천할 곳이 없음'으로 돌려준다."""
    return {
        'request_id': request_model.request_id,
        'target_date': request_model.target_date.isoformat(),
        'algorithm': None,
        'candidate_count': 0,
        'visit_count': 0,
        'clustering': None,
        'recommendations': [],
        'route': None,
        'warnings': [NOTE_NO_CANDIDATES],
        'api': _api_block(STATUS_NO_CANDIDATES, started_at, True, [NOTE_NO_CANDIDATES]),
    }


def run_recommendation(request_model, max_candidates):
    """추천 1건을 계산한다. 같은 요청이면 늘 같은 추천이 나온다 (api.elapsed_ms 만 달라진다)."""
    started_at = time.perf_counter()
    if len(request_model.candidates) > max_candidates:
        raise TooManyCandidates('후보는 한 번에 %d곳까지 보낼 수 있습니다 (받은 수 %d)'
                                % (max_candidates, len(request_model.candidates)))
    if not request_model.candidates:
        return _empty_response(request_model, started_at)

    core_request, revisit_due_provided = to_core_request(request_model)
    response = core_loader.visit_recommender.recommend_visit_list(core_request)

    notes = []
    if not revisit_due_provided:
        notes.append(NOTE_REVISIT_DUE_UNKNOWN)
    response['api'] = _api_block(STATUS_OK, started_at, revisit_due_provided, notes)
    return response
