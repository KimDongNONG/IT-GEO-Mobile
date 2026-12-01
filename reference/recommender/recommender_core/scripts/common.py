# -*- coding: utf-8 -*-
"""IT-GEO 2026년 11월 독립 시뮬레이션 : 공통 도구.

- 표준 라이브러리만 사용 (추가 패키지 설치 없음).
- 모든 쓰기는 safe_path() 를 거쳐 이 폴더(ITGEO_SIM_202611) 안에서만 일어난다.
- 무작위는 Rng (random.random() 한 가지 호출만 사용) 로만 뽑는다 → 파이썬 버전이 달라도 같은 시드면 같은 결과.
"""
import csv
import datetime as dt
import hashlib
import io
import json
import math
import os
import random
import sys

sys.dont_write_bytecode = True

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
FOLDER_NAME = 'ITGEO_SIM_202611_SKLEARN'     # scikit-learn 실험 폴더 (원래 시뮬레이션 폴더와 구분)
DATA = os.path.join(ROOT, 'data')
RESULTS = os.path.join(ROOT, 'results')
REPORTS = os.path.join(ROOT, 'reports')
LOGS = os.path.join(ROOT, 'logs')
CONFIG_PATH = os.path.join(ROOT, 'config', 'simulation_config.json')

GU_NAME = {'11530': '구로구', '11470': '양천구', '11560': '영등포구'}
GU_ORDER = ['11530', '11470', '11560']
# 출발점 = 구청 (서비스 FieldService.guOffice 와 같은 좌표)
GU_OFFICE = {'11530': ('구로구청', 37.4954, 126.8874), '11470': ('양천구청', 37.5170, 126.8664), '11560': ('영등포구청', 37.5264, 126.8962)}
# 시뮬레이션 계정 (실제 사람 아님. 서비스의 구청 계정 구조만 흉내)
USERS = [
    {'user_id': 1, 'login_id': 'SIM_GURO', 'sgg_cd': '11530', 'user_nm': '가상 담당자 A', 'dept_nm': '구로구청 (가상)'},
    {'user_id': 2, 'login_id': 'SIM_YANG', 'sgg_cd': '11470', 'user_nm': '가상 담당자 B', 'dept_nm': '양천구청 (가상)'},
    {'user_id': 3, 'login_id': 'SIM_YDP', 'sgg_cd': '11560', 'user_nm': '가상 담당자 C', 'dept_nm': '영등포구청 (가상)'},
]
USER_BY_GU = {u['sgg_cd']: u for u in USERS}
USER_BY_ID = {u['user_id']: u for u in USERS}

# 상태 (내부 키 → 화면에 쓰는 말)
ST_LABEL = {
    'ARCHIVED': '보관함 저장(미배정)',
    'PLANNED': '예정',
    'UNREACHED': '예정(미방문)',
    'DONE': '방문 완료',
    'ABSENT': '부재',
    'REVISIT_NEEDED': '재방문 필요',
    'REVISIT_DONE': '재방문 완료',
    'REFUSED': '방문 거부',
    'HOLD': '조사 보류',
}
RESULT_ENUM = {'DONE': 'MET', 'REVISIT_DONE': 'MET', 'ABSENT': 'ABSENT', 'REFUSED': 'REFUSED', 'HOLD': 'OTHER'}
# 새 방문 추천에 쓸 수 있는 상태 (완료·거부·보류·이미 열린 리스트에 담긴 건물은 제외)
ELIGIBLE_ST = ('ARCHIVED', 'UNREACHED', 'ABSENT', 'REVISIT_NEEDED')

FMT = '%Y-%m-%d %H:%M:%S'


def load_config():
    with io.open(CONFIG_PATH, encoding='utf-8') as f:
        return json.load(f)


# ---------------------------------------------------------------- 경로 안전
def _norm(p):
    return os.path.normcase(os.path.abspath(os.path.expanduser(p))).replace('\\', '/').rstrip('/')


def safe_path(*parts):
    """ROOT 안의 경로만 돌려준다. 밖이면 예외 (원본 프로젝트에 쓰는 일을 막는다)."""
    p = os.path.abspath(os.path.join(ROOT, *parts))
    if not (_norm(p) + '/').startswith(_norm(ROOT) + '/'):
        raise RuntimeError('작업 폴더 밖에는 쓰지 않습니다: ' + p)
    os.makedirs(os.path.dirname(p), exist_ok=True)
    return p


