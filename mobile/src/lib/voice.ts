// 현장 녹음 (API_녹음업로드_앱담당용.md)
//   녹음 → 폰(IndexedDB)에 녹음 파일 + uploadId 보관 → 기록 저장(record.do)으로 recordId 를 받으면
//   voice/upload.do 로 보내고 voice/status.do 로 변환 상태를 확인 → DONE 이면 폰 사본을 지운다
//   - 다시 보낼 수 있는 실패(retryable)는 같은 uploadId 로 나중에 다시 보낸다 (간격을 점점 늘림)
//   - 다시 보낼 수 없는 실패는 한 번 알리고 멈춘다
//   - 폰 사본은 최대 7일 보관. 앱을 다시 켜면 보관 중인 녹음마다 status.do 부터 확인하고 필요할 때만 다시 보낸다
//   - 기록 1건에 녹음 1개. 기록을 저장하기 전 녹음(draft)은 건물별로 하나만 둔다
import { useEffect, useState } from 'react';
import { AuthError, requestRaw } from '../api/client';

export type ClipState =
  | 'draft'     // 기록 저장 전
  | 'sending'   // 업로드할 차례 · 업로드 중
  | 'waiting'   // 서버가 받음, 변환 대기 · 변환 중
  | 'retry'     // 나중에 다시 보냄
  | 'failed';   // 다시 보낼 수 없음 (7일 뒤 삭제)

export interface Clip {
  uploadId: string;
  bldId: string;
  recordId?: number;
  blob: Blob;
  mime: string;
  seconds: number;
  createdAt: number;
  state: ClipState;
  code?: string;
  msg?: string;
  tries?: number;
  nextTry?: number;
  notified?: boolean;
}

export const MAX_BYTES = 25 * 1024 * 1024;
export const MAX_SECONDS = 60 * 60;          // 48kbps 로 약 21MB : 25MB 제한 전에 멈춘다
const KEEP_MS = 7 * 24 * 60 * 60 * 1000;
const POLL_MS = 4000;

// ---------- 폰 보관 (IndexedDB) ----------
const DB_NAME = 'itgeo-voice';
const STORE = 'clips';
let dbp: Promise<IDBDatabase> | null = null;
function db() {
  if (!dbp) {
    dbp = new Promise((resolve, reject) => {
      const r = indexedDB.open(DB_NAME, 1);
      r.onupgradeneeded = () => r.result.createObjectStore(STORE, { keyPath: 'uploadId' });
      r.onsuccess = () => resolve(r.result);
      r.onerror = () => { dbp = null; reject(r.error); };
    });
  }
  return dbp;
}
async function run<T>(mode: IDBTransactionMode, fn: (s: IDBObjectStore) => IDBRequest<T>): Promise<T> {
  const d = await db();
  return new Promise((resolve, reject) => {
    const t = d.transaction(STORE, mode);
    const rq = fn(t.objectStore(STORE));
    t.oncomplete = () => resolve(rq.result);
    t.onerror = () => reject(t.error);
    t.onabort = () => reject(t.error);
  });
}

const subs = new Set<() => void>();
const emit = () => subs.forEach((f) => f());

export const allClips = () => run<Clip[]>('readonly', (s) => s.getAll());
async function putClip(c: Clip) { await run('readwrite', (s) => s.put(c)); emit(); }
async function update(c: Clip, patch: Partial<Clip>) { Object.assign(c, patch); await putClip(c); }

const urls = new Map<string, string>();
async function delClip(uploadId: string) {
  await run('readwrite', (s) => s.delete(uploadId));
  const u = urls.get(uploadId);
  if (u) { URL.revokeObjectURL(u); urls.delete(uploadId); }
  emit();
}

/** 다시 듣기용 주소 */
export function clipUrl(c: Clip) {
  let u = urls.get(c.uploadId);
  if (!u) { u = URL.createObjectURL(c.blob); urls.set(c.uploadId, u); }
  return u;
}

function newUploadId() {
  if (typeof crypto !== 'undefined' && 'randomUUID' in crypto) return crypto.randomUUID();
  return `${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 12)}`;
}

