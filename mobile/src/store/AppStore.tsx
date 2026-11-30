// 앱 상태. 두 가지 모드
//   - server : 웹과 같은 계정으로 로그인. 리스트 · 보관함 · 기록을 스프링 서버(웹과 같은 DB)에서 읽고 저장
//   - demo   : 로그인 화면의 '시연 모드'. Figma 값(data/mock.ts)으로 동작하고 폰 안에만 저장
import { createContext, useCallback, useContext, useEffect, useMemo, useReducer, useRef, type ReactNode } from 'react';
import { ARCHIVE, ARCHIVE_COUNTS, BUILDINGS, DEMO_HH, GROUPS, RECORDS, demoSchedule } from '../data/mock';
import type { ArchiveItem, Building, FieldRecord, Group, HistoryRow, ScheduleItem } from '../data/types';
import { AuthError, setAuthLostHandler } from '../api/client';
import { startVoiceSync, stopVoiceSync } from '../lib/voice';
import * as W from '../api/itgeo';
import { fmtAt } from '../lib/fieldcheck';

export type Mode = 'none' | 'demo' | 'server';
export interface Member { name: string; gu: string; dept: string; rank: string }
type Counts = { all: number; new: number; doing: number; done: number };

interface State {
  mode: Mode;
  ready: boolean;                 // 시작 시 로그인 확인 끝
  member: Member | null;
  buildings: Record<string, Building>;
  groups: Group[];
  archive: ArchiveItem[];
  archiveCounts: Counts;
  records: Record<string, FieldRecord>;
  lastResultId: string | null;    // 마지막으로 저장한 기록의 건물 (저장 완료 화면 · 결과 보기)
  naverClientId: string;
  /** 확인 탭 달력 : 달(yyyy-MM) → 그 달 6주 칸에 들어간 일정 */
  schedule: Record<string, ScheduleItem[]>;
  days: Record<string, ScheduleItem[]>;
  toast: string | null;
}

type Action =
  | { type: 'ready'; mode: Mode }
  | { type: 'demo' }
  | { type: 'loaded'; member?: Member; groups: Group[]; buildings: Record<string, Building>; archive: ArchiveItem[]; naverClientId?: string }
  | { type: 'logout' }
  | { type: 'reorder'; groupId: string; from: number; to: number }
  | { type: 'removeFromGroup'; groupId: string; buildingId: string }
  | { type: 'replaceInGroup'; groupId: string; oldId: string; archiveId: string }
  | { type: 'addToGroup'; groupId: string; archiveIds: string[] }
  | { type: 'saveRecord'; record: FieldRecord }
  | { type: 'patchBuilding'; building: Building }
  | { type: 'setRecord'; record: FieldRecord }
  | { type: 'schedule'; month: string; items: ScheduleItem[] }
  | { type: 'day'; date: string; items: ScheduleItem[] }
  | { type: 'toast'; msg: string | null };

const STORAGE_KEY = 'itgeo.mobile.v1';
const MODE_KEY = 'itgeo.mobile.mode';

const EMPTY: State = {
  mode: 'none', ready: false, member: null, buildings: {}, groups: [], archive: [], archiveCounts: { all: 0, new: 0, doing: 0, done: 0 },
  records: {}, lastResultId: null, naverClientId: '', schedule: {},  days: {}, toast: null,
};

function demoState(): State {
  const base: State = {
    ...EMPTY,
    mode: 'demo',
    ready: true,
    member: { name: '김구로', gu: '구로구', dept: '구로구청 복지정책과', rank: '주무관' },
    buildings: Object.fromEntries(BUILDINGS.map((b) => [b.id, b])),
    groups: GROUPS,
    archive: ARCHIVE,
    archiveCounts: ARCHIVE_COUNTS,
    records: Object.fromEntries(RECORDS.map((r) => [r.buildingId, r])),
    lastResultId: RECORDS[0]?.buildingId ?? null,
  };
  try {
    const saved = localStorage.getItem(STORAGE_KEY);
    if (saved) {
      const s = JSON.parse(saved);
      // 건물 · 기록은 기본값 위에 덮어씀 (새 버전에서 시연 데이터가 늘어도 보이게)
      return { ...base, buildings: { ...base.buildings, ...s.buildings }, groups: s.groups ?? base.groups, archive: s.archive ?? base.archive, records: { ...base.records, ...s.records }, lastResultId: s.lastResultId ?? base.lastResultId };
    }
  } catch {
    /* 저장소를 못 쓰는 환경이면 기본값으로 */
  }
  return base;
}

