# ITGEO-RECOMMENDER-API

IT-GEO 웹 서비스(Spring MVC)가 부르는 방문 추천 계산 서비스입니다.
1단계에서 검증한 scikit-learn 추천 모듈을 **그대로** 불러 쓰고, 여기서는 "받고 · 확인하고 · 돌려주는 일"만 합니다.

- 계산 : `recommender_core/scripts/visit_recommender.py` 의 `recommend_visit_list(request)` (1단계 폴더에서 복사한 파일, 해시는 `recommender_core/CORE_MANIFEST.json`)
- 이 폴더에는 K-means 나 우선순위 규칙을 다시 쓴 코드가 없습니다.
- DB 에 접속하지 않습니다. 후보 건물은 Spring MVC 가 조회해서 보냅니다.
- 이 PC 안에서만 접속되는 주소 `127.0.0.1:8765` 로만 뜹니다. 브라우저가 직접 부르지 않습니다.

## 실행

| 파일 | 하는 일 |
|---|---|
| `1_setup_venv.cmd` | 이 폴더 안에 `.venv` 를 만들고 패키지를 설치 (전역 설치 없음) |
| `2_run_api.cmd` | 추천 API 실행. 멈출 때는 Ctrl+C |
| `3_run_tests.cmd` | 단위 테스트 40개 (서버 · DB 없이 실행) |

패키지 목록은 용도별로 나눴습니다.

| 파일 | 용도 |
|---|---|
| `requirements.txt` | 실행에 꼭 필요한 것 (fastapi, uvicorn, pydantic, scikit-learn, numpy, scipy) |
| `requirements-dev.txt` | 테스트용 (pytest, httpx) |
| `requirements-analysis.txt` | 분석 · 노트북용은 여기에 설치하지 않고 1단계 폴더에서 다룬다는 안내 |

## Docker 로 실행 (서버용)

서버에서는 `.cmd` 대신 Docker 로 띄웁니다. 이 폴더에서 실행합니다.

```
docker compose up -d --build     # 이미지 만들고 실행
docker compose ps                # STATUS 에 (healthy) 가 보이면 정상
curl http://127.0.0.1:8765/health
```

| 파일 | 하는 일 |
|---|---|
| `Dockerfile` | python 3.13 이미지에 `requirements.txt` 만 설치하고 `app/` · `recommender_core/` 를 넣음 |
| `compose.yaml` | 실행 설정. 이 서버 안(127.0.0.1:8765)으로만 공개, 꺼지면 자동으로 다시 실행, 상태 확인(/health) |
| `.dockerignore` | 이미지에 넣지 않을 것 (가상환경 · 테스트 · 캐시) |

- 데이터 업데이트 배치(`reference/pipeline`, 컨테이너 `bld-pipeline`, 포트 8000)와는 다른 컨테이너입니다.
- DB 접속 정보나 API 키가 필요 없습니다. 환경변수는 제한 시간 · 후보 수 한도 두 개뿐이고 보통 바꾸지 않습니다.
- 웹 서버 설정 `app.recommender.url` 은 기본값 `http://127.0.0.1:8765` 그대로 둡니다. 웹 서버는 `127.0.0.1` · `localhost` 주소만 받아들입니다.
- 서버 방화벽에 8765 포트를 열지 않습니다. 브라우저가 직접 부르는 서비스가 아닙니다.

## 폴더 구조

```
app/main.py          주소 2개(/health, /recommend)와 오류 응답
app/schemas.py       요청 · 응답 JSON 의 모양과 범위 확인
app/service.py       요청을 1단계 함수 입력으로 바꿔 호출하고, 결과에 처리 정보(api)를 붙임
app/core_loader.py   1단계 모듈을 불러오고, 파일이 복사본 그대로인지 해시로 확인
app/settings.py      주소 · 포트 · 제한 시간 · 후보 수 한도 (환경변수로 바꿀 수 있음)
recommender_core/    1단계에서 복사한 추천 모듈과 설정 (고치지 않음)
tests/               단위 테스트와 1단계 입출력 예시
```

## GET /health

서비스 상태와 지금 쓰는 계산 설정을 돌려줍니다.

```json
{
  "status": "UP",
  "versions": {"python": "3.13.x", "scikit-learn": "1.9.1", "numpy": "2.5.3", "fastapi": "0.165.0"},
  "kmeans": {"is_sklearn": true, "init": "k-means++", "n_init": 10, "max_iter": 300, "random_state": 202611},
  "core": {"matches": true, "changed_files": []},
  "limits": {"timeout_seconds": 10.0, "max_candidates": 2000},
  "loopback_only": true
}
```

`core.matches` 가 `false` 이면 1단계 모듈 파일이 복사본과 달라졌다는 뜻입니다.

## POST /recommend

### 요청 (Java → Python)

