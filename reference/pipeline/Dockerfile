# GDAL이 들어 있는 공식 이미지 위에 파이썬 패키지만 올린다.
FROM ghcr.io/osgeo/gdal:ubuntu-small-3.9.2
RUN apt-get update && apt-get install -y --no-install-recommends python3-pip && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY requirements.txt .
# 이미지에 apt 로 깔린 numpy 는 pip 가 지우지 못해 설치가 멈춘다 → 지우지 않고 덮어 설치
RUN pip3 install --no-cache-dir --break-system-packages --ignore-installed -r requirements.txt
COPY . .
# 원천 파일과 결과는 컨테이너 밖 폴더를 연결해서 쓴다 (config.yaml의 raw_dir, out_dir)
EXPOSE 8000
CMD ["uvicorn", "api:app", "--host", "0.0.0.0", "--port", "8000"]
