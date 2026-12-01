"""건축물대장 표제부 결합 (용도, 세대·가구 수, 구조, 반지하 가능성)."""
import pandas as pd
from .common import read_csv
NAME = '건축물대장 표제부 결합'
PREFIX = {'11530': '10181', '11470': '10161', '11560': '10201'}   # 대장 일련번호 앞자리 (구별)

def jkey_table(cfg):
    p = read_csv(cfg['path']('pyoje'))
    sgg = {'서울특별시 ' + v: k for k, v in cfg['gu'].items()}
    p = p[p['시군구코드명'].isin(sgg)].copy()
    p['sgg'] = p['시군구코드명'].map(sgg)
    s = p['건축물대장일련번호'].astype(str)
    # 건물통합정보 BLDRGST_PK = 일련번호에서 구별 앞 5자리를 뗀 숫자
    pre = p.sgg.map(PREFIX)
    ok = (s.str[:5] == pre) | (s.str[:5] == pre.str[:4] + '0')     # 영등포 1건은 10200
    p['jkey'] = (p.sgg + '_' + s.str[5:].str.lstrip('0')).where(ok & (s.str.len() < 20))
    return p[p.jkey.notna()].drop_duplicates('jkey')            # QGIS 결합처럼 첫 번째 행

def run(ctx, cfg):
    g = ctx['bld']; p = jkey_table(cfg).set_index('jkey')
    ctx['pyoje'] = p
    key = g.COL_ADM_SE + '_' + g.BLDRGST_PK.astype(str).str.replace(r'\.0$', '', regex=True)
    key = key.where(g.BLDRGST_PK.notna() & (g.BLDRGST_PK.astype(str) != ''))
    hit = key.map(lambda k: k in p.index if isinstance(k, str) else False)
    for src, col in [('주용도코드명', 'use_nm'), ('세대수', 'hhld_cnt'), ('가구수', 'fmly_cnt'),
                     ('구조코드명', 'strct_nm'), ('지하층수', 'p_ugrnd'), ('대지위치', 'p_addr'),
                     ('내진설계적용여부', 'eq_dsgn'), ('연면적', 'p_area'), ('지붕코드명', 'p_roof')]:
        g[col] = key.map(p[src]).where(hit)
    num = lambda s: pd.to_numeric(s, errors='coerce')
    house = g.use_nm.isin(['단독주택', '공동주택'])            # 대장 주용도 기준
    g['ugrnd_res'] = ((num(g.UGRND_FLR) >= 1) & house).astype(int)
    hh = num(g.hhld_cnt).fillna(0) + num(g.fmly_cnt).fillna(0)
    g['nonres_hh'] = ((~house) & (hh > 0)).astype(int)
    # 세대당 연면적 (공용면적 포함이라 실제보다 큼) / 14㎡ 미만
    area = num(g.p_area); res = g.use_nm.isin(['단독주택', '공동주택'])
    hh_, fm_ = num(g.hhld_cnt).fillna(0), num(g.fmly_cnt).fillna(0)
    den = hh_.where(hh_ > 0, fm_.where(fm_ > 0, (g.use_nm == '단독주택').astype(float).replace(0, float('nan'))))
    g['area_unit'] = (area / den).where(res & (area > 0)).round(1)
    g['substd_yn'] = (g.area_unit < cfg['params']['min_area_m2']).astype(float).where(g.area_unit.notna())
    roof = g.p_roof.replace({'(철근)콘크리트': '콘크리트', '기타지붕': '기타'})
    g['strct_roof'] = [(f'{s} ({r} 지붕)' if isinstance(r, str) else s) if isinstance(s, str) else (f'({r} 지붕)' if isinstance(r, str) else None)
                       for s, r in zip(g.strct_nm, roof)]
    return {'대장 결합': int(hit.sum()), '반지하 가능': int(g.ugrnd_res.sum())}


# ───────── 지상층수 보완 후보 (2026-11-27 추가) ─────────
# 건물통합정보 GRND_FLR 이 0 · 빈칸 · '*****'(넘침) 인 건물만 대상으로, 표제부 지상층수 후보를 구한다.
# 여기서는 후보(gf_pyoje)와 근거(gf_pyoje_src)만 만든다. GRND_FLR 자체는 바꾸지 않는다
# (s7_special · s7b_rent 가 원래 GRND_FLR 을 쓰므로, 실제 반영은 s9_final 에서 grnd_flr 컬럼에만 한다).
import re as _re
_norm = lambda s: _re.sub(r'\s+', ' ', str(s)).strip()
_nd = lambda s: _re.sub(r'(동|\s)', '', str(s)) if isinstance(s, str) else ''

