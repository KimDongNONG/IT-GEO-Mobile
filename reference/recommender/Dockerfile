# 현장확인 리스트 추천 서버 (FastAPI + scikit-learn) 를 컨테이너로 띄운다.
# 계산만 하고 DB 에 접속하지 않는다. 웹 서버(Spring MVC)가 http://127.0.0.1:8765 로 부른다.
# 실행은 같은 폴더의 compose.yaml 을 쓴다 :  docker compose up -d --build
FROM python:3.13-slim

ENV PYTHONDONTWRITEBYTECODE=1 \
    PYTHONUNBUFFERED=1 \
    PYTHONIOENCODING=utf-8

WORKDIR /app

# 실행에 꼭 필요한 패키지만 설치한다 (테스트 · 분석용 패키지는 넣지 않는다)
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt

COPY app ./app
COPY recommender_core ./recommender_core

# 관리자 권한 없이 실행한다
RUN useradd --system --uid 10001 --no-create-home recommender
USER recommender

EXPOSE 8765

# /health 가 200 이고 status 가 UP 일 때만 정상으로 본다
HEALTHCHECK --interval=30s --timeout=5s --start-period=20s --retries=3 \
  CMD python -c "import json,sys,urllib.request; r=urllib.request.urlopen('http://127.0.0.1:8765/health', timeout=4); sys.exit(0 if r.status == 200 and json.load(r).get('status') == 'UP' else 1)"

# 컨테이너 안에서는 0.0.0.0 으로 받는다. 바깥에서 못 들어오게 막는 일은 compose.yaml 의 ports(127.0.0.1 로만 공개)가 한다.
# (run_api.py 는 127.0.0.1 이 아니면 멈추게 돼 있어서 컨테이너에서는 uvicorn 을 직접 부른다)
CMD ["python", "-m", "uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8765", "--log-level", "info"]
