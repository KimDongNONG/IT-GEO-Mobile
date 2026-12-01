"""여관·여인숙(숙박업 인허가)과 고시원(서울시 고시원 현황)을 지번 주소 → PNU로 건물에 붙인다."""
import numpy as np, pandas as pd
from .common import read_csv, addr_to_pnu, emd_table
NAME = '숙박업·고시원 결합'

def emd_code(cfg):
    u = emd_table(cfg)
    return {(r.gu_nm, r.EMD_NM): r.code10 for r in u.itertuples()}

def pick_one(g, pnus):
    """필지에 건물이 여러 동이면 숙박·근생 용도 중 가장 높은 건물, 없으면 가장 높은 건물 1동."""
    sub = g[g.PNU.isin(pnus)].copy()
    sub['pref'] = sub.use_nm.fillna('').str.contains('숙박|근린생활').astype(int)
    sub['flr'] = pd.to_numeric(sub.GRND_FLR, errors='coerce').fillna(0)
    return sub.sort_values(['pref', 'flr'], ascending=False).drop_duplicates('PNU')

def run(ctx, cfg):
    g = ctx['bld']; ec = emd_code(cfg)
    # 여관·여인숙: 영업 중만
    l = read_csv(cfg['path']('lodge'))
    l = l[(l.영업상태명 == '영업/정상') & l.위생업태명.isin(['여관업', '여인숙업'])].copy()
    l['pnu'] = l.지번주소.map(lambda a: addr_to_pnu(a, ec))
    l = l[l.pnu.isin(set(g.PNU))]
    l['type'] = l.위생업태명.str.replace('업', '', regex=False)
    l['rooms'] = pd.to_numeric(l.한실수, errors='coerce').fillna(0) + pd.to_numeric(l.양실수, errors='coerce').fillna(0)
    lp = l.groupby('pnu').agg(type=('type', 'first'), nm=('사업장명', 'first'), rooms=('rooms', 'sum'))
    g['lodge_type'] = g.PNU.map(lp.type); g['lodge_nm'] = g.PNU.map(lp.nm)
    one = pick_one(g, lp.index)
    g['lodge_rooms'] = np.nan
    g.loc[one.index, 'lodge_rooms'] = one.PNU.map(lp.rooms).values
    # 고시원
    x = pd.read_excel(cfg['path']('goshi'), dtype=str)
    x['pnu'] = x.주소.map(lambda a: addr_to_pnu(a, ec))
    x = x[x.pnu.isin(set(g.PNU))].copy()
    x['area'] = pd.to_numeric(x['영업장면적(㎡)'], errors='coerce')
    xp = x.groupby('pnu').agg(nm=('상호', '/'.join), area=('area', 'sum'))
    g['goshi_yn'] = g.PNU.isin(xp.index).astype(int); g['goshi_nm'] = g.PNU.map(xp.nm)
    one = pick_one(g, xp.index)
    g['goshi_units'] = np.nan
    g.loc[one.index, 'goshi_units'] = (one.PNU.map(xp.area) / cfg['params']['goshi_m2_per_hh']).round().values
    return {'여관·여인숙 업소': len(l), '고시원 업소': len(x), '고시원 건물': int(g.goshi_yn.sum())}
