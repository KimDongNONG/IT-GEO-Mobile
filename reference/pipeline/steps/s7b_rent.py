"""SH·LH 공공임대 단지 → 도로명주소(→건물 폴리곤) 또는 지번(→PNU) → 우리 건물."""
import re, pandas as pd, geopandas as gpd
from .common import read_csv
from .s5_road import buld
NAME = '공공임대 단지 결합'

def road(a):
    a = re.sub(r'^(구로구|양천구|영등포구)\s*', '', a)
    m = re.match(r'\s*([가-힣0-9]+(?:로|길)(?:\s*\d+(?:가|번)?길)?)\s*(\d+)(?:-(\d+))?', a)
    return (m.group(1).replace(' ', ''), int(m.group(2)), int(m.group(3) or 0)) if m else (None, None, None)

def jib(a):
    a = re.sub(r'^.*?(\d+)(?=[가-힣]+동)', '', a)
    m = re.search(r'([가-힣]+동\d*가?)\s*(산)?\s*(\d+)(?:-(\d+))?', a)
    return (m.group(1), int(m.group(3)), int(m.group(4) or 0)) if m else (None, None, None)

def run(ctx, cfg):
    g = ctx['bld']; gus = list(cfg['gu'].values())
    B, Mg = buld(cfg)
    rn = Mg[['RN_CD', 'RN']].drop_duplicates('RN_CD')
    B = B.merge(rn, on='RN_CD', how='left')
    B['gu'] = B.SIG_CD.map(cfg['gu']); B['rd'] = B.RN.fillna('').str.replace(' ', '')
    B['pnu'] = B.SIG_CD + B.EMD_CD + B.LI_CD + B.MNTN_YN.map({'0': '1', '1': '2'}).fillna('1') + \
        B.LNBR_MNNM.astype(int).astype(str).str.zfill(4) + B.LNBR_SLNO.astype(int).astype(str).str.zfill(4)
    s = read_csv(cfg['path']('rent_sh')); s = s[s.자치구.isin(gus)].copy(); s['src'] = 'SH'
    s = s.rename(columns={'자치구': 'gu', '임대 세대수': 'rent_units'})
    l = read_csv(cfg['path']('rent_lh'))
    l = l[l.주소.fillna('').str.contains('|'.join(gus)) & (l.임대유형 == '건설임대')].copy()   # 매입임대는 구청 주소라 제외
    l['gu'] = l.주소.str.extract('(' + '|'.join(gus) + ')')[0]
    l['주소'] = l.주소.str.replace(r'^서울특별시\s*(구로구|양천구|영등포구)\s*', '', regex=True)
    l = l.drop(columns=['임대유형']).rename(columns={'주택유형': '임대유형', '세대수': 'rent_units'}); l['src'] = 'LH'
    x = pd.concat([s[['src', 'gu', '단지명', '임대유형', '주소', 'rent_units']], l[['src', 'gu', '단지명', '임대유형', '주소', 'rent_units']]], ignore_index=True)
    x[['rd', 'bn', 'bb']] = x.주소.apply(lambda a: pd.Series(road(a)))
    x[['dg', 'jb', 'jbb']] = x.주소.apply(lambda a: pd.Series(jib(a)))
    m1 = x.merge(B[['gu', 'rd', 'BULD_MNNM', 'BULD_SLNO', 'geometry', 'pnu']], left_on=['gu', 'rd', 'bn', 'bb'], right_on=['gu', 'rd', 'BULD_MNNM', 'BULD_SLNO'])
    emd = pd.DataFrame({'emd_nm': g.emd_nm, 'c': g.PNU.str[:10]}).drop_duplicates('emd_nm')
    rest = x[~x.단지명.isin(m1.단지명)].merge(emd, left_on='dg', right_on='emd_nm', how='left')
    rest['pnu'] = rest.c + '1' + rest.jb.fillna(0).astype(int).astype(str).str.zfill(4) + rest.jbb.fillna(0).astype(int).astype(str).str.zfill(4)
    m2 = rest.merge(B[['pnu', 'geometry']], on='pnu')
    M = gpd.GeoDataFrame(pd.concat([m1, m2], ignore_index=True), geometry='geometry', crs=cfg['crs'])
    cols = ['src', '단지명', '임대유형', 'rent_units']
    pt = gpd.GeoDataFrame({'i': range(len(g)), 'pnu': g.PNU.values, 'flr': pd.to_numeric(g.GRND_FLR, errors='coerce').values}, geometry=g.pt.values, crs=cfg['crs'])
    J = gpd.sjoin(pt, M[cols + ['geometry']], predicate='within').drop_duplicates('i').assign(how='건물위치')
    P = M[cols + ['pnu']].dropna(subset=['pnu']).drop_duplicates().merge(pt[['i', 'pnu']], on='pnu').assign(how='같은필지')
    A = pd.concat([J[['i'] + cols + ['how']], P[['i'] + cols + ['how']]]).drop_duplicates('i')
    miss = M[~M.단지명.isin(A.단지명)].copy(); miss['geometry'] = miss.buffer(30)
    B30 = gpd.sjoin(pt[pt.flr >= 5], miss[cols + ['geometry']], predicate='within').assign(how='30m이내 5층+')
    A = pd.concat([A, B30[['i'] + cols + ['how']]]).drop_duplicates('i').set_index('i')
    idx = pd.RangeIndex(len(g))
    for src, dst in [('src', 'rent_src'), ('단지명', 'rent_nm'), ('임대유형', 'rent_type'), ('rent_units', 'rent_units_cplx'), ('how', 'rent_how')]:
        g[dst] = A[src].reindex(idx).values
    g['rent_yn'] = pd.notna(g.rent_src).astype(int)
    return {'대상 단지': len(x), '매칭 단지': int(A.단지명.nunique()), '임대 건물': int(g.rent_yn.sum())}
