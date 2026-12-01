"""시설(병원·버스정류장·복지시설) 목록 정리 → 도로망(도로명주소 도로구간) 최단거리 + 직선거리."""
import glob, os, re, numpy as np, pandas as pd, geopandas as gpd, shapely, scipy.sparse as sp
from shapely.ops import unary_union
from scipy.sparse.csgraph import dijkstra, connected_components
from scipy.spatial import cKDTree
from .common import read_csv
NAME = '시설 거리 (도로망)'
HOSP_KIND = ['의원', '병원', '종합병원', '상급종합', '보건소', '보건지소']

def area_mask(ctx, cfg):
    g = ctx['bld']
    return unary_union(g.geometry.values).convex_hull.buffer(cfg['params']['fac_buffer_m'])

def fac_hosp(cfg, mask):
    r = read_csv(cfg['path']('hosp'))
    r = r[r.종별코드명.isin(HOSP_KIND)]
    p = gpd.GeoDataFrame(r, geometry=gpd.points_from_xy(pd.to_numeric(r['좌표(X)'], errors='coerce'), pd.to_numeric(r['좌표(Y)'], errors='coerce')), crs=4326).to_crs(cfg['crs'])
    p = p[p.within(mask)]
    return pd.DataFrame({'name': p.요양기관명.values, 'x': p.geometry.x.values, 'y': p.geometry.y.values})

def fac_bus(cfg, mask):
    r = read_csv(cfg['path']('bus')).apply(lambda s: s.str.replace('﻿', '', regex=False))
    r = r[(r.정류장이용여부 == '1') & (r.가상정류장여부 == '0')]          # 운영 중, 가상·미정차 제외
    p = gpd.GeoDataFrame(r, geometry=gpd.points_from_xy(pd.to_numeric(r.좌표X, errors='coerce'), pd.to_numeric(r.좌표Y, errors='coerce')), crs=4326).to_crs(cfg['crs'])
    p = p[p.within(mask)]
    return pd.DataFrame({'name': p.정류장명.values, 'x': p.geometry.x.values, 'y': p.geometry.y.values})

_RD = re.compile(r'(구로구|양천구|영등포구)\s+([가-힣0-9]+(?:로|길)(?:\s*\d+(?:가|번)?길)?)\s*(\d+)(?:-(\d+))?')

def fac_welf(ctx, cfg):
    """시설 주소(도로명) → 표제부 도로명주소 → 대장 결합된 건물 중심점."""
    p = ctx['pyoje'].reset_index(); g = ctx['bld']
    gu_nm = {'서울특별시 ' + v: v for v in cfg['gu'].values()}
    p['gu'] = p['시군구코드명'].map(gu_nm); p['rd'] = p['새주소도로코드명'].fillna('').str.replace(' ', '')
    p['bn'] = pd.to_numeric(p['새주소주지번'], errors='coerce'); p['bb'] = pd.to_numeric(p['새주소부지번'], errors='coerce').fillna(0)
    key = g.COL_ADM_SE + '_' + g.BLDRGST_PK.astype(str)
    pos = pd.DataFrame({'jkey': key, 'x': g.pt.x, 'y': g.pt.y}).drop_duplicates('jkey').set_index('jkey')
    p = p.join(pos, on='jkey').dropna(subset=['x'])
    full = p.drop_duplicates(['gu', 'rd', 'bn', 'bb']).set_index(['gu', 'rd', 'bn', 'bb'])
    main = p.drop_duplicates(['gu', 'rd', 'bn']).set_index(['gu', 'rd', 'bn'])
    rows = []
    for f in glob.glob(os.path.join(cfg['raw_dir'], cfg['files']['welf_glob'])):
        for r in read_csv(f).itertuples():
            m = _RD.search(str(r.시설주소))
            if not m: continue
            k = (m[1], m[2].replace(' ', ''), float(m[3]), float(m[4] or 0))
            if k in full.index: hit = full.loc[k]
            elif k[:3] in main.index: hit = main.loc[k[:3]]
            else: continue
            rows.append((r.시설명, hit.x, hit.y))
    return pd.DataFrame(rows, columns=['name', 'x', 'y'])

def road_graph(cfg):
    D = sorted(glob.glob(os.path.join(cfg['raw_dir'], cfg['files']['road_glob'])))
    M = pd.concat([gpd.read_file(d, encoding='cp949').set_crs(5179, allow_override=True) for d in D]).to_crs(cfg['crs'])
    lines = shapely.segmentize(shapely.get_parts(unary_union(M.geometry.values)), 20)
    P = [np.asarray(l.coords)[:, :2] for l in lines]
    allc = np.vstack(P); key = np.round(allc * 2).astype(np.int64)        # 0.5 m 격자로 꼭짓점 합치기
    uniq, inv = np.unique(key, axis=0, return_inverse=True); inv = inv.ravel(); nodes = uniq / 2.0
    rows, cols, ws, off = [], [], [], 0
    for c in P:
        k = inv[off:off + len(c)]; off += len(c)
        rows += list(k[:-1]); cols += list(k[1:]); ws += list(np.hypot(*np.diff(c, axis=0).T))
    n = len(nodes); rows = np.array(rows); cols = np.array(cols); ws = np.maximum(np.array(ws), 0.01)
    _, lab = connected_components(sp.coo_matrix((ws, (rows, cols)), shape=(n, n)), directed=False)
    keep = lab == np.bincount(lab).argmax()
    return nodes, rows, cols, ws, cKDTree(nodes[keep]), np.where(keep)[0]

def run(ctx, cfg):
    g = ctx['bld']; mask = area_mask(ctx, cfg)
    facs = {'hosp': fac_hosp(cfg, mask), 'bus': fac_bus(cfg, mask), 'welf': fac_welf(ctx, cfg)}
    ctx['facs'] = facs
    nodes, rows, cols, ws, tree, idx = road_graph(cfg); n = len(nodes)
    bxy = np.c_[g.pt.x, g.pt.y]; bd, bi = tree.query(bxy); bnode = idx[bi]
    g['net_snap_m'] = np.round(bd, 1)
    rep = {}
    for k, fc in facs.items():
        fxy = fc[['x', 'y']].values
        # 직선
        sd, si = cKDTree(fxy).query(bxy)
        g[f'{k}_dist_line'] = np.round(sd, 1)
        # 도로망: 시설마다 가상 노드를 붙이고 한 번에 다익스트라
        fd, fi = tree.query(fxy); fnode = idx[fi]; V = n + np.arange(len(fc))
        G = sp.csr_matrix((np.r_[ws, ws, fd, fd], (np.r_[rows, cols, V, fnode], np.r_[cols, rows, fnode, V])), shape=(n + len(fc),) * 2)
        dist, _, src = dijkstra(G, directed=False, indices=V, min_only=True, return_predecessors=True)
        g[f'{k}_nm'] = fc.name.values[src[bnode] - n]
        g[f'{k}_dist'] = np.round(bd + dist[bnode], 1)
        rep[k] = len(fc)
    return {f'{k} 시설 수': v for k, v in rep.items()}