def check_environment(cfg):
    """실행 환경과 작업 경로 확인. 문제가 있으면 예외. 확인 내용을 dict 로 돌려준다."""
    info = {'root': ROOT, 'python': sys.version.split()[0], 'platform': sys.platform, 'checks': []}

    def add(name, ok, detail=''):
        info['checks'].append({'name': name, 'ok': bool(ok), 'detail': detail})
        if not ok:
            raise RuntimeError('작업 경로 확인 실패: ' + name + ' ' + detail)

    add('폴더 이름이 ' + FOLDER_NAME, os.path.basename(ROOT) == FOLDER_NAME, ROOT)
    r = _norm(ROOT) + '/'
    win = sys.platform.startswith('win')
    for fr in cfg['forbidden_roots']:
        if not win and len(fr) > 1 and fr[1] == ':':
            info.setdefault('not_applicable', []).append(fr)      # 윈도우 드라이브 경로는 이 환경에 없는 경로
            continue
        f = _norm(fr) + '/'
        add('원본 폴더 밖 (' + fr + ')', not r.startswith(f) and not f.startswith(r))
    add('.git 폴더 없음 (소스 저장소 안이 아님)', not any(os.path.isdir(os.path.join(d, '.git')) for d in _parents(ROOT)))
    if sys.platform.startswith('win'):
        la = os.environ.get('LOCALAPPDATA', '')
        info['localappdata'] = la
        add('C 드라이브', os.path.splitdrive(ROOT)[0].upper() == 'C:', ROOT)
        add('%LOCALAPPDATA% 아래', bool(la) and r.startswith(_norm(la) + '/'), la)
    else:
        info['note'] = '윈도우가 아닌 환경(연결된 폴더를 리눅스 경로로 본 경우)입니다. 드라이브 확인은 건너뛰고 원본 폴더 밖인지만 확인했습니다.'
    return info


def _parents(p):
    p = os.path.abspath(p)
    out = [p]
    while True:
        q = os.path.dirname(p)
        if q == p:
            return out
        out.append(q)
        p = q


# ---------------------------------------------------------------- 무작위
class Rng(object):
    """random.random() 만 쓰는 난수. 단계 이름마다 따로 만들어 서로 영향을 주지 않게 한다."""

    def __init__(self, seed, name):
        h = hashlib.sha256((str(seed) + '|' + name).encode('utf-8')).hexdigest()
        self._r = random.Random(int(h[:16], 16))

    def u(self):
        return self._r.random()

    def randint(self, lo, hi):
        return lo + int(self.u() * (hi - lo + 1))

    def uniform(self, lo, hi):
        return lo + (hi - lo) * self.u()

    def chance(self, p):
        return self.u() < p

    def pick(self, items, weights=None):
        """가중치로 하나 고른다. items 순서가 같으면 결과도 같다."""
        if not items:
            raise ValueError('빈 목록')
        if weights is None:
            return items[min(len(items) - 1, int(self.u() * len(items)))]
        tot = float(math.fsum(weights))
        x = self.u() * tot
        acc = 0.0
        for it, w in zip(items, weights):
            acc += w
            if x < acc:
                return it
        return items[-1]

    def shuffled(self, items):
        keyed = [(self.u(), i, it) for i, it in enumerate(items)]
        keyed.sort(key=lambda t: (t[0], t[1]))
        return [t[2] for t in keyed]


class StratU(object):
    """층화 추출한 0~1 난수. 구간을 n 등분해 칸마다 하나씩 뽑고 순서를 섞어 차례로 내준다.
    표본이 수십 건뿐이라 운에 따라 비율이 크게 흔들리는 것을 줄이려고 방문 결과 추첨에만 쓴다 (확률 자체는 바꾸지 않는다)."""

    def __init__(self, seed, name, n=20):
        self._rng = Rng(seed, 'strat|' + name)
        self._n = n
        self._buf = []

    def u(self):
        if not self._buf:
            self._buf = self._rng.shuffled([(k + self._rng.u()) / self._n for k in range(self._n)])
        return self._buf.pop()


