"""침수흔적도 연도별 병합 → 건물 중심점이 들어가는 침수 연도 수, 마지막 연도, 최대 침수심."""
import glob, os, re, pandas as pd, geopandas as gpd
NAME = '침수흔적도 결합'

def load(cfg):
    out = []
    for f in sorted(glob.glob(os.path.join(cfg['raw_dir'], cfg['files']['flood_dir'], '*', '*.shp'))):
        m = re.search(r'(20[0-4]\d)(?=년|\D|$)', os.path.basename(os.path.dirname(f)) + ' ' + os.path.basename(f))
        yr = int(m.group(1)) if m else None                                   # F_YR가 비었을 때만 쓰는 예비값
        z = gpd.read_file(f)
        if z.crs is None:
            z = z.set_crs(5179)
        z = z.to_crs(cfg['crs'])
        fy = pd.to_numeric(z.get('F_YR'), errors='coerce') if 'F_YR' in z else None
        yrs = (fy.fillna(yr) if yr else fy).values if fy is not None else yr
        if yrs is None: raise ValueError(f'연도를 알 수 없는 침수흔적도: {f} (F_YR 필드도, 이름의 연도도 없음)')     # 파일 안 F_YR 우선 (2022 파일에 2023 침수 섞임)
        out.append(gpd.GeoDataFrame({'yr': yrs, 'shim': pd.to_numeric(z.F_SHIM, errors='coerce')}, geometry=z.geometry.values, crs=cfg['crs']))
    return pd.concat(out, ignore_index=True)

def run(ctx, cfg):
    g = ctx['bld']; z = load(cfg)
    z = z[z.geometry.notna() & ~z.geometry.is_empty]
    z['geometry'] = z.geometry.make_valid()
    j = gpd.sjoin(gpd.GeoDataFrame({'i': range(len(g))}, geometry=g.pt.values, crs=cfg['crs']), z, predicate='within')
    a = j.groupby('i').agg(cnt=('yr', 'nunique'), last=('yr', 'max'), depth=('shim', 'max'))
    idx = pd.RangeIndex(len(g))
    g['flood_cnt'] = a.cnt.reindex(idx).fillna(0).astype(int).values
    g['flood_last'] = a['last'].reindex(idx).values
    g['flood_depth'] = a.depth.reindex(idx).fillna(0).values
    return {'연도 수': int(z.yr.nunique()), '침수 이력 건물': int((g.flood_cnt > 0).sum())}