function countsOf(archive: ArchiveItem[]): Counts {
  return {
    all: archive.length,
    new: archive.filter((a) => a.state === 'new').length,
    doing: archive.filter((a) => a.state === 'doing' || a.state === 'inGroup').length,
    done: archive.filter((a) => a.state === 'done').length,
  };
}

/** 시연 모드: 보관함 항목으로 그룹에 넣을 건물 정보를 만든다 */
function buildingFromArchive(a: ArchiveItem, pos: Building['pos']): Building {
  const [dong1, dong2, ...rest] = a.name.split(' ');
  return {
    id: a.id, gu: '구로구', dong: `${dong1} ${dong2}`, type: rest.join(' '), floors: '-',
    factors: a.factors.slice(0, 3), status: 'before', score: a.score, households: '-',
    ledger: { use: rest.join(' '), floors: '-', approval: '-', violation: '-', units: '-' },
    factorEvidence: a.factors.slice(0, 2).map((f) => ({ name: f, evidence: '분석 근거: 보관함 분석 결과' })),
    pos,
  };
}

function reducer(state: State, action: Action): State {
  switch (action.type) {
    case 'ready':
      return { ...state, ready: true, mode: action.mode };
    case 'demo':
      return demoState();
    case 'loaded': {
      const lastResultId = state.lastResultId && action.buildings[state.lastResultId] ? state.lastResultId : null;
      return {
        ...state, mode: 'server', ready: true,
        member: action.member ?? state.member,
        groups: action.groups, buildings: action.buildings, archive: action.archive, archiveCounts: countsOf(action.archive),
        naverClientId: action.naverClientId ?? state.naverClientId,
        lastResultId,
      };
    }
    case 'logout':
      return { ...EMPTY, ready: true };
    case 'reorder': {
      const groups = state.groups.map((g) => {
        if (g.id !== action.groupId) return g;
        const ids = [...g.buildingIds];
        const [moved] = ids.splice(action.from, 1);
        ids.splice(action.to, 0, moved);
        return { ...g, buildingIds: ids };
      });
      return { ...state, groups };
    }
    case 'removeFromGroup': {
      const groups = state.groups.map((g) =>
        g.id === action.groupId ? { ...g, buildingIds: g.buildingIds.filter((id) => id !== action.buildingId) } : g,
      );
      const archive = state.archive.map((a) => (a.id === action.buildingId ? { ...a, state: 'new' as const } : a));
      return { ...state, groups, archive };
    }
    case 'replaceInGroup': {
      const a = state.archive.find((x) => x.id === action.archiveId);
      const old = state.buildings[action.oldId];
      if (!a || !old) return state;
      const building = state.buildings[a.id] ?? buildingFromArchive(a, old.pos);
      const groups = state.groups.map((g) =>
        g.id === action.groupId ? { ...g, buildingIds: g.buildingIds.map((id) => (id === action.oldId ? a.id : id)) } : g,
      );
      const archive = state.archive.map((x) =>
        x.id === a.id ? { ...x, state: 'inGroup' as const } : x.id === action.oldId ? { ...x, state: 'new' as const } : x,
      );
      return { ...state, groups, archive, buildings: { ...state.buildings, [a.id]: building } };
    }
    case 'addToGroup': {
      const g = state.groups.find((x) => x.id === action.groupId);
      if (!g) return state;
      const buildings = { ...state.buildings };
      const ids = [...g.buildingIds];
      for (const aid of action.archiveIds) {
        const a = state.archive.find((x) => x.id === aid);
        if (!a || ids.includes(a.id)) continue;
        const last = buildings[ids[ids.length - 1]]?.pos ?? { x: 50, y: 50 };   // 시연 지도 : 마지막 건물 옆에 놓는다
        buildings[a.id] = buildings[a.id] ?? buildingFromArchive(a, { x: Math.min(90, last.x + 6), y: Math.min(90, last.y + 4) });
        ids.push(a.id);
      }
      const groups = state.groups.map((x) => (x.id === g.id ? { ...x, buildingIds: ids } : x));
      const archive = state.archive.map((x) => (action.archiveIds.includes(x.id) ? { ...x, state: 'inGroup' as const } : x));
      return { ...state, groups, archive, buildings };
    }
    case 'saveRecord': {
      const b = state.buildings[action.record.buildingId];
      return {
        ...state,
        records: { ...state.records, [action.record.buildingId]: action.record },
        buildings: b ? { ...state.buildings, [b.id]: { ...b, status: 'done', checkedAt: fmtAt(new Date()) } } : state.buildings,
        lastResultId: action.record.buildingId,
      };
    }
    case 'patchBuilding':
      return { ...state, buildings: { ...state.buildings, [action.building.id]: action.building } };
    case 'setRecord':
      return { ...state, records: { ...state.records, [action.record.buildingId]: action.record } };
    case 'schedule':
      return { ...state, schedule: { ...state.schedule, [action.month]: action.items } };
	 case 'day':
	 return { ...state, days: { ...state.days, [action.date]: action.items } };
    case 'toast':
      return { ...state, toast: action.msg };
  }
}