def grnd_flr_target(g):
    v = pd.to_numeric(g.GRND_FLR, errors='coerce')
    return v.isna() | (v <= 0)

def pyoje_floor_candidates(g, cfg):
    """반환 : (gf_pyoje 값 Series, gf_pyoje_src 근거 Series). 대상이 아닌 건물은 NaN / ''.
    근거 : key(BLDRGST_PK = 표제부 jkey) · key22(22자리 일련번호 그대로) · addr(같은 주소 건물 1동 + 표제부 층수 1개)
           · addr_dong(같은 주소 여러 동 중 동명 일치 + 층수 1개) · ambiguous(표제부 여러 건, 층수가 갈림 / 건물을 못 고름) · none"""
    p = read_csv(cfg['path']('pyoje'))
    sgg = {'서울특별시 ' + v: k for k, v in cfg['gu'].items()}
    p = p[p['시군구코드명'].isin(sgg)].copy()
    p['sgg'] = p['시군구코드명'].map(sgg)
    p = p[p['주부속구분코드명'].fillna('') != '부속건축물']              # 주건축물만 (총괄표제부는 원천에 없음)
    p['flr'] = pd.to_numeric(p['지상층수'], errors='coerce')
    s = p['건축물대장일련번호'].astype(str); pre = p.sgg.map(PREFIX)
    ok = (s.str[:5] == pre) | (s.str[:5] == pre.str[:4] + '0')
    p['jkey'] = (p.sgg + '_' + s.str[5:].str.lstrip('0')).where(ok & (s.str.len() < 20))
    p['jkey22'] = (p.sgg + '_' + s).where(s.str.len() >= 20)          # 22자리 일련번호는 그대로 키로
    p['a'] = p['대지위치'].map(_norm); p['nd'] = p['동명'].map(_nd)

    tgt = grnd_flr_target(g)
    pk = g.BLDRGST_PK.astype(str).str.replace(r'\.0$', '', regex=True).where(g.BLDRGST_PK.notna(), '')
    key = (g.COL_ADM_SE + '_' + pk).where(pk.str.strip() != '')
    val = pd.Series(float('nan'), index=g.index); src = pd.Series('', index=g.index, dtype=object)
    # 같은 키에 층수가 다른 표제부가 여러 건이면 쓰지 않는다
    def by_key(col):
        q = p[p[col].notna() & (p.flr > 0)].groupby(col).flr.agg(['nunique', 'first'])
        return q[q['nunique'] == 1]['first'], set(q[q['nunique'] > 1].index)
    k1, k1_amb = by_key('jkey'); k2, k2_amb = by_key('jkey22')
    addr_cnt = g.addr.map(_norm).map(g.addr.map(_norm).value_counts())
    pa = {a: x for a, x in p[p.flr > 0].groupby('a')}
    p_any = set(p.a)
    for i in g.index[tgt]:
        k = key.get(i)
        if isinstance(k, str):
            if k in k1.index: val[i], src[i] = k1[k], 'key'; continue
            if k in k2.index: val[i], src[i] = k2[k], 'key22'; continue
            if k in k1_amb or k in k2_amb: src[i] = 'ambiguous'; continue
        a = _norm(g.at[i, 'addr']); x = pa.get(a)
        if x is None:
            src[i] = 'none'; continue
        if addr_cnt[i] == 1:
            fl = x.flr.unique()
            if len(fl) == 1: val[i], src[i] = fl[0], 'addr'
            else: src[i] = 'ambiguous'
            continue
        d = _nd(g.at[i, 'DONG_NM']) if isinstance(g.at[i, 'DONG_NM'], str) and g.at[i, 'DONG_NM'] not in ('*', '-') else ''
        h = x[x.nd == d] if d else x.iloc[0:0]
        fl = h.flr.unique()
        if len(fl) == 1: val[i], src[i] = fl[0], 'addr_dong'
        else: src[i] = 'ambiguous'
    return val, src

_run_orig = run
def run(ctx, cfg):
    info = _run_orig(ctx, cfg)
    g = ctx['bld']
    g['gf_pyoje'], g['gf_pyoje_src'] = pyoje_floor_candidates(g, cfg)
    info['층수 보완 대상(0·빈칸)'] = int(grnd_flr_target(g).sum())
    info['표제부 층수 후보'] = int(g.gf_pyoje.notna().sum())
    return info