/** 녹음을 마치면 : 그 건물의 이전 draft 는 지우고 새로 보관 */
export async function saveDraftClip(bldId: string, blob: Blob, mime: string, seconds: number) {
  for (const c of await allClips()) if (c.bldId === bldId && c.state === 'draft') await delClip(c.uploadId);
  await putClip({ uploadId: newUploadId(), bldId, blob, mime, seconds, createdAt: Date.now(), state: 'draft' });
}

export const discardClip = (uploadId: string) => delClip(uploadId);

/** 기록을 저장해 recordId 를 받으면 : 업로드 차례로 */
export async function attachClip(uploadId: string, recordId: number) {
  const c = (await allClips()).find((x) => x.uploadId === uploadId);
  if (!c) return;
  await update(c, { recordId, state: 'sending', tries: 0 });
  kick();
}

/** 보관 중인 녹음 목록 (바뀌면 다시 읽음) */
export function useClips(): Clip[] | null {
  const [v, setV] = useState<Clip[] | null>(null);
  useEffect(() => {
    let alive = true;
    const load = () => { allClips().then((x) => alive && setV(x), () => alive && setV([])); };
    load();
    subs.add(load);
    return () => { alive = false; subs.delete(load); };
  }, []);
  return v;
}

// 변환이 끝나 사본을 지운 기록 (저장 완료 화면에 '완료'로 보여 주기)
const doneRecords = new Set<number>();
export const isVoiceDone = (recordId?: number) => recordId != null && doneRecords.has(recordId);

export function clipLabel(c: Clip | undefined, done: boolean) {
  if (done) return '녹취록 변환 완료';
  if (!c) return '';
  switch (c.state) {
    case 'draft': return '저장 전';
    case 'sending': return '보내는 중…';
    case 'waiting': return '녹취록으로 변환 중…';
    case 'retry': return '연결이 되면 다시 보낼게요';
    case 'failed': return c.msg ?? '보내지 못했어요';
  }
}

export const fmtSec = (s: number) => `${Math.floor(s / 60)}:${String(Math.floor(s % 60)).padStart(2, '0')}`;

// ---------- 녹음 (MediaRecorder) ----------
export interface Recording {
  startedAt: number;
  stop: () => Promise<{ blob: Blob; mime: string; seconds: number }>;
  cancel: () => void;
}

function pickMime() {
  const c = ['audio/webm;codecs=opus', 'audio/webm', 'audio/ogg;codecs=opus', 'audio/mp4'];
  return c.find((m) => MediaRecorder.isTypeSupported(m)) ?? '';
}

type WakeLock = { release: () => Promise<void> };
async function keepScreenOn(): Promise<WakeLock | null> {
  try {
    const wl = (navigator as unknown as { wakeLock?: { request: (t: 'screen') => Promise<WakeLock> } }).wakeLock;
    return wl ? await wl.request('screen') : null;
  } catch { return null; }
}

export async function startRecording(): Promise<Recording> {
  if (!navigator.mediaDevices?.getUserMedia || typeof MediaRecorder === 'undefined') throw new Error('이 기기에서는 녹음할 수 없어요.');
  let stream: MediaStream;
  try {
    stream = await navigator.mediaDevices.getUserMedia({ audio: { echoCancellation: true, noiseSuppression: true } });
  } catch {
    throw new Error('마이크를 쓸 수 없어요. 휴대폰 설정에서 ItGEO 의 마이크 권한을 허용해 주세요.');
  }
  const mime = pickMime();
  const mr = new MediaRecorder(stream, { ...(mime ? { mimeType: mime } : {}), audioBitsPerSecond: 48_000 });
  const chunks: Blob[] = [];
  mr.ondataavailable = (e) => { if (e.data.size) chunks.push(e.data); };
  const lock = await keepScreenOn();
  const end = () => { stream.getTracks().forEach((t) => t.stop()); lock?.release().catch(() => undefined); };
  const startedAt = Date.now();
  mr.start(1000);
  return {
    startedAt,
    stop: () => new Promise((resolve, reject) => {
      const done = () => {
        end();
        const type = (mr.mimeType || mime || 'audio/webm').split(';')[0];
        resolve({ blob: new Blob(chunks, { type }), mime: type, seconds: Math.round((Date.now() - startedAt) / 1000) });
      };
      mr.onerror = () => { end(); reject(new Error('녹음하지 못했어요.')); };
      if (mr.state === 'inactive') done();
      else { mr.onstop = done; mr.stop(); }
    }),
    cancel: () => { mr.onstop = null; if (mr.state !== 'inactive') mr.stop(); end(); },
  };
}

