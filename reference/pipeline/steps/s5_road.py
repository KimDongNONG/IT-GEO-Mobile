"""도로명주소 건물(TL_SPBD_BULD) → 접한 도로구간(TL_SPRD_MANAGE)의 도로폭. 4 m 미만이면 좁은 도로."""
import glob, os, pandas as pd, geopandas as gpd
NAME = '도로폭 (좁은 도로)'

def buld(cfg, with_road_name=False):
    Bs, Ms = [], []
    for m in sorted(glob.glob(os.path.join(cfg['raw_dir'], cfg['files']['road_glob']))):
        d = m.replace('TL_SPRD_MANAGE.shp', 'TL_SPBD_BULD.shp')
        Bs.append(gpd.read_file(d, encoding='cp949').set_crs(5179, allow_override=True))
        Ms.append(gpd.read_file(d.replace('TL_SPBD_BULD.shp', 'TL_SPRD_MANAGE.dbf'), encoding='cp949'))
    B = gpd.GeoDataFrame(pd.concat(Bs, ignore_index=True), crs=5179).to_crs(cfg['crs'])
    M = pd.concat(Ms, ignore_index=True)
    return B, M

def run(ctx, cfg):
    g = ctx['bld']; B, M = buld(cfg)
    M = M[['SIG_CD', 'RDS_MAN_NO', 'RN', 'ROAD_BT']].drop_duplicates(['SIG_CD', 'RDS_MAN_NO'])
    B = B.merge(M, left_on=['RDS_SIG_CD', 'RDS_MAN_NO'], right_on=['SIG_CD', 'RDS_MAN_NO'], how='left')
    pt = gpd.GeoDataFrame({'i': range(len(g))}, geometry=g.pt.values, crs=cfg['crs'])
    j = gpd.sjoin(pt, B[['RN', 'ROAD_BT', 'geometry']], predicate='within').drop_duplicates('i')
    rest = pt[~pt.i.isin(j.i)]
    j2 = gpd.sjoin_nearest(rest, B[['RN', 'ROAD_BT', 'geometry']], max_distance=10).drop_duplicates('i')
    J = pd.concat([j, j2]).set_index('i')
    idx = pd.RangeIndex(len(g))
    g['road_nm'] = J.RN.reindex(idx).values
    g['road_width'] = J.ROAD_BT.reindex(idx).values
    g['narrow_rd'] = pd.Series((g.road_width < cfg['params']['narrow_m']).astype(int)).where(pd.notna(g.road_width)).values
    return {'도로폭 있음': int(pd.notna(g.road_width).sum()), '좁은 도로': int((g.narrow_rd == 1).sum())}
