# -*- coding: utf-8 -*-
"""FastAPI 앱.

    GET  /health      서비스 상태, 라이브러리 버전, 지금 쓰는 K-means 설정
    POST /recommend   후보 건물을 받아 방문 추천을 돌려준다

오류 응답은 모두 {"error": {"code": ..., "message": ..., "details": [...]}} 모양이다.
    INVALID_REQUEST   400 / 422   입력이 약속과 다름
    TOO_MANY          413         후보 수 한도 초과
    TIMEOUT           504         계산이 제한 시간을 넘김
    INTERNAL_ERROR    500         그 밖의 오류 (자세한 내용은 서버 로그에만 남긴다)
"""
import asyncio
import logging

from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from starlette.concurrency import run_in_threadpool

from app import SERVICE_NAME, SERVICE_VERSION
from app import core_loader
from app import schemas
from app import service
from app.settings import load_settings

logger = logging.getLogger('itgeo.recommender')

settings = load_settings()
core_config = core_loader.load_core_config()

app = FastAPI(title='IT-GEO 방문 추천 API', version=SERVICE_VERSION,
              description='scikit-learn K-means 공간 군집화 + 방문 이력 기반 우선순위 추천. 계산만 하고 DB 에 접속하지 않는다.')


def error_response(status_code, code, message, details=None):
    body = {'error': {'code': code, 'message': message, 'details': details or []}}
    return JSONResponse(status_code=status_code, content=body)


@app.exception_handler(RequestValidationError)
async def handle_validation_error(request: Request, error: RequestValidationError):
    """입력 모양이 틀렸을 때 (칸이 없음, 형이 다름, 범위 밖)."""
    details = []
    for problem in error.errors():
        location = '.'.join(str(part) for part in problem.get('loc', []) if part != 'body')
        details.append('%s : %s' % (location, problem.get('msg', '')))
    return error_response(422, 'INVALID_REQUEST', '요청 형식이 올바르지 않습니다', details)


@app.exception_handler(Exception)
async def handle_unexpected_error(request: Request, error: Exception):
    logger.exception('처리하지 못한 오류')
    return error_response(500, 'INTERNAL_ERROR', '추천 서버 내부 오류입니다')


@app.get('/health')
def health():
    """서비스가 떠 있는지, 어떤 버전으로 계산하는지."""
    versions = core_loader.library_versions()
    import fastapi
    return {
        'status': 'UP',
        'service': SERVICE_NAME,
        'service_version': SERVICE_VERSION,
        'versions': {'python': versions['python'], 'scikit-learn': versions['sklearn'],
                     'numpy': versions['numpy'], 'fastapi': fastapi.__version__},
        'python_executable': versions.get('python_executable'),
        'kmeans': core_loader.kmeans_in_use(core_config),
        'defaults': {'visit_count': core_config['recommend']['per_day'],
                     'radius_m': core_config['recommend']['radius_m'],
                     'high_score': core_config['recommend']['high_score']},
        'core': core_loader.check_core_files(),
        'limits': {'timeout_seconds': settings.timeout_seconds, 'max_candidates': settings.max_candidates},
        'loopback_only': settings.is_loopback_only(),
    }


@app.post('/recommend', responses={400: {'model': schemas.ErrorResponse}, 413: {'model': schemas.ErrorResponse},
                                   422: {'model': schemas.ErrorResponse}, 504: {'model': schemas.ErrorResponse}})
async def recommend(request_model: schemas.RecommendRequest):
    """방문 추천. 계산은 다른 스레드에서 하고, 제한 시간을 넘기면 504 를 돌려준다."""
    try:
        response = await asyncio.wait_for(
            run_in_threadpool(service.run_recommendation, request_model, settings.max_candidates),
            timeout=settings.timeout_seconds)
    except asyncio.TimeoutError:
        logger.warning('추천 계산 시간 초과 request_id=%s 후보=%d', request_model.request_id, len(request_model.candidates))
        return error_response(504, 'TIMEOUT', '추천 계산이 제한 시간(%.0f초)을 넘었습니다' % settings.timeout_seconds)
    except service.TooManyCandidates as error:
        return error_response(413, 'TOO_MANY', str(error))
    except core_loader.visit_recommender.InvalidRequest as error:
        return error_response(400, 'INVALID_REQUEST', str(error))

    # 로그에는 건수와 시간만 남긴다 (건물 목록 · 좌표는 남기지 않는다)
    logger.info('추천 완료 request_id=%s 후보=%d 추천=%d %.1fms', request_model.request_id,
                response['candidate_count'], response['visit_count'], response['api']['elapsed_ms'])
    return response
