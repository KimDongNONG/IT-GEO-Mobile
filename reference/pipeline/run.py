"""전처리 배치: 원천 파일 → 3gu_bld_final.csv / 3gu_bld_db.csv.
사용:  python run.py            (config.yaml 기준)
       python run.py --prev 이전결과폴더       (이전 버전과 컬럼별 비교)
       python run.py --config config_final_data.yaml
       python run.py --full                    (바뀐 것이 없어도 12단계 전부 다시)

실행 방식 3가지 (자동으로 고른다)
  full    : 12단계 전부. 처음 실행, --full, 침수흔적도 말고 다른 원천이 바뀌었을 때.
  partial : 침수흔적도 폴더만 바뀌었을 때. 저장해 둔 건물 위치로 침수 단계만 다시 계산하고,
            DB도 flood_cnt · flood_depth 두 컬럼만 고친다 (나머지 컬럼은 건드리지 않는다).
  none    : 바뀐 원천 파일이 없을 때. 아무것도 하지 않는다.
바뀌었는지는 원천 파일의 이름 · 크기 · 수정 시각으로 본다 (out_dir/_state/fingerprint.json 에 저장).
"""
import os, sys, json, time, glob, hashlib, datetime, argparse
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from steps import common, s0_scope, s8_address, s6_register, s1_terrain, s3_flood, s4_price, s7_special, s6b_jeonyu, s5_road, s7_facility, s7b_rent, s9_final
import validate

STEPS = [s0_scope, s8_address, s6_register, s1_terrain, s3_flood, s4_price, s7_special, s6b_jeonyu, s5_road, s7_facility, s7b_rent, s9_final]
FLOOD_COLS = ['flood_cnt', 'flood_depth']          # 침수 단계가 DB에 만드는 컬럼
SRC_NAME = {'flood_dir': '침수흔적도'}              # 화면에 보여 줄 원천 이름

class Job:
    """진행 상황 기록용. API에서는 dict에 써서 화면이 읽어 간다."""
    def __init__(self, store=None):
        self.store = store if store is not None else {}
        self.store.update(status='running', step=None, progress=0.0, log=[], mode=None, changed=None, skipped=None)
    def update(self, **kw):
        self.store.update(kw)
        if 'step' in kw: print(f"[{time.strftime('%H:%M:%S')}] {kw['step']}", flush=True)

# ───────── 원천 파일이 바뀌었는지 ─────────
def _state_dir(cfg):
    return os.path.join(cfg['out_dir'], '_state')

def _files_of(raw_dir, pattern):
    """config 의 files 값 하나가 가리키는 실제 파일 목록 (폴더 · glob · 파일. shp 는 dbf 등 같은 이름 파일도 함께)."""
    p = os.path.join(raw_dir, pattern)
    if os.path.isdir(p):
        return [os.path.join(d, f) for d, _, fs in os.walk(p) for f in fs]
    if any(ch in pattern for ch in '*?['):
        out = []
        for m in glob.glob(p):
            out += [os.path.join(d, f) for d, _, fs in os.walk(m) for f in fs] if os.path.isdir(m) else _siblings(m)
        return out
    return _siblings(p)

def _siblings(path):
    if path.lower().endswith('.shp'):
        return glob.glob(glob.escape(os.path.splitext(path)[0]) + '.*')
    return [path] if os.path.exists(path) else []

def fingerprints(cfg):
    """원천 종류별 지문 {files 키: 해시}. 파일 이름 · 크기 · 수정 시각만 본다 (내용은 읽지 않아 빠르다)."""
    out = {}
    for key, pattern in cfg['files'].items():
        rows = []
        for f in sorted(set(_files_of(cfg['raw_dir'], pattern))):
            st = os.stat(f)
            rows.append([os.path.relpath(f, cfg['raw_dir']).replace('\\', '/'), st.st_size, int(st.st_mtime)])
        out[key] = hashlib.md5(json.dumps(rows, ensure_ascii=False).encode('utf-8')).hexdigest()
    return out

def _load_state(cfg):
    p = os.path.join(_state_dir(cfg), 'fingerprint.json')
    return json.load(open(p, encoding='utf-8')) if os.path.exists(p) else None

def _save_state(cfg, fp):
    os.makedirs(_state_dir(cfg), exist_ok=True)
    json.dump(fp, open(os.path.join(_state_dir(cfg), 'fingerprint.json'), 'w', encoding='utf-8'), ensure_ascii=False, indent=1)

