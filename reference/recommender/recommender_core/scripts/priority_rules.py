# -*- coding: utf-8 -*-
"""업무 규칙 : 누구부터 방문할지 정하는 순서.

여기에는 머신러닝이 없다. 사람이 정한 규칙을 "정렬 기준"으로 적어 둔 것이다.
좌표는 보지 않는다. (어느 건물들이 서로 가까운지는 spatial_clustering.py 가 따로 본다)

건물 한 줄(dict)에서 읽는 칸
  revisit_due    재방문할 때가 됐으면 1, 아니면 0
  n_absent       지금까지 부재였던 횟수
  saved_display  보관함에 저장할 때의 환산 점수 (화면에 보이는 점수)
  saved_raw      보관함에 저장할 때의 계산 점수 (환산 전, 동점을 가를 때 쓴다)
  bld_id         건물 ID (모든 값이 같을 때도 순서가 늘 같게 하려고 마지막에 본다)
"""


def priority_key(row):
    """우선순위 : 재방문할 때가 된 건물 → 부재 이력 → 저장 당시 점수 → 계산 점수 → bld_id.
    (서비스의 동점 기준인 취약 가구 수는 개인정보 성격의 더미라 이번 시뮬레이션에 넣지 않았다)

    정렬 키는 "작을수록 먼저"다. 그래서 해당하면 0, 아니면 1 을 주고, 점수는 음수로 바꿔 높은 점수가 앞에 오게 한다."""
    revisit_first = 0 if row['revisit_due'] else 1
    absent_first = 0 if row['n_absent'] > 0 else 1
    return (revisit_first, absent_first, -row['saved_display'], -row['saved_raw'], row['bld_id'])


def score_key(row):
    """점수순 : 저장 당시 환산 점수 → 계산 점수 → bld_id."""
    return (-row['saved_display'], -row['saved_raw'], row['bld_id'])


def sort_by_priority(rows):
    """우선순위순으로 놓은 새 목록."""
    return sorted(rows, key=priority_key)


def assign_priority_rank(rows):
    """rows 를 우선순위순으로 정렬하고 각 줄에 priority_rank (1부터) 를 적는다. rows 자체를 바꾼다."""
    rows.sort(key=priority_key)
    for position, row in enumerate(rows):
        row['priority_rank'] = position + 1
    return rows


def is_urgent(row, high_score):
    """급한 건물인가 : 재방문할 때가 됐거나, 부재 이력이 있거나, 저장 점수가 high_score 이상."""
    return bool(row['revisit_due'] or row['n_absent'] > 0 or row['saved_display'] >= high_score)


def describe_priority(row):
    """우선순위가 높은 이유를 글로."""
    parts = []
    if row['revisit_due']:
        parts.append('재방문할 때가 됨')
    if row['n_absent'] > 0:
        parts.append('부재 %d회' % row['n_absent'])
    parts.append('저장 점수 %d점' % row['saved_display'])
    return ', '.join(parts)