```json
{
  "request_id": "web-2-11530-20261201",
  "target_date": "2026-12-01",
  "start_point": {"name": "구로구청", "lat": 37.4954, "lng": 126.8874},
  "options": {"visit_count": 5},
  "candidates": [
    {
      "bld_id": "1972187129144439941900000000",
      "lat": 37.4980655,
      "lng": 126.8552375,
      "saved_score": 90,
      "absent_count": 0,
      "revisit_needed": false
    }
  ]
}
```

| 칸 | 뜻 | 어디서 오는가 |
|---|---|---|
| `target_date` | 방문 예정일 | 화면에서 고른 기준일 |
| `start_point` | 출발 위치 | 로그인한 담당자의 구청 좌표 |
| `options.visit_count` | 추천할 건물 수 (1~20, 비우면 5) | 화면에서 고른 방문 수 |
| `candidates[].bld_id` | 건물 ID | DB (보관함에 저장된 건물) |
| `candidates[].lat` `lng` | 좌표 (대한민국 범위만 받음) | DB |
| `candidates[].saved_score` | 보관함에 저장할 때의 환산 점수 (0~100) | DB, 고른 시나리오의 저장 점수 |
| `candidates[].absent_count` | 지금까지 부재였던 횟수 | DB 방문 이력에서 센 값 |
| `candidates[].revisit_needed` | 가장 최근 방문이 부재인가 | DB 방문 이력 |
| `candidates[].revisit_due` | 재방문할 때가 됐는가 | **웹에서는 보내지 않음.** 실제 DB 에 재방문 예정일이 없어서입니다 |
| `candidates[].saved_raw_score` | 동점일 때 쓰는 계산 점수 | 웹에서는 보내지 않음 (없어도 됨) |

약속에 없는 칸을 보내면 거절합니다 (`extra='forbid'`).

### 응답 (Python → Java)

```json
{
  "request_id": "web-2-11530-20261201",
  "target_date": "2026-12-01",
  "algorithm": {"name": "scikit-learn K-means 공간 군집화 + 방문 이력을 활용한 규칙 기반 우선순위 선정", "kmeans": {}, "rules": {}, "versions": {}},
  "candidate_count": 24,
  "visit_count": 5,
  "clustering": {
    "cluster_count": 5,
    "clusters": [{"cluster_id": 1, "size": 5, "center_lat": 37.489, "center_lng": 126.883, "bld_ids": ["..."]}]
  },
  "recommendations": [
    {
      "visit_order": 1,
      "bld_id": "1972187123104440008900000000",
      "lat": 37.498, "lng": 126.855,
      "cluster_id": 3,
      "priority_rank": 5,
      "saved_score": 90,
      "absent_count": 0,
      "revisit_due": null,
      "pick_step": "C2 반경 안 우선",
      "reason": "1순위에서 직선 0.41km, 저장 점수 90점",
      "straight_km_from_previous": 2.853
    }
  ],
  "route": {"start_point": {}, "straight_km_total": 4.862, "distance_basis": "위경도 직선거리 (도로 거리·이동시간 아님)"},
  "warnings": [],
  "api": {"status": "OK", "elapsed_ms": 35.2}
}
```

- `recommendations` 는 방문 순서대로 들어 있습니다. `pick_step` 은 그 건물이 뽑힌 단계(C1~C5)입니다.
- 거리는 모두 직선거리입니다. 도로 거리나 이동 시간이 아닙니다.
- 후보가 0곳이면 오류가 아니라 `api.status = "NO_CANDIDATES"` 와 빈 추천으로 답합니다.

### 오류

모든 오류는 `{"error": {"code": "...", "message": "...", "details": []}}` 모양입니다.

| HTTP | code | 언제 |
|---|---|---|
| 400 / 422 | `INVALID_REQUEST` | 칸이 없음, 형이 다름, 범위 밖 (예 : 좌표가 한국 밖) |
| 413 | `TOO_MANY` | 후보 수가 한도(기본 2000)를 넘음 |
| 504 | `TIMEOUT` | 계산이 제한 시간(기본 10초)을 넘음 |
| 500 | `INTERNAL_ERROR` | 그 밖의 오류. 자세한 내용은 서버 로그에만 남김 |

로그에는 요청 번호, 후보 수, 추천 수, 걸린 시간만 남깁니다. 건물 목록과 좌표는 남기지 않습니다.

## 설정 (환경변수, 없으면 기본값)

| 이름 | 기본값 | 뜻 |
|---|---|---|
| `ITGEO_RECOMMENDER_HOST` | `127.0.0.1` | 받을 주소. 이 PC 밖에서 접속되는 주소면 실행을 멈춥니다 |
| `ITGEO_RECOMMENDER_PORT` | `8765` | 포트 |
| `ITGEO_RECOMMENDER_TIMEOUT_SECONDS` | `10` | 계산 1건의 제한 시간 |
| `ITGEO_RECOMMENDER_MAX_CANDIDATES` | `2000` | 한 번에 받을 후보 수 한도 |
