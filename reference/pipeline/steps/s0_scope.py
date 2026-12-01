"""건물통합정보에서 3개 구만 남기고 대표점(중심점)을 만든다.
기존 csv의 lng/lat·고도·시설거리가 모두 중심점 기준이라 같은 점을 쓴다."""
import geopandas as gpd
NAME = '3개 구 건물 추출'

def run(ctx, cfg):
    codes = "','".join(cfg['gu'])
    g = gpd.read_file(cfg['path']('building'), where=f"COL_ADM_SE IN ('{codes}')", engine='pyogrio')
    g = g.to_crs(cfg['crs'])
    g['pt'] = g.geometry.centroid
    ctx['bld'] = g
    return {'건물 수': len(g), '중복 UFID': int(g.UFID.duplicated().sum())}
