# -*- coding: utf-8 -*-
"""실행 설정. 값은 환경변수로 바꿀 수 있고, 없으면 아래 기본값을 쓴다.

    ITGEO_RECOMMENDER_HOST              받을 주소 (기본 127.0.0.1. 이 PC 안에서만 접속 가능)
    ITGEO_RECOMMENDER_PORT              포트 (기본 8765)
    ITGEO_RECOMMENDER_TIMEOUT_SECONDS   추천 계산 1건의 제한 시간 (기본 10초)
    ITGEO_RECOMMENDER_MAX_CANDIDATES    한 번에 받을 후보 수 한도 (기본 2000)
"""
import os

LOOPBACK_HOSTS = ('127.0.0.1', 'localhost', '::1')

DEFAULT_HOST = '127.0.0.1'
DEFAULT_PORT = 8765
DEFAULT_TIMEOUT_SECONDS = 10.0
DEFAULT_MAX_CANDIDATES = 2000


class Settings(object):
    """환경변수에서 읽은 설정 한 벌."""

    def __init__(self, environ=None):
        environ = os.environ if environ is None else environ
        self.host = environ.get('ITGEO_RECOMMENDER_HOST', DEFAULT_HOST)
        self.port = int(environ.get('ITGEO_RECOMMENDER_PORT', DEFAULT_PORT))
        self.timeout_seconds = float(environ.get('ITGEO_RECOMMENDER_TIMEOUT_SECONDS', DEFAULT_TIMEOUT_SECONDS))
        self.max_candidates = int(environ.get('ITGEO_RECOMMENDER_MAX_CANDIDATES', DEFAULT_MAX_CANDIDATES))

    def is_loopback_only(self):
        """이 PC 안에서만 접속할 수 있는 주소인가."""
        return self.host in LOOPBACK_HOSTS


def load_settings():
    return Settings()