// ---------- 서버로 보내기 · 상태 확인 ----------
interface StatusTO { ok: boolean; status: 'NONE' | 'QUEUED' | 'PROCESSING' | 'DONE' | 'FAILED'; uploadId?: string | null; error?: string | null; retryable?: boolean }
interface UploadTO { ok?: boolean; code?: string; msg?: string; retryable?: boolean }

const ERR_TEXT: Record<string, string> = {
  STT_EMPTY: '녹음에 말소리가 없어 녹취록을 만들지 못했어요.',
  STT_REJECTED: '녹음 파일이 손상됐거나 너무 짧거나 길어서 변환하지 못했어요.',
  VOICE_EXISTS: '이 기록에는 이미 다른 녹취록이 있어요.',
  UPLOAD_ID_USED: '녹음 번호가 겹쳐 보내지 못했어요.',
  NOT_APP_RECORD: '앱에서 저장한 기록이 아니라 녹음을 붙일 수 없어요.',
  BAD_REQUEST: '녹음을 보내지 못했어요. (요청 형식 오류)',
  FORBIDDEN: '내 기록이 아니라 녹음을 붙일 수 없어요.',
  TOO_LARGE: '녹음 파일이 25MB 를 넘어 보낼 수 없어요.',
  BAD_FORMAT: '지원하지 않는 녹음 형식이에요.',
};

function fileName(mime: string) {
  if (mime.includes('mp4') || mime.includes('m4a')) return 'rec.m4a';
  if (mime.includes('ogg')) return 'rec.ogg';
  return 'rec.webm';
}

let running = false;
let busy = false;
let again = false;
let timer: ReturnType<typeof setTimeout> | undefined;
let notify: ((msg: string) => void) | null = null;
const onVisible = () => { if (document.visibilityState === 'visible') kick(); };

/** 서버 로그인 중에만 돌린다 (AppStore) */
export function startVoiceSync(onNotice: (msg: string) => void) {
  notify = onNotice;
  if (running) return;
  running = true;
  document.addEventListener('visibilitychange', onVisible);
  kick();
}
export function stopVoiceSync() {
  running = false;
  clearTimeout(timer);
  document.removeEventListener('visibilitychange', onVisible);
}
export function kick() {
  if (!running) return;
  clearTimeout(timer);
  timer = setTimeout(tick, 0);
}

async function tick() {
  if (!running) return;
  if (busy) { again = true; return; }
  if (document.visibilityState === 'hidden') return;   // 앱으로 돌아오면 onVisible 이 다시 시작
  busy = true;
  let next = Infinity;
  try {
    const now = Date.now();
    for (const c of await allClips()) {
      if (now - c.createdAt > KEEP_MS) { await delClip(c.uploadId); continue; }
      if (c.recordId == null || c.state === 'draft' || c.state === 'failed') continue;
      if (c.state === 'retry' && (c.nextTry ?? 0) > now) { next = Math.min(next, c.nextTry! - now); continue; }
      next = Math.min(next, await step(c));
    }
  } catch (e) {
    if (e instanceof AuthError) { busy = false; return; }   // 로그인 화면으로 (다시 로그인하면 startVoiceSync)
    next = 30_000;
  }
  busy = false;
  if (!running) return;
  if (again) { again = false; kick(); return; }
  if (next !== Infinity) timer = setTimeout(tick, Math.max(1000, next));
}

