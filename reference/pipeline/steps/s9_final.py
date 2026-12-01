"""컬럼 정리 → 3gu_bld_final.csv (57컬럼), 3gu_bld_db.csv (35컬럼)."""
import numpy as np, pandas as pd
NAME = '컬럼 정리·저장'

FINAL = ['bld_id', 'pnu', 'sgg_cd', 'emd_nm', 'addr', 'bld_nm', 'use_cd', 'use_nm', 'grnd_flr', 'ugrnd_flr', 'useapr_day', 'viol_yn',
         'hhld_cnt', 'fmly_cnt', 'units', 'units_src', 'nonres_hh', 'ugrnd_res', 'lodge_type', 'lodge_nm', 'lodge_rooms', 'goshi_yn',
         'goshi_nm', 'goshi_units', 'elev_m', 'slope_deg', 'flood_cnt', 'flood_last', 'flood_depth', 'price_type', 'price_m2', 'price_pct',
         'hosp_nm', 'hosp_dist', 'bus_nm', 'bus_dist', 'welf_nm', 'welf_dist', 'lng', 'lat', 'rent_src', 'rent_nm', 'rent_type',
         'rent_units_cplx', 'rent_yn', 'road_nm', 'road_width', 'narrow_rd', 'net_snap_m', 'hosp_dist_line', 'bus_dist_line',
         'welf_dist_line', 'eq_dsgn', 'area_unit', 'substd_yn', 'strct_roof', 'ugrnd_units']
DB = ['bld_id', 'sgg_cd', 'emd_nm', 'addr', 'bld_nm', 'dong_nm', 'use_cd', 'use_nm', 'grnd_flr', 'ugrnd_flr', 'useapr_day', 'viol_yn',
      'units', 'ugrnd_res', 'nonres_hh', 'sp_type', 'sp_nm', 'elev_m', 'slope_deg', 'flood_cnt', 'flood_depth', 'price_type', 'price_pct',
      'hosp_nm', 'hosp_dist', 'bus_nm', 'bus_dist', 'welf_nm', 'welf_dist', 'lng', 'lat', 'rent_yn', 'narrow_rd', 'strct_nm', 'ugrnd_units']
RENAME = {'UFID': 'bld_id', 'PNU': 'pnu', 'COL_ADM_SE': 'sgg_cd', 'BLD_NM': 'bld_nm', 'DONG_NM': 'dong_nm', 'USABILITY': 'use_cd',
          'GRND_FLR': 'grnd_flr', 'UGRND_FLR': 'ugrnd_flr', 'USEAPR_DAY': 'useapr_day', 'VIOL_BD_YN': 'viol_yn'}
INT = ['grnd_flr', 'ugrnd_flr', 'viol_yn', 'hhld_cnt', 'fmly_cnt', 'units', 'nonres_hh', 'ugrnd_res', 'lodge_rooms', 'goshi_yn',
       'goshi_units', 'flood_cnt', 'flood_last', 'price_m2', 'rent_units_cplx', 'rent_yn', 'narrow_rd', 'eq_dsgn', 'substd_yn', 'ugrnd_units']

def fmt(s, as_int):
    """정수형 컬럼은 소수점 없이, 실수 컬럼은 10.0처럼, 빈 값은 빈칸."""
    def one(v):
        if v is None or (isinstance(v, float) and np.isnan(v)): return ''
        if isinstance(v, (float, np.floating, int, np.integer)):
            return str(int(v)) if as_int else repr(float(v))
        return str(v)
    return s.map(one)

def run(ctx, cfg):
    g = ctx['bld'].rename(columns=RENAME)
    g['dong_nm'] = g.dong_nm.where(~g.dong_nm.isin(['*', '-']))
    g['sp_type'] = np.where(g.goshi_yn == 1, '고시원', g.lodge_type)
    g['sp_nm'] = np.where(g.goshi_yn == 1, g.goshi_nm, g.lodge_nm)
    g['grnd_flr'], ctx['grnd_flr_fill'] = fill_grnd_flr(g)
    for c in INT:
        g[c] = pd.to_numeric(g[c], errors='coerce')
    final = pd.DataFrame({c: fmt(g[c], c in INT) for c in FINAL})
    db = pd.DataFrame({c: fmt(g[c], c in INT) for c in DB}).drop_duplicates('bld_id')
    ctx['final'], ctx['db'] = final, db
    return {'final': f'{len(final):,}행 × {final.shape[1]}', 'db': f'{len(db):,}행 × {db.shape[1]}'}


def fill_grnd_flr(g):
    """지상층수 보완 (2026-11-27 추가). 건물통합정보 값이 양수면 그대로, 0 · 빈칸 · '*****' 일 때만
    표제부 후보(s6_register) → 없으면 전유부 후보(s6b_jeonyu). 두 값이 충돌하면(전유부 최고층 > 표제부 지상층수) 보완하지 않는다.
    근거가 없으면 원래 값(0 / 빈칸) 그대로. 반환 : (새 grnd_flr, 보완 기록 DataFrame — CSV 스키마에는 넣지 않음)"""
    old = pd.to_numeric(g.grnd_flr, errors='coerce')
    tgt = old.isna() | (old <= 0)
    pv = pd.to_numeric(g.get('gf_pyoje'), errors='coerce') if 'gf_pyoje' in g else pd.Series(np.nan, index=g.index)
    ps = g['gf_pyoje_src'].fillna('') if 'gf_pyoje_src' in g else pd.Series('', index=g.index)
    jv = pd.to_numeric(g.get('gf_jeonyu'), errors='coerce') if 'gf_jeonyu' in g else pd.Series(np.nan, index=g.index)
    new = g.grnd_flr.copy(); res = pd.Series('', index=g.index, dtype=object)
    for i in g.index[tgt]:
        p, s, j = pv[i], ps[i], jv[i]
        if p > 0:
            if j > p: res[i] = 'conflict'
            else: new[i] = p; res[i] = 'pyoje_' + s
        elif s == 'ambiguous': res[i] = 'ambiguous'
        elif j > 0: new[i] = j; res[i] = 'jeonyu'
        else: res[i] = 'none'
    log = pd.DataFrame({'bld_id': g.UFID if 'UFID' in g else g.bld_id, 'old_grnd_flr': g.grnd_flr, 'new_grnd_flr': new,
                        'pyoje_flr': pv, 'pyoje_src': ps, 'jeonyu_max_flr': jv, 'result': res})[tgt]
    return new, log