def _points_path(cfg):
    return os.path.join(_state_dir(cfg), 'bld_points.csv')

def _save_points(cfg, g):
    """건물 대표점 저장 (partial 실행이 1단계 58초를 건너뛰려고 쓴다). 좌표는 cfg['crs'] 기준."""
    import pandas as pd
    os.makedirs(_state_dir(cfg), exist_ok=True)
    pd.DataFrame({'UFID': g.UFID.values, 'x': [p.x for p in g.pt], 'y': [p.y for p in g.pt]}).to_csv(_points_path(cfg), index=False, encoding='utf-8')

# ───────── 실행 ─────────
def run(job=None, cfg=None, prev_dir=None, full=False):
    job = job or Job(); cfg = cfg or common.load_cfg()
    try:
        fp = fingerprints(cfg); old = _load_state(cfg)
        if not full and old and os.path.exists(_points_path(cfg)):
            changed = sorted(k for k in fp if old.get(k) != fp[k])
            if not changed:
                report = {'ok': True, 'mode': 'none', 'note': '바뀐 원천 파일이 없습니다.'}
                job.update(status='done', step='완료', progress=1.0, mode='none', changed=[], skipped=[st.NAME for st in STEPS], report=report)
                return job.store
            if changed == ['flood_dir']:
                return _run_flood_only(job, cfg, fp)
        return _run_full(job, cfg, prev_dir, fp)
    except Exception as e:
        job.update(status='error', error=f'{type(e).__name__}: {e}')
        raise

def _run_full(job, cfg, prev_dir, fp):
    ctx = {}
    job.update(mode='full', changed=None, skipped=[])
    for i, st in enumerate(STEPS):
        job.update(step=st.NAME, progress=i / (len(STEPS) + 1))
        t = time.time(); info = st.run(ctx, cfg)
        job.store['log'].append({'step': st.NAME, 'sec': round(time.time() - t, 1), **{k: str(v) for k, v in (info or {}).items()}})
        if st is s0_scope: _save_points(cfg, ctx['bld'])
    job.update(step='검증', progress=len(STEPS) / (len(STEPS) + 1))
    report = validate.check(ctx['final'], ctx['db'], prev_dir or cfg.get('prev_dir'))
    dummies = sorted(glob.glob(os.path.join(cfg['raw_dir'], cfg['files'].get('dummy_glob', '__none__'))))
    report['dummy'] = validate.dummy_check(ctx['db'], dummies)
    report['ok'] = report['ok'] and report['dummy']['ok']
    report['mode'] = 'full'
    out = os.path.join(cfg['out_dir'], datetime.date.today().isoformat())
    os.makedirs(out, exist_ok=True)
    ctx['final'].to_csv(os.path.join(out, '3gu_bld_final.csv'), index=False, encoding='utf-8')
    ctx['db'].to_csv(os.path.join(out, '3gu_bld_db.csv'), index=False, encoding='utf-8')
    if 'grnd_flr_fill' in ctx:                                  # 지상층수 보완 기록 (2026-11-27 추가, CSV 스키마와 별도 파일)
        ctx['grnd_flr_fill'].to_csv(os.path.join(out, 'grnd_flr_fill_log.csv'), index=False, encoding='utf-8-sig')
    report['steps'] = job.store['log']
    if cfg.get('load_db') and report['ok']:                     # 검증 통과했을 때만 DB 교체 (35컬럼 전체)
        job.update(step='DB 반영')
        import load_db
        report['db_swap'] = load_db.swap(os.path.join(out, '3gu_bld_db.csv'))
        report['ok'] = report['db_swap'].get('swapped', False)
    json.dump(report, open(os.path.join(out, 'report.json'), 'w', encoding='utf-8'), ensure_ascii=False, indent=1)
    if report['ok']: _save_state(cfg, fp)                       # 다음 실행은 이 시점과 비교한다
    job.update(status='done' if report['ok'] else 'failed', step='완료', progress=1.0, report=report, out_dir=out)
    return job.store

