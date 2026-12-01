# -*- coding: utf-8 -*-
"""추천 API 를 띄운다.  python run_api.py

이 PC 안에서만 접속할 수 있는 주소(127.0.0.1)로만 띄운다. 다른 주소가 설정돼 있으면 멈춘다.
브라우저가 직접 부르는 서비스가 아니라 Spring MVC 서버가 부르는 서비스이기 때문이다.
"""
import logging
import os
import sys

import uvicorn

API_ROOT = os.path.dirname(os.path.abspath(__file__))
if API_ROOT not in sys.path:
    sys.path.insert(0, API_ROOT)

from app.settings import load_settings   # noqa: E402


def main():
    settings = load_settings()
    if not settings.is_loopback_only():
        sys.stderr.write('멈춤: ITGEO_RECOMMENDER_HOST=%s 는 이 PC 밖에서도 접속할 수 있는 주소입니다. 127.0.0.1 만 허용합니다.\n' % settings.host)
        return 2
    logging.basicConfig(level=logging.INFO, format='%(asctime)s %(levelname)s %(name)s %(message)s')
    uvicorn.run('app.main:app', host=settings.host, port=settings.port, log_level='info')
    return 0


if __name__ == '__main__':
    sys.exit(main())
