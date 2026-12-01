"""새 3gu_bld_db.csv를 MySQL building 테이블에 반영한다.
household 테이블이 building.bld_id를 외래키로 물고 있어서 RENAME 교체를 쓰면 외래키가 옛 테이블로 따라간다.
그래서 building_stage에 먼저 다 넣고 → 더미(household)가 가리키는 건물이 다 있는지 확인 → 한 트랜잭션으로 교체.
접속 정보는 환경변수: DB_HOST, DB_PORT, DB_USER, DB_PASS, DB_NAME
"""
import os, sys, pandas as pd, pymysql

NEW_COLS = {'dong_nm': "VARCHAR(30) NULL COMMENT '동 이름'", 'rent_yn': "TINYINT NULL COMMENT '공공임대 1/0'",
            'narrow_rd': "TINYINT NULL COMMENT '도로폭 4m 미만 1/0'", 'strct_nm': "VARCHAR(30) NULL COMMENT '구조'",
            'ugrnd_units': "INT NULL COMMENT '지하 전유 호 수(공동주택)'"}

def connect():
    return pymysql.connect(host=os.getenv('DB_HOST', 'localhost'), port=int(os.getenv('DB_PORT', 3306)), user=os.getenv('DB_USER', 'root'),
                           password=os.getenv('DB_PASS', ''), database=os.getenv('DB_NAME', 'salpi'), charset='utf8mb4', autocommit=False)

def swap(db_csv, conn=None, batch=2000):
    conn = conn or connect(); cur = conn.cursor()
    df = pd.read_csv(db_csv, dtype=str, keep_default_na=False)
    cur.execute("SELECT COLUMN_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='building'")
    have = {r[0] for r in cur.fetchall()}
    for c, ddl in NEW_COLS.items():                       # 새 컬럼이 없으면 추가 (기존 화면은 영향 없음)
        if c not in have: cur.execute(f'ALTER TABLE building ADD COLUMN {c} {ddl}')
    cols = [c for c in df.columns]
    cur.execute('DROP TABLE IF EXISTS building_stage'); cur.execute('CREATE TABLE building_stage LIKE building')
    sql = f"INSERT INTO building_stage ({','.join(cols)}) VALUES ({','.join(['%s'] * len(cols))})"
    rows = [tuple(None if v == '' else v for v in r) for r in df[cols].itertuples(index=False)]
    for i in range(0, len(rows), batch):
        cur.executemany(sql, rows[i:i + batch])
    conn.commit()
    # 더미가 가리키는 건물이 새 데이터에 다 있는지
    # itgeo DB 는 household 가 아니라 residency(가구의 거주지) 등이 building.bld_id 를 외래키로 문다.
    # 그래서 테이블 이름을 고정하지 않고, building 을 참조하는 테이블을 전부 찾아서 검사한다.
    cur.execute("SELECT TABLE_NAME, COLUMN_NAME FROM information_schema.KEY_COLUMN_USAGE "
                "WHERE TABLE_SCHEMA=DATABASE() AND REFERENCED_TABLE_NAME='building'")
    refs = list(cur.fetchall())
    if not refs:                                          # 외래키가 없는 예전 구조 : household.bld_id 가 있으면 그것만
        cur.execute("SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='household' AND COLUMN_NAME='bld_id'")
        if cur.fetchone(): refs = [('household', 'bld_id')]
    orphans = {}
    for t, c in refs:
        cur.execute(f'SELECT COUNT(*) FROM `{t}` x LEFT JOIN building_stage s ON x.`{c}`=s.bld_id WHERE x.`{c}` IS NOT NULL AND s.bld_id IS NULL')
        n = cur.fetchone()[0]
        if n: orphans[t] = n
    if orphans:
        conn.rollback(); return {'swapped': False, 'reason': f'새 데이터에 없는 건물을 가리키는 행이 있음 {orphans} → 교체 안 함'}
    upd = ','.join(f'{c}=VALUES({c})' for c in cols if c != 'bld_id')
    try:
        cur.execute('DELETE b FROM building b LEFT JOIN building_stage s ON b.bld_id=s.bld_id WHERE s.bld_id IS NULL')
        deleted = cur.rowcount
        cur.execute(f"INSERT INTO building ({','.join(cols)}) SELECT {','.join(cols)} FROM building_stage ON DUPLICATE KEY UPDATE {upd}")
        conn.commit()
    except Exception:
        conn.rollback(); raise
    cur.execute('DROP TABLE building_stage'); conn.commit()
    cur.execute('SELECT COUNT(*) FROM building'); n = cur.fetchone()[0]
    return {'swapped': True, 'rows': n, 'deleted': deleted}

