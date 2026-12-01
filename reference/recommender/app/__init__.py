"""IT-GEO 방문 추천 API (FastAPI).

이 서비스는 계산만 한다. DB 에 접속하지 않는다.
Spring MVC 가 후보 건물을 골라서 보내면, 1단계에서 검증한 추천 모듈(recommender_core)을 그대로 불러 결과를 돌려준다.
"""
SERVICE_NAME = 'itgeo-recommender-api'
SERVICE_VERSION = '1.0.0'