# ---------------------------------------------------------------- 거리
def haversine_km(lat1, lng1, lat2, lng2):
    """위경도 직선거리(km). 도로 거리가 아니다."""
    r = 6371.0088
    p1, p2 = math.radians(lat1), math.radians(lat2)
    a = math.sin((p2 - p1) / 2) ** 2 + math.cos(p1) * math.cos(p2) * math.sin(math.radians(lng2 - lng1) / 2) ** 2
    return 2 * r * math.asin(min(1.0, math.sqrt(a)))


def dist_km(a, b):
    return haversine_km(a['lat'], a['lng'], b['lat'], b['lng'])


def route_order(start, pts):
    """출발점에서 가까운 곳부터(최근접) 잇고 2-opt 로 교차를 푼다. pts 순서를 바꾼 새 목록."""
    rest = list(pts)
    out = []
    cur = start
    while rest:
        j = min(range(len(rest)), key=lambda i: (dist_km(cur, rest[i]), rest[i]['bld_id']))
        cur = rest.pop(j)
        out.append(cur)
    improved = True
    while improved and len(out) >= 3:
        improved = False
        for i in range(0, len(out) - 1):
            for k in range(i + 1, len(out)):
                a = start if i == 0 else out[i - 1]
                b, c = out[i], out[k]
                d = out[k + 1] if k + 1 < len(out) else None
                before = dist_km(a, b) + (dist_km(c, d) if d else 0.0)
                after = dist_km(a, c) + (dist_km(b, d) if d else 0.0)
                if after + 1e-12 < before:
                    out[i:k + 1] = reversed(out[i:k + 1])
                    improved = True
    return out


def path_km(start, pts):
    """출발점 → 순서대로 방문 (돌아오지 않음) 직선거리 합."""
    tot, cur = 0.0, start
    for p in pts:
        tot += dist_km(cur, p)
        cur = p
    return tot


def office(sgg):
    n, la, ln = GU_OFFICE[sgg]
    return {'bld_id': 'OFFICE_' + sgg, 'name': n, 'lat': la, 'lng': ln}


# ---------------------------------------------------------------- 시간
def parse_t(s):
    return dt.datetime.strptime(s, FMT)


def fmt_t(t):
    return t.strftime(FMT)


def d2s(d):
    return d.strftime('%Y-%m-%d')


def month_days(cfg):
    a = dt.datetime.strptime(cfg['period_start'], '%Y-%m-%d').date()
    b = dt.datetime.strptime(cfg['period_end'], '%Y-%m-%d').date()
    out = []
    while a <= b:
        out.append(a)
        a += dt.timedelta(days=1)
    return out


def prev_business_day(d):
    d -= dt.timedelta(days=1)
    while d.weekday() >= 5:
        d -= dt.timedelta(days=1)
    return d


# ---------------------------------------------------------------- 파일
def csv_text(rows, cols):
    buf = io.StringIO()
    w = csv.writer(buf, lineterminator='\n')
    w.writerow(cols)
    for r in rows:
        w.writerow(['' if r.get(c) is None else r.get(c) for c in cols])
    return buf.getvalue()


def write_csv(rel, rows, cols):
    """utf-8 (BOM) 로 쓴다. 엑셀에서 바로 열린다."""
    p = safe_path(rel)
    with io.open(p, 'w', encoding='utf-8-sig', newline='') as f:
        f.write(csv_text(rows, cols))
    return p


def read_csv(rel):
    p = os.path.join(ROOT, rel)
    with io.open(p, encoding='utf-8-sig', newline='') as f:
        return list(csv.DictReader(f))


def read_text(rel):
    with io.open(os.path.join(ROOT, rel), encoding='utf-8-sig', newline='') as f:
        return f.read()


def write_text(rel, text):
    p = safe_path(rel)
    with io.open(p, 'w', encoding='utf-8', newline='\n') as f:
        f.write(text)
    return p


def write_json(rel, obj):
    return write_text(rel, json.dumps(obj, ensure_ascii=False, indent=2, sort_keys=False) + '\n')


def read_json(rel):
    with io.open(os.path.join(ROOT, rel), encoding='utf-8') as f:
        return json.load(f)


def sha(text):
    return hashlib.sha256(text.encode('utf-8')).hexdigest()


def file_md5(path):
    h = hashlib.md5()
    with open(path, 'rb') as f:
        for b in iter(lambda: f.read(1 << 20), b''):
            h.update(b)
    return h.hexdigest()


def jdump(o):
    return json.dumps(o, ensure_ascii=False, separators=(',', ':'))


def log(msg):
    print(msg)
    sys.stdout.flush()