/** 한 녹음 처리 : 상태부터 확인하고 필요할 때만 보낸다. 다음 확인까지 기다릴 ms (Infinity = 할 일 없음) */
async function step(c: Clip): Promise<number> {
  let s: StatusTO;
  try {
    const res = await requestRaw(`api/mobile/voice/status.do?recordId=${c.recordId}`);
    if (!res.ok) {
      // 403 FORBIDDEN · 400 NOT_APP_RECORD 처럼 다시 해도 안 되는 거절은 멈추고, 그 밖(5xx 등)은 나중에 다시
      let body: UploadTO = {};
      try { body = await res.json(); } catch { /* JSON 아님 */ }
      if (res.status < 500 && body.code && body.retryable === false) return fail(c, body.code, body.msg);
      return later(c, body.code || `STATUS_${res.status}`);
    }
    s = await res.json();
  } catch (e) {
    if (e instanceof AuthError) throw e;
    return later(c, 'NETWORK');
  }
  const mine = s.uploadId === c.uploadId;
  switch (s.status) {
    case 'DONE':
      if (mine) return finish(c);
      return fail(c, 'VOICE_EXISTS');
    case 'QUEUED':
    case 'PROCESSING':
      if (c.state !== 'waiting' || c.code !== s.status) await update(c, { state: 'waiting', code: s.status, tries: 0 });
      return POLL_MS;
    case 'FAILED':
      if (mine && !s.retryable) return fail(c, s.error ?? 'FAILED');
      if (mine && c.state !== 'retry') return later(c, s.error ?? 'FAILED');   // 바로 말고 조금 뒤에 같은 uploadId 로
      return upload(c);
    default:   // NONE
      return upload(c);
  }
}

async function upload(c: Clip): Promise<number> {
  if (c.blob.size > MAX_BYTES) return fail(c, 'TOO_LARGE');
  await update(c, { state: 'sending' });
  const fd = new FormData();
  fd.append('recordId', String(c.recordId));
  fd.append('uploadId', c.uploadId);
  // CapacitorHttp 는 Blob 이 아니라 File 이어야 파일로 보낸다. Content-Type 은 직접 넣지 않음 (boundary 자동)
  fd.append('audio', new File([c.blob], fileName(c.mime), { type: c.mime }));
  let res: Response;
  try {
    res = await requestRaw('api/mobile/voice/upload.do', { method: 'POST', body: fd });
  } catch (e) {
    if (e instanceof AuthError) { await update(c, { state: 'retry', nextTry: 0 }); throw e; }
    return later(c, 'NETWORK');
  }
  let body: UploadTO = {};
  try { body = await res.json(); } catch { /* JSON 아님 */ }
  const code = body.code ?? '';
  if (res.status === 202 || code === 'QUEUED' || code === 'IN_PROGRESS' || code === 'IN_PROGRESS_OTHER') {
    await update(c, { state: 'waiting', code: code || 'QUEUED', tries: 0 });
    return POLL_MS;
  }
  if (code === 'ALREADY_SAVED' || code === 'SAVED') return finish(c);   // SAVED = 서버 동기 설정(app.stt.async=false)에서 바로 변환 완료
  if (body.retryable || res.status >= 500) return later(c, code || `HTTP_${res.status}`);
  return fail(c, code || `HTTP_${res.status}`, body.msg);
}

/** 다시 보낼 수 있는 실패 : 30초 → 1분 → 2분 … 최대 10분 뒤 */
async function later(c: Clip, code: string): Promise<number> {
  const tries = (c.tries ?? 0) + 1;
  const wait = Math.min(10 * 60_000, 30_000 * 2 ** (tries - 1));
  await update(c, { state: 'retry', code, tries, nextTry: Date.now() + wait });
  return wait;
}

async function fail(c: Clip, code: string, serverMsg?: string): Promise<number> {
  const msg = ERR_TEXT[code] ?? serverMsg ?? '녹음을 보내지 못했어요.';
  const first = !c.notified;
  await update(c, { state: 'failed', code, msg, notified: true });
  if (first) notify?.(msg);
  return Infinity;
}

async function finish(c: Clip): Promise<number> {
  if (c.recordId != null) doneRecords.add(c.recordId);
  await delClip(c.uploadId);
  notify?.('녹음을 녹취록으로 변환했어요.');
  return Infinity;
}