function memberOf(m: W.MemberTO): Member {
  return { name: m.userNm ?? m.loginId, gu: m.guName || '서울시청', dept: m.deptNm ?? '', rank: m.rankNm ?? '' };
}

export interface Actions {
  login: (loginId: string, pw: string) => Promise<void>;
  startDemo: () => void;
  logout: () => Promise<void>;
  refresh: () => Promise<void>;
  reorder: (groupId: string, from: number, to: number) => void;
  remove: (groupId: string, buildingId: string) => Promise<void>;
  replace: (groupId: string, oldId: string, archiveId: string) => Promise<void>;
  add: (groupId: string, archiveIds: string[]) => Promise<void>;
  saveRecord: (rec: FieldRecord, onPhoto?: (done: number, total: number) => void) => Promise<{ failedPhotos: number; recordId?: number }>;
  loadBuilding: (buildingId: string) => Promise<void>;
  loadSchedule: (month: string, start: string, end: string) => Promise<void>;
  loadDay: (date: string) => Promise<void>;
  dayReorder: (date: string, groupId: string, from: number, to: number) => void;
  dayRemove: (date: string, groupId: string, key: string) => Promise<void>;
  dayAdd: (date: string, groupId: string, archiveId: string) => Promise<void>;
  fetchHistory: (bldId: string) => Promise<HistoryRow[]>;
  toast: (msg: string | null) => void;
}

const Ctx = createContext<{ state: State; dispatch: (a: Action) => void; act: Actions } | null>(null);