def _run_flood_only(job, cfg, fp):
    """침수흔적도만 바뀐 경우 : 저장해 둔 건물 위치 + 침수 단계만. DB는 침수 컬럼만 고친다."""
    import pandas as pd, geopandas as gpd
    names = ['건물 위치 불러오기 (저장본)', s3_flood.NAME, '검증', 'DB 반영 (침수 컬럼만)']
    job.update(mode='partial', changed=[SRC_NAME['flood_dir']], skipped=[st.NAME for st in STEPS if st is not s3_flood])
    def log(name, t, info=None):
        job.store['log'].append({'step': name, 'sec': round(time.time() - t, 1), **{k: str(v) for k, v in (info or {}).items()}})

    job.update(step=names[0], progress=0 / 4); t = time.time()
    p = pd.read_csv(_points_path(cfg), dtype={'UFID': str})
    g = pd.DataFrame({'UFID': p.UFID})
    g['pt'] = gpd.points_from_xy(p.x, p.y, crs=cfg['crs'])
    log(names[0], t, {'건물 수': len(g)})

    job.update(step=names[1], progress=1 / 4); t = time.time()
    info = s3_flood.run({'bld': g}, cfg)
    log(names[1], t, info)

    job.update(step=names[2], progress=2 / 4); t = time.time()
    df = pd.DataFrame({'bld_id': g.UFID,
                       'flood_cnt': s9_final.fmt(pd.to_numeric(g.flood_cnt, errors='coerce'), True),
                       'flood_depth': s9_final.fmt(g.flood_depth, False)}).drop_duplicates('bld_id')
    rules = [{'rule': 'bld_id 중복 없음', 'ok': bool(not df.bld_id.duplicated().any()), 'detail': ''},
             {'rule': 'flood_cnt 100% 채움', 'ok': bool((df.flood_cnt != '').all()), 'detail': f"빈칸 {(df.flood_cnt == '').sum()}"},
             {'rule': '침수흔적도 연도 1개 이상', 'ok': int(info['연도 수']) > 0, 'detail': f"{info['연도 수']}개 연도"}]
    report = {'ok': all(r['ok'] for r in rules), 'mode': 'partial', 'rules': rules,
              'summary': {'건물 수': len(df), '침수흔적도 연도 수': int(info['연도 수']), '침수 이력 건물': int((pd.to_numeric(df.flood_cnt) > 0).sum())}}
    out = os.path.join(cfg['out_dir'], datetime.date.today().isoformat())
    os.makedirs(out, exist_ok=True)
    df.to_csv(os.path.join(out, '3gu_bld_flood.csv'), index=False, encoding='utf-8')
    log(names[2], t)

    # DB 와 비교 (load_db_partial: true 일 때만 실제로 고친다. false 면 몇 동이 바뀔지만 센다)
    apply = bool(cfg.get('load_db_partial'))
    if report['ok']:
        job.update(step=names[3] if apply else 'DB 와 비교 (반영 안 함)', progress=3 / 4); t = time.time()
        try:
            import load_db
            res = load_db.update_cols(df, FLOOD_COLS, apply=apply, gain_col='flood_cnt')
            report['db_update'] = res
            report['summary']['침수 이력 새로 생긴 건물'] = res['gained']
            report['summary']['침수 이력 없어진 건물'] = res['lost']
            report['summary']['값이 바뀐 건물 (전체)'] = res['changed_rows']
        except Exception as e:                                   # DB 가 꺼져 있어도 계산 결과는 남긴다
            report['db_update'] = {'updated': False, 'reason': f'{type(e).__name__}: {e}'}
            if apply: report['ok'] = False
        log(names[3], t)
    report['steps'] = job.store['log']
    json.dump(report, open(os.path.join(out, 'report_flood.json'), 'w', encoding='utf-8'), ensure_ascii=False, indent=1)
    # DB 를 실제로 고쳤을 때만 "여기까지 반영됨"으로 기록한다. 고치지 않았으면 다음에 눌러도 다시 계산한다.
    if report['ok'] and report.get('db_update', {}).get('updated'): _save_state(cfg, fp)
    job.update(status='done' if report['ok'] else 'failed', step='완료', progress=1.0, report=report, out_dir=out)
    return job.store

if __name__ == '__main__':
    ap = argparse.ArgumentParser(); ap.add_argument('--prev', help='이전 버전 폴더 (3gu_bld_final.csv, 3gu_bld_db.csv)')
    ap.add_argument('--config', help='설정 파일 (기본 config.yaml)')
    ap.add_argument('--full', action='store_true', help='바뀐 것이 없어도 12단계 전부 다시')
    a = ap.parse_args()
    s = run(cfg=common.load_cfg(a.config), prev_dir=a.prev, full=a.full)
    print(json.dumps({k: s.get(k) for k in ['status', 'mode', 'out_dir']}, ensure_ascii=False))
    print(json.dumps((s.get('report') or {}).get('summary', {}), ensure_ascii=False, indent=1))
