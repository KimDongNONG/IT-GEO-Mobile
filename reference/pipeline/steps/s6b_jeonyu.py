"""건축물대장 전유부 → 건물별 실제 호 수, 지하 호 수."""
import re, numpy as np, pandas as pd
from .common import read_csv
NAME = '전유부 결합 (호 수)'
norm = lambda s: re.sub(r'\s+', ' ', str(s)).strip()
nd = lambda s: re.sub(r'(동|\s)', '', str(s)) if isinstance(s, str) else ''

def base_units(g):
    """대장 세대수(없으면 가구수) + 숙박 객실 + 고시원 추정."""
    n = lambda c: pd.to_numeric(g[c], errors='coerce').fillna(0)
    hh, fm, lr, gu = n('hhld_cnt'), n('fmly_cnt'), n('lodge_rooms'), n('goshi_units')
    base = np.where(hh > 0, hh, fm)
    src = np.where(hh > 0, '대장세대수', np.where(fm > 0, '대장가구수', ''))
    parts = [pd.Series(src)]
    for v, nm in [(lr, '숙박객실'), (gu, '고시원추정')]:
        parts.append(pd.Series(np.where(v.values > 0, nm, '')))
    label = pd.concat(parts, axis=1).apply(lambda r: '+'.join(x for x in r if x), axis=1)
    total = base + lr.values + gu.values
    return pd.Series(total, index=g.index), pd.Series(label.values, index=g.index)

def run(ctx, cfg):
    g = ctx['bld']; codes = {'서울특별시 ' + v for v in cfg['gu'].values()}
    u, src = base_units(g)
    cols = ['대지위치', '시군구코드명', '동명', '호명', '층구분코드명', '층번호']
    parts = [c[c['시군구코드명'].isin(codes)][cols] for c in read_csv(cfg['path']('jeonyu'), usecols=cols, chunksize=500000)]
    j = pd.concat(parts, ignore_index=True)
    # 주소 + 동명으로 건물 1동을 정한다 (못 정하면 버림)
    b = pd.DataFrame({'a': g.addr.map(norm), 'nd': g.DONG_NM.map(nd), 'u': u.values}, index=g.index)
    j['a'] = j['대지위치'].map(norm); j['nd'] = j['동명'].map(nd)
    grp = {a: x for a, x in b.groupby('a')}; res = {}
    for a, n_ in j[['a', 'nd']].drop_duplicates().itertuples(index=False):
        x = grp.get(a); r = None
        if x is not None:
            h = x[x.nd == n_] if n_ else x.iloc[0:0]
            if len(h) == 1: r = h.index[0]
            elif len(x[x.u > 0]) == 1: r = x[x.u > 0].index[0]
            elif len(x) == 1: r = x.index[0]
        res[(a, n_)] = r
    j['bi'] = [res[k] for k in zip(j.a, j.nd)]
    j = j[j.bi.notna() & (j['호명'].fillna('').str.strip() != '')]
    j['flr'] = j['층구분코드명'] + j['층번호'].astype(str)
    j = j.drop_duplicates(['bi', 'flr', '호명'])
    ho = j.groupby('bi').size(); ug = j[j['층구분코드명'] == '지하'].groupby('bi').size()
    h = pd.Series(g.index.map(ho), index=g.index).fillna(0)
    single = g.USABILITY.astype(str) == '01000'
    units = np.maximum(u, h)
    units = np.where(single & (units == 0), 1, units)
    src = np.where(h > u, '전유부호수', np.where(single & (u == 0), '단독최소1', src))
    g['units'] = pd.Series(units, index=g.index).where((units > 0) | (src != ''))
    g['units_src'] = src
    g['ugrnd_units'] = pd.Series(g.index.map(ug), index=g.index).fillna(0).where(g.use_nm == '공동주택')
    ctx['jeonyu'] = j
    # 지상층수 보완 후보 (2026-11-27 추가) : 위에서 건물 1동으로 정해진 전유부만, 지상 층번호 최대값 (1~80층)
    fl = pd.to_numeric(j['층번호'], errors='coerce')
    up = j[(j['층구분코드명'] == '지상') & fl.between(1, 80)]
    g['gf_jeonyu'] = pd.Series(g.index.map(pd.to_numeric(up['층번호'], errors='coerce').groupby(up.bi).max()), index=g.index)
    return {'전유부 호 (3개 구)': len(parts and j), '호 수로 올린 건물': int((src == '전유부호수').sum())}