def update_cols(df, cols, apply=True, gain_col=None, conn=None, batch=5000):
    """일부 컬럼만 고친다 (예: 침수흔적도만 바뀌었을 때 flood_cnt · flood_depth).
    df : bld_id + cols (문자열, 빈칸 = NULL). 임시 테이블에 넣고 building 과 비교해서 값이 다른 건물만 UPDATE.
    apply=False 면 몇 동이 바뀔지만 세고 고치지 않는다. gain_col 은 0 → 1 이상으로 바뀐 건물 수를 따로 셀 컬럼.
    나머지 컬럼과 행은 건드리지 않으므로 손으로 고친 값(반지하 등)이 그대로 남는다."""
    conn = conn or connect(); cur = conn.cursor()
    sel = ','.join(cols)
    cur.execute('DROP TEMPORARY TABLE IF EXISTS building_part')
    cur.execute(f'CREATE TEMPORARY TABLE building_part AS SELECT bld_id,{sel} FROM building WHERE 1=0')   # 컬럼 형식을 building 과 같게
    cur.execute('ALTER TABLE building_part ADD PRIMARY KEY (bld_id)')
    sql = f"INSERT INTO building_part (bld_id,{sel}) VALUES ({','.join(['%s'] * (len(cols) + 1))})"
    rows = [tuple(None if v == '' else v for v in r) for r in df[['bld_id'] + cols].itertuples(index=False)]
    for i in range(0, len(rows), batch):
        cur.executemany(sql, rows[i:i + batch])
    diff = ' OR '.join(f'NOT (b.{c} <=> s.{c})' for c in cols)
    join = 'building b JOIN building_part s ON s.bld_id=b.bld_id'
    cur.execute(f'SELECT COUNT(*) FROM {join} WHERE {diff}'); changed = cur.fetchone()[0]
    gained = lost = None
    if gain_col:
        cur.execute(f'SELECT COALESCE(SUM(IFNULL(b.{gain_col},0)=0 AND s.{gain_col}>0),0), COALESCE(SUM(b.{gain_col}>0 AND IFNULL(s.{gain_col},0)=0),0) FROM {join}')
        gained, lost = (int(v) for v in cur.fetchone())
    cur.execute('SELECT COUNT(*) FROM building b LEFT JOIN building_part s ON s.bld_id=b.bld_id WHERE s.bld_id IS NULL'); missing = cur.fetchone()[0]
    res = {'updated': False, 'cols': cols, 'changed_rows': int(changed), 'gained': gained, 'lost': lost, 'not_in_new': int(missing)}
    if apply:
        try:
            cur.execute(f"UPDATE {join} SET {','.join(f'b.{c}=s.{c}' for c in cols)} WHERE {diff}")
            conn.commit(); res['updated'] = True
        except Exception:
            conn.rollback(); raise
    else:
        conn.rollback(); res['reason'] = 'load_db_partial: false (계산만 하고 DB는 그대로)'
    cur.execute('DROP TEMPORARY TABLE IF EXISTS building_part')
    return res

if __name__ == '__main__':
    print(swap(sys.argv[1]))