export function AppStoreProvider({ children }: { children: ReactNode }) {
  const [state, dispatch] = useReducer(reducer, EMPTY);
  const ref = useRef(state);
  ref.current = state;

  // 시연 모드만 폰 안에 저장
  useEffect(() => {
    if (state.mode !== 'demo') return;
    try {
      const { buildings, groups, archive, records, lastResultId } = state;
      localStorage.setItem(STORAGE_KEY, JSON.stringify({ buildings, groups, archive, records, lastResultId }));
    } catch {
      /* 무시 */
    }
  }, [state]);

  const fail = useCallback((e: unknown) => {
    if (e instanceof AuthError) return; // 로그인 화면으로 (setAuthLostHandler)
    dispatch({ type: 'toast', msg: e instanceof Error ? e.message : '처리하지 못했어요.' });
  }, []);

  /** 리스트 + 보관함을 다시 읽어서 웹에서 바꾼 내용까지 반영 */
  const load = useCallback(async (member?: Member) => {
    const [lists, picks, cfg] = await Promise.all([W.fetchGroups(), W.fetchArchive(), ref.current.naverClientId ? null : W.config().catch(() => null)]);
    const prev = ref.current.buildings;
    const buildings: Record<string, Building> = {};
    const groups = lists.map(W.groupFromServer);
    for (const f of lists) {
      const bs = f.items.map((it) => W.buildingFromItem(it, prev[it.bldId]));
      const pos = W.layoutPos(bs);
      for (const b of bs) buildings[b.id] = { ...b, pos: pos[b.id] ?? b.pos };
    }
    dispatch({ type: 'loaded', member, groups, buildings, archive: picks.map(W.archiveFromServer), naverClientId: cfg?.naverClientId });
  }, []);

  // 시작: 지난번 모드가 server 면 세션이 살아 있는지 확인
  useEffect(() => {
    let mode: string | null = null;
    try { mode = localStorage.getItem(MODE_KEY); } catch { /* 무시 */ }
    if (mode === 'demo') { dispatch({ type: 'demo' }); return; }
    if (mode !== 'server') { dispatch({ type: 'ready', mode: 'none' }); return; }
    W.me()
      .then((m) => load(memberOf(m)))
      .catch(() => dispatch({ type: 'ready', mode: 'none' }));
  }, [load]);

  // 앱으로 돌아오면 다시 읽기 (그 사이 웹에서 바꾼 내용 반영)
  useEffect(() => {
    const on = () => { if (document.visibilityState === 'visible' && ref.current.mode === 'server') load().catch(() => undefined); };
    document.addEventListener('visibilitychange', on);
    return () => document.removeEventListener('visibilitychange', on);
  }, [load]);

  useEffect(() => {
    setAuthLostHandler(() => {
      dispatch({ type: 'logout' });
      dispatch({ type: 'toast', msg: '로그인이 풀렸어요. 다시 로그인해 주세요.' });
    });
    return () => setAuthLostHandler(null);
  }, []);

  // 현장 녹음 업로드 · 변환 상태 확인 : 서버 로그인 중에만 (앱을 다시 켜면 보관 중인 녹음부터 이어서)
  useEffect(() => {
    if (state.mode !== 'server') return;
    startVoiceSync((msg) => dispatch({ type: 'toast', msg }));
    return () => stopVoiceSync();
  }, [state.mode]);

  const act = useMemo<Actions>(() => {
    const isServer = () => ref.current.mode === 'server';
    const groupOf = (id: string) => ref.current.groups.find((g) => g.id === id);
    const a: Actions = {
      async login(loginId, pw) {
        const res = await W.login(loginId, pw);
        try { localStorage.setItem(MODE_KEY, 'server'); } catch { /* 무시 */ }
        await load(memberOf(res.member));
      },
      startDemo() {
        try { localStorage.setItem(MODE_KEY, 'demo'); } catch { /* 무시 */ }
        dispatch({ type: 'demo' });
      },
      async logout() {
        if (isServer()) await W.logout().catch(() => undefined);
        try { localStorage.removeItem(MODE_KEY); } catch { /* 무시 */ }
        dispatch({ type: 'logout' });
      },
      async refresh() {
        if (isServer()) await load().catch(fail);
      },
      reorder(groupId, from, to) {
        dispatch({ type: 'reorder', groupId, from, to });
        if (!isServer()) return;
        const g = groupOf(groupId);
        if (!g?.surveyId) return;
        const ids = [...g.buildingIds];
        const [moved] = ids.splice(from, 1);
        ids.splice(to, 0, moved);
        const factorIds = ids.map((id) => ref.current.buildings[id]?.factorId).filter((x): x is number => x != null);
        W.saveOrder(g.surveyId, factorIds).catch((e) => { fail(e); load().catch(() => undefined); });
      },
      async remove(groupId, buildingId) {
        if (!isServer()) { dispatch({ type: 'removeFromGroup', groupId, buildingId }); return; }
        const g = groupOf(groupId), b = ref.current.buildings[buildingId];
        if (!g?.surveyId || b?.factorId == null) return;
        try {
          await W.removeItem(g.surveyId, b.factorId);
          await load();
        } catch (e) { fail(e); }
      },
      async replace(groupId, oldId, archiveId) {
        if (!isServer()) { dispatch({ type: 'replaceInGroup', groupId, oldId, archiveId }); return; }
        const g = groupOf(groupId), b = ref.current.buildings[oldId], a = ref.current.archive.find((x) => x.id === archiveId);
        if (!g?.surveyId || b?.factorId == null || a?.factorId == null) return;
        await W.replaceItem(g.surveyId, b.factorId, a.factorId);
        await load();
      },
      // 보관함 건물을 리스트 끝에 추가 (M1 + 버튼). 서버는 한 건씩 넣는다
      async add(groupId, archiveIds) {
        if (!isServer()) { dispatch({ type: 'addToGroup', groupId, archiveIds }); return; }
        const g = groupOf(groupId);
        if (!g?.surveyId) return;
        try {
          for (const id of archiveIds) {
            const a = ref.current.archive.find((x) => x.id === id);
            if (a?.factorId != null) await W.addItem(g.surveyId, a.factorId);
          }
        } finally {
          await load();
        }
      },
      async saveRecord(rec, onPhoto) {
        const now = new Date();
        const savedAt = `${now.getMonth() + 1}월 ${now.getDate()}일 ${now.getHours()}:${String(now.getMinutes()).padStart(2, '0')}`;
        const author = ref.current.member?.name ?? '';
        if (!isServer()) {
          dispatch({ type: 'saveRecord', record: { ...rec, savedAt, author } });
          return { failedPhotos: 0 };
        }
        const b = ref.current.buildings[rec.buildingId];
        const { recordId, failedPhotos } = await W.saveRecord(b, rec, onPhoto);
        dispatch({ type: 'saveRecord', record: { ...rec, recordId, savedAt, author, fromWeb: false } });
        await load().catch(() => undefined);
        // 서버에 저장된 사진 번호까지 다시 읽기
        await a.loadBuilding(rec.buildingId).catch(() => undefined);
        return { failedPhotos, recordId };
      },
      async loadBuilding(buildingId) {
        if (!isServer()) return;
        const d = await W.fetchBuilding(buildingId);
        const cur = ref.current.buildings[buildingId];
        const b = W.applyDetail(cur ?? W.buildingFromItem({
          planId: d.planId, surveyId: 0, factorId: 0, bldId: buildingId, visitOrder: null, addr: d.building.addr, bldNm: d.building.bldNm,
          useNm: d.building.useNm, emdNm: '', sggCd: d.building.sggCd, useaprDay: d.building.useaprDay, grndFlr: d.building.grndFlr,
          ugrndFlr: d.building.ugrndFlr, lat: 0, lng: 0, score: d.building.score, factorText: null, checkedAt: null, checkResult: null, checked: d.records.length > 0,
        }), d);
        dispatch({ type: 'patchBuilding', building: b });
        if (d.records.length) dispatch({ type: 'setRecord', record: W.recordFromServer(buildingId, d.records[0], b) });
      },
      async loadSchedule(month, start, end) {
        // 시연 모드 : 오늘 기준으로 만든 일정 중 이 칸 범위에 드는 것만
        if (!isServer()) {
          const items = demoSchedule().filter((it) => it.date >= start && it.date < end);
          dispatch({ type: 'schedule', month, items });
          return;
        }
        try {
          const rows = await W.fetchSchedule(start, end);
          dispatch({ type: 'schedule', month, items: rows.map(W.scheduleFromServer) });
        } catch (e) { fail(e); }
      },
	  async loadDay(date) {
	    if (!isServer()) {
	      if (ref.current.days[date]) return;           // 시연 모드에서 고친 내용은 그대로 둔다
	      const factorsOf = (bldId: string) =>
	        ref.current.buildings[bldId]?.factors ?? ref.current.archive.find((x) => x.id === bldId)?.factors ?? [];
	      const items = demoSchedule()
	        .filter((it) => it.date === date)
	        .map((it) => ({ ...it, bldFactors: factorsOf(it.bldId), hhVulns: DEMO_HH[it.bldId] ?? [] }));
	      dispatch({ type: 'day', date, items });
	      return;
	    }
	    try {
	      const rows = await W.fetchScheduleDay(date);
	      dispatch({ type: 'day', date, items: rows.map(W.scheduleFromServer) });
	    } catch (e) { fail(e); }
	  },
	  dayReorder(date, groupId, from, to) {
	    const all = ref.current.days[date] ?? [];
	    const mine = all.filter((it) => it.groupId === groupId).sort((x, y) => (x.order ?? 9999) - (y.order ?? 9999));
	    const [moved] = mine.splice(from, 1);
	    mine.splice(to, 0, moved);
	    const order = new Map(mine.map((it, i) => [it.key, i + 1]));
	    dispatch({ type: 'day', date, items: all.map((it) => (order.has(it.key) ? { ...it, order: order.get(it.key)! } : it)) });
	    if (!isServer()) return;
	    const factorIds = mine.map((it) => it.factorId).filter((x): x is number => x != null);
	    W.saveOrder(Number(groupId), factorIds)
	      .then(() => load())
	      .catch((e) => { fail(e); a.loadDay(date); });
	  },
	  async dayRemove(date, groupId, key) {
	    const all = ref.current.days[date] ?? [];
	    const it = all.find((x) => x.key === key);
	    if (!it) return;
	    if (!isServer()) { dispatch({ type: 'day', date, items: all.filter((x) => x.key !== key) }); return; }
	    if (it.factorId == null) return;
	    try {
	      await W.removeItem(Number(groupId), it.factorId);
	      await Promise.all([a.loadDay(date), load()]);
	    } catch (e) { fail(e); }
	  },
	  async dayAdd(date, groupId, archiveId) {
	    const all = ref.current.days[date] ?? [];
	    const ar = ref.current.archive.find((x) => x.id === archiveId);
	    const first = all.find((x) => x.groupId === groupId);
	    if (!ar || !first) return;
	    if (!isServer()) {
	      const last = Math.max(0, ...all.filter((x) => x.groupId === groupId).map((x) => x.order ?? 0));
	      const bldId = ar.bldId ?? ar.id;
	      const item: ScheduleItem = {
	        ...first, key: `demo-add-${ar.id}-${Date.now()}`, bldId, factorId: ar.factorId, order: last + 1, place: ar.name, score: ar.score,
	        recordId: undefined, time: undefined, result: undefined, supports: [], prevResult: undefined,
	        bldFactors: ar.factors, hhVulns: DEMO_HH[bldId] ?? [],
	      };
	      dispatch({ type: 'day', date, items: [...all, item] });
	      return;
	    }
	    if (ar.factorId == null) return;
	    try {
	      await W.addItem(Number(groupId), ar.factorId);
	      await Promise.all([a.loadDay(date), load()]);
	    } catch (e) { fail(e); }
	  },
	  async fetchHistory(bldId) {
	    if (!isServer()) {
	      const r = ref.current.records[bldId];
	      return r ? [{
	        id: String(r.recordId ?? bldId), at: r.savedAt ?? '', result: r.resident === '부재' ? '부재' : '만남',
	        author: r.author ?? '', resident: r.resident, supports: r.supports, memo: r.memo, fromWeb: !!r.fromWeb,
	      }] : [];
	    }
	    const d = await W.fetchBuilding(bldId);
	    return W.historyFromServer(d.records);
	  },
      toast(msg) {
        dispatch({ type: 'toast', msg });
      },
    };
    return a;
  }, [load, fail]);

  const value = useMemo(() => ({ state, dispatch, act }), [state, act]);
  return <Ctx.Provider value={value}>{children}</Ctx.Provider>;
}

export function useStore() {
  const v = useContext(Ctx);
  if (!v) throw new Error('AppStoreProvider 밖에서 useStore를 썼어요');
  return v;
}

export function useGroup(groupId: string | undefined) {
  const { state } = useStore();
  const group: Group | undefined = state.groups.find((g) => g.id === groupId) ?? state.groups[0];
  const buildings = (group?.buildingIds ?? []).map((id) => state.buildings[id]).filter(Boolean);
  return { group, buildings };
}
