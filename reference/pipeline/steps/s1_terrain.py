"""수치지형도 1:5000 DXF(등고선·표고점) → 5 m DEM → Horn 경사 → 건물 중심점 샘플링."""
import glob, os, zipfile, tempfile
import numpy as np, geopandas as gpd, shapely
from scipy.interpolate import griddata
NAME = '고도·경사 (수치지형도 DEM)'
CONTOUR = ['F0017111', 'F0017114']   # 주곡선, 계곡선
SPOT = 'F0027217'                    # 표고점 (Z 있는 선)

def dxf_points(dxf_files):
    P = []
    for f in dxf_files:
        g = gpd.read_file(f)
        P.append(shapely.get_coordinates(g[g.Layer.isin(CONTOUR)].geometry.values, include_z=True))
        for geom in g[g.Layer == SPOT].geometry:
            P.append(shapely.get_coordinates(geom, include_z=True).mean(axis=0, keepdims=True))
    P = np.vstack(P); P = P[~np.isnan(P[:, 2])]
    return np.unique(np.round(P, 1), axis=0)

def build_dem(P, res):
    x0, y0, x1, y1 = P[:, 0].min(), P[:, 1].min(), P[:, 0].max(), P[:, 1].max()
    xs = np.arange(x0, x1, res) + res / 2; ys = np.arange(y1, y0, -res) - res / 2
    GX, GY = np.meshgrid(xs, ys)
    Z = griddata(P[:, :2], P[:, 2], (GX, GY), method='linear')
    return Z, (x0, y1, res)

def horn(Z, res):
    Zp = np.pad(Z, 1, mode='edge')
    a, b, c = Zp[:-2, :-2], Zp[:-2, 1:-1], Zp[:-2, 2:]
    d, f = Zp[1:-1, :-2], Zp[1:-1, 2:]
    g, h, i = Zp[2:, :-2], Zp[2:, 1:-1], Zp[2:, 2:]
    dzdx = ((c + 2 * f + i) - (a + 2 * d + g)) / (8 * res); dzdy = ((g + 2 * h + i) - (a + 2 * b + c)) / (8 * res)
    return np.degrees(np.arctan(np.hypot(dzdx, dzdy)))

def run(ctx, cfg):
    g = ctx['bld']; res = cfg['params']['dem_res']
    with tempfile.TemporaryDirectory() as tmp:
        for z in glob.glob(os.path.join(cfg['raw_dir'], cfg['files']['dxf_glob'])):
            zipfile.ZipFile(z).extractall(tmp)
        files = sorted(glob.glob(os.path.join(tmp, '**', '*.dxf'), recursive=True))
        P = dxf_points(files)
    Z, (x0, y1, res) = build_dem(P, res); S = horn(Z, res)
    ctx['dem'] = (Z, S, (x0, y1, res))
    pt = gpd.GeoSeries(g.pt, crs=cfg['crs'])
    col = ((pt.x - x0) / res).astype(int).values; row = ((y1 - pt.y) / res).astype(int).values
    ok = (row >= 0) & (row < Z.shape[0]) & (col >= 0) & (col < Z.shape[1])
    e = np.full(len(g), np.nan); s = e.copy()
    e[ok] = Z[row[ok], col[ok]]; s[ok] = S[row[ok], col[ok]]
    g['elev_m'] = np.round(e, 1); g['slope_deg'] = np.round(s, 1)
    return {'도엽 수': len(files), '점 수': len(P), '고도 없음': int(np.isnan(e).sum())}
