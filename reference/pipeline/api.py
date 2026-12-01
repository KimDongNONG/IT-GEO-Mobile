"""배치를 HTTP로 감싼 서버. Spring이 이 주소를 호출한다.
실행: uvicorn api:app --host 0.0.0.0 --port 8000
  POST /pipeline/run          → {"jobId": "..."}   (백그라운드로 run.py 실행. 바뀐 원천만 다시 계산)
  POST /pipeline/run?full=true → 바뀐 것이 없어도 12단계 전부 다시
  GET  /pipeline/jobs/{id}    → {"status","step","progress","report",...}
  GET  /pipeline/latest       → 마지막 작업 상태
"""
import threading, uuid
from fastapi import FastAPI, HTTPException
import os
import run as batch
from steps import common
CFG = os.getenv('PIPELINE_CONFIG')          # 예: config_final_data.yaml

app = FastAPI(title='건물 데이터 갱신')
JOBS, LOCK = {}, threading.Lock()
LAST = {'id': None}

def _work(jid, full=False):
    try:
        batch.run(batch.Job(JOBS[jid]), cfg=common.load_cfg(CFG), full=full)
    except Exception:
        pass  # 오류 내용은 Job에 status='error'로 남아 있음

@app.post('/pipeline/run')
def start(full: bool = False):
    with LOCK:
        if any(j.get('status') == 'running' for j in JOBS.values()):
            raise HTTPException(409, '이미 실행 중인 작업이 있습니다')
        jid = uuid.uuid4().hex[:8]; JOBS[jid] = {'status': 'running', 'step': '대기', 'progress': 0.0}
        LAST['id'] = jid
    threading.Thread(target=_work, args=(jid, full), daemon=True).start()
    return {'jobId': jid}

@app.get('/pipeline/jobs/{jid}')
def status(jid: str):
    if jid not in JOBS:
        raise HTTPException(404, '없는 작업')
    j = JOBS[jid]
    return {k: j.get(k) for k in ['status', 'step', 'progress', 'error', 'out_dir', 'report', 'log', 'mode', 'changed', 'skipped']}

@app.get('/pipeline/latest')
def latest():
    return status(LAST['id']) if LAST['id'] else {'status': 'none'}
