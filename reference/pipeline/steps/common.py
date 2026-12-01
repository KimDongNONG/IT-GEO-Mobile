import os, re, glob, yaml, pandas as pd, geopandas as gpd

def load_cfg(path=None):
    path = path or os.path.join(os.path.dirname(__file__), '..', 'config.yaml')
    cfg = yaml.safe_load(open(path, encoding='utf-8'))
    cfg['path'] = lambda k: os.path.join(cfg['raw_dir'], cfg['files'][k])
    return cfg

def read_csv(p, **kw):
    """공공데이터 csv는 utf-8/cp949가 섞여 있어 둘 다 시도한다."""
    for enc in ('utf-8-sig', 'cp949'):
        try:
            return pd.read_csv(p, encoding=enc, dtype=str, **kw)
        except UnicodeDecodeError:
            continue
    return pd.read_csv(p, encoding='cp949', encoding_errors='replace', dtype=str, **kw)

_JIBUN = re.compile(r'(?P<gu>\S+구)\s+(?P<dong>\S+?(?:동|가|로)\d*가?)\s+(?P<san>산\s*)?(?P<bon>\d+)(?:-(?P<bu>\d+))?')

def addr_to_pnu(addr, emd_code):
    """'서울특별시 구로구 구로동 123-4' -> PNU 19자리. emd_code: {(구, 동): 법정동코드10}"""
    if not isinstance(addr, str):
        return None
    m = _JIBUN.search(addr.replace('번지', ' '))
    if not m:
        return None
    code = emd_code.get((m['gu'], m['dong']))
    if not code:
        return None
    return f"{code}{'2' if m['san'] else '1'}{int(m['bon']):04d}{int(m['bu'] or 0):04d}"

def emd_table(cfg):
    u = gpd.read_file(cfg['path']('umd'), encoding='cp949', ignore_geometry=True)
    u = u[u.COL_ADM_SE.isin(cfg['gu'])]
    u['code10'] = u.EMD_CD + '00'
    u['gu_nm'] = u.COL_ADM_SE.map(cfg['gu'])
    return u
