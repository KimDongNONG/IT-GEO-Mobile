"""법정동명, 지번 주소, 위경도."""
import geopandas as gpd
from .common import emd_table
NAME = '주소·위경도'

def run(ctx, cfg):
    g = ctx['bld']; u = emd_table(cfg).set_index('code10')
    g['emd_nm'] = g.PNU.str[:10].map(u.EMD_NM)
    gu = g.COL_ADM_SE.map(cfg['gu'])
    san = g.PNU.str[10].map({'2': '산'}).fillna('')
    bon = g.PNU.str[11:15].astype(int).astype(str); bu = g.PNU.str[15:19].astype(int)
    g['addr'] = '서울특별시 ' + gu + ' ' + g.emd_nm + ' ' + san + bon + bu.map(lambda b: f'-{b}' if b else '')
    ll = gpd.GeoSeries(g.pt, crs=cfg['crs']).to_crs(4326)
    g['lng'] = ll.x.round(7); g['lat'] = ll.y.round(7)
    return {'동 이름 없음': int(g.emd_nm.isna().sum())}
