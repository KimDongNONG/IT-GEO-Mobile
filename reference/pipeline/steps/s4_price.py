"""개별·공동주택 공시가격 → 필지(PNU)별 ㎡당 가격 중앙값 → 건물에 결합, 구·유형 안 백분위."""
import pandas as pd
from .common import read_csv
NAME = '공시가격 결합'

def per_m2(df, price, area):
    p = pd.to_numeric(df[price], errors='coerce'); a = pd.to_numeric(df[area], errors='coerce')
    df = df.assign(v=p / a)[(a > 0) & p.notna()]
    return df.groupby('고유번호').v.median()

def run(ctx, cfg):
    g = ctx['bld']; codes = tuple(cfg['gu'])
    h = read_csv(cfg['path']('price_house'), usecols=['고유번호', '건물산정연면적', '주택가격'])
    a = read_csv(cfg['path']('price_apt'), usecols=['고유번호', '전용면적', '공시가격'])
    h = h[h.고유번호.str[:5].isin(codes)]; a = a[a.고유번호.str[:5].isin(codes)]
    hm = per_m2(h, '주택가격', '건물산정연면적'); am = per_m2(a, '공시가격', '전용면적')
    use = g.USABILITY.astype(str).str[:2]
    hv = g.PNU.map(hm); av = g.PNU.map(am)
    g['price_type'] = None
    g.loc[(use == '01') & hv.notna(), 'price_type'] = '개별'
    g.loc[(use == '02') & av.notna(), 'price_type'] = '공동'
    g['price_m2'] = hv.where(g.price_type == '개별', av.where(g.price_type == '공동')).round(0)
    g['price_pct'] = (g.groupby(['COL_ADM_SE', 'price_type']).price_m2.rank(pct=True) * 100).round(1)
    return {'개별': int((g.price_type == '개별').sum()), '공동': int((g.price_type == '공동').sum())}
