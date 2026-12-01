"""새 결과가 정상인지 확인하고, 이전 버전과 컬럼별로 비교한다. 실패 항목이 있으면 ok=False (DB 교체 안 함)."""
import os, pandas as pd

def check(final, db, prev_dir=None):
    rules = []
    def rule(name, cond, detail=''):
        rules.append({'rule': name, 'ok': bool(cond), 'detail': str(detail)})
    rule('final 57컬럼', final.shape[1] == 57, final.shape[1])
    rule('db 35컬럼', db.shape[1] == 35, db.shape[1])
    rule('db bld_id 중복 없음', not db.bld_id.duplicated().any())
    for c in ['elev_m', 'slope_deg', 'flood_cnt', 'hosp_dist', 'bus_dist', 'welf_dist', 'lng', 'lat']:
        rule(f'{c} 100% 채움', (db[c] != '').all(), f"빈칸 {(db[c] == '').sum()}")
    lng = pd.to_numeric(db.lng); lat = pd.to_numeric(db.lat)
    rule('위경도가 서울 서남부 범위', lng.between(126.7, 127.0).all() and lat.between(37.4, 37.6).all())
    summary = {'건물 수': len(db), '침수 이력 건물': int((pd.to_numeric(db.flood_cnt) > 0).sum()),
               '반지하 가능': int((db.ugrnd_res == '1').sum()), '임대 건물': int((db.rent_yn == '1').sum())}
    diff = {}
    if prev_dir and os.path.exists(os.path.join(prev_dir, '3gu_bld_db.csv')):
        old = pd.read_csv(os.path.join(prev_dir, '3gu_bld_db.csv'), dtype=str, keep_default_na=False)
        new_ids, old_ids = set(db.bld_id), set(old.bld_id)
        summary['새로 생긴 건물'] = len(new_ids - old_ids); summary['사라진 건물'] = len(old_ids - new_ids)
        rule('건물 수 변화 5% 이내', abs(len(db) - len(old)) <= 0.05 * len(old), f'{len(old)} → {len(db)}')
        m = db.merge(old, on='bld_id', suffixes=('', '_old'))
        for c in db.columns:
            if c == 'bld_id' or c + '_old' not in m: continue
            a, b = m[c], m[c + '_old']
            na, nb = pd.to_numeric(a, errors='coerce'), pd.to_numeric(b, errors='coerce')
            same = (a == b) | ((na - nb).abs() < 0.11)        # 반올림(0.1) 차이는 같은 값으로 봄
            if (~same).any(): diff[c] = int((~same).sum())
        if 'flood_cnt' in diff:
            summary['침수 이력 변화'] = int((pd.to_numeric(m.flood_cnt) - pd.to_numeric(m.flood_cnt_old)).clip(lower=0).gt(0).sum())
    return {'ok': all(r['ok'] for r in rules), 'rules': rules, 'summary': summary, 'changed_cells': diff}

def dummy_check(db, dummy_files):
    """더미 가구가 새 건물 데이터와 맞는지: 건물이 사라졌는지, 지하·층수·수용량이 맞는지."""
    import re
    b = db.set_index('bld_id')
    gf = pd.to_numeric(b.grnd_flr, errors='coerce'); uf = pd.to_numeric(b.ugrnd_flr, errors='coerce')
    units = pd.to_numeric(b.units, errors='coerce')
    out = {'파일': [], '가구': 0}
    issues = {'건물 없음': 0, '지하층 없는 건물의 지하 가구': 0, '층수보다 높은 층 가구': 0, '수용량 초과 건물': 0}
    samples = {k: [] for k in issues}
    hh_all = []
    for f in dummy_files:
        # 구로·양천 = CP949·탭·영문 머리글 / 영등포 = UTF-8(BOM)·쉼표·한글 머리글 (11/20)
        with open(f, 'rb') as fh:
            utf8 = fh.read(3) == b'\xef\xbb\xbf'
        if utf8:
            d = pd.read_csv(f, sep=',', encoding='utf-8-sig', dtype=str, usecols=['세대_고유번호', '건물_고유번호', '층수'])
            d = d.rename(columns={'세대_고유번호': 'hh_id', '건물_고유번호': 'bld_id', '층수': 'res_flr'})
        else:
            d = pd.read_csv(f, sep='\t', encoding='cp949', dtype=str, usecols=['hh_id', 'bld_id', 'res_flr'])
        # hh_id 는 구마다 1부터라 가구 중복 제거는 파일(구)마다 따로 한다
        hh = d.drop_duplicates('hh_id').assign(file=os.path.basename(f)); hh_all.append(hh); out['파일'].append(os.path.basename(f))
    if not hh_all:
        return {'ok': True, 'note': '더미 파일 없음'}
    hh = pd.concat(hh_all); out['가구'] = len(hh)
    miss = ~hh.bld_id.isin(b.index); issues['건물 없음'] = int(miss.sum()); samples['건물 없음'] = hh[miss].bld_id.head(5).tolist()
    h = hh[~miss].copy()
    under = h.res_flr.fillna('').str.startswith('지하')
    bad_u = under & (h.bld_id.map(uf).fillna(0) < 1); issues['지하층 없는 건물의 지하 가구'] = int(bad_u.sum())
    fl = h.res_flr.fillna('').map(lambda s: int(m.group(1)) if (m := re.match(r'^(\d+)층', s)) else None)
    bad_f = fl.notna() & (fl > h.bld_id.map(gf)); issues['층수보다 높은 층 가구'] = int(bad_f.sum())
    n = h.groupby('bld_id').size(); over = n[n > n.index.map(units).fillna(0) * 1.0]
    over = over[over.index.map(units).fillna(0) > 0]
    issues['수용량 초과 건물'] = int(len(over))
    for k, m in [('지하층 없는 건물의 지하 가구', bad_u), ('층수보다 높은 층 가구', bad_f)]:
        samples[k] = h[m].bld_id.head(5).tolist()
    samples['수용량 초과 건물'] = over.head(5).index.tolist()
    return {'ok': issues['건물 없음'] == 0, **out, 'issues': issues, 'samples': samples}
