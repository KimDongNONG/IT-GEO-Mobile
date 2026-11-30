// 인터넷이 끊겼을 때 쓰는 임시 기록 : 폰(localStorage)에만 보관한다. 서버 · DB 에는 따로 저장하지 않는다
//   현장 기록 화면(Record)을 열면 그 건물의 임시 기록이 메모칸에 "[임시] (11.29 14:05) 내용" 줄로 들어가고,
//   그 기록을 저장(제출)하면 메모와 함께 서버로 가고 폰에서는 지운다
import { useEffect, useState } from 'react';

export interface TempNote {
  id: string;
  buildingId: string | null;   // null = 건물을 정하지 않음 (현장 기록 화면에서 직접 붙인다)
  text: string;
  createdAt: string;           // ISO
}

const KEY = 'itgeo.mobile.tempNotes';
const EVENT = 'itgeo:tempnotes';

export function loadTempNotes(): TempNote[] {
  try {
    const v = JSON.parse(localStorage.getItem(KEY) ?? '[]');
    return Array.isArray(v) ? v.filter((n) => n && typeof n.text === 'string') : [];
  } catch {
    return [];
  }
}

function saveAll(list: TempNote[]): boolean {
  try {
    localStorage.setItem(KEY, JSON.stringify(list));
  } catch {
    return false;
  }
  window.dispatchEvent(new Event(EVENT));
  return true;
}

/** 새 임시 기록. 폰 저장 공간이 없으면 false */
export function addTempNote(buildingId: string | null, text: string): boolean {
  const t = text.trim();
  if (!t) return false;
  const id = `${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 7)}`;
  return saveAll([...loadTempNotes(), { id, buildingId, text: t, createdAt: new Date().toISOString() }]);
}

export function removeTempNotes(ids: string[]) {
  if (!ids.length) return;
  saveAll(loadTempNotes().filter((n) => !ids.includes(n.id)));
}

export function tempNotesFor(buildingId: string | null): TempNote[] {
  return loadTempNotes().filter((n) => n.buildingId === buildingId);
}

/** 메모칸에 넣을 한 줄 : [임시] (11.29 14:05) 내용 */
export function tempLine(n: TempNote): string {
  const d = new Date(n.createdAt);
  const p = (x: number) => String(x).padStart(2, '0');
  const when = Number.isNaN(d.getTime()) ? '' : `(${p(d.getMonth() + 1)}.${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}) `;
  return `[임시] ${when}${n.text.replace(/\s*\n\s*/g, ' ')}`;
}

/** 메모 끝에 임시 기록 줄을 붙인다 (이미 들어 있는 줄은 다시 넣지 않음) */
export function mergeIntoMemo(memo: string, notes: TempNote[]): string {
  const lines = notes.map(tempLine).filter((l) => !memo.includes(l));
  if (!lines.length) return memo;
  return [memo.trimEnd(), ...lines].filter(Boolean).join('\n');
}

/** 임시 기록 목록 (다른 화면에서 고쳐도 바로 반영) */
export function useTempNotes(): TempNote[] {
  const [list, setList] = useState<TempNote[]>(loadTempNotes);
  useEffect(() => {
    const on = () => setList(loadTempNotes());
    window.addEventListener(EVENT, on);
    window.addEventListener('storage', on);
    return () => { window.removeEventListener(EVENT, on); window.removeEventListener('storage', on); };
  }, []);
  return list;
}

/** 인터넷 연결 여부 (WebView 의 online / offline 이벤트) */
export function useOnline(): boolean {
  const [online, setOnline] = useState(() => (typeof navigator === 'undefined' ? true : navigator.onLine));
  useEffect(() => {
    const up = () => setOnline(true);
    const down = () => setOnline(false);
    window.addEventListener('online', up);
    window.addEventListener('offline', down);
    return () => { window.removeEventListener('online', up); window.removeEventListener('offline', down); };
  }, []);
  return online;
}
