// 문장 번역 (M7 소통지원)
//   준비된 표현이면 바로 돌려주고, 그 밖의 문장은 폰 안의 ML Kit 번역기로 번역한다.
//   언어마다 번역 데이터(약 30MB)를 한 번 받아 두면 인터넷 없이도 번역된다. 문장은 폰 밖으로 나가지 않는다.
//   번역 데이터는 와이파이에서만 받아지므로(플러그인 고정) 번역 전에 받아 뒀는지 먼저 확인한다.
import { Capacitor } from '@capacitor/core';
import { Translation as MLKit, type Language } from '@capacitor-mlkit/translation';
import { findPhrase, langName, phraseIn, type AnyLang } from '../data/talk';

export interface Translation {
  text: string;
  pron?: string;   // 한글 발음 (없으면 결과 카드에서 빠짐)
}

/** 앱(안드로이드 · iOS)에서만 번역기를 쓸 수 있다 */
export const canTranslate = Capacitor.isNativePlatform();

/** 번역 데이터가 아직 없는 언어가 있을 때 */
export class ModelMissing extends Error {
  langs: AnyLang[];
  constructor(langs: AnyLang[]) {
    super(`${langs.map(langName).join('·')} 번역 데이터를 먼저 받아야 해요.`);
    this.langs = langs;
  }
}

const TRANSLATE_TIMEOUT = 20_000;
const DOWNLOAD_TIMEOUT = 5 * 60_000;

function withTimeout<T>(p: Promise<T>, ms: number, msg: string): Promise<T> {
  return new Promise((resolve, reject) => {
    const t = setTimeout(() => reject(new Error(msg)), ms);
    p.then((v) => { clearTimeout(t); resolve(v); }, (e) => { clearTimeout(t); reject(e); });
  });
}

/** 이 폰에 번역 데이터가 있는 언어 */
export async function downloadedLangs(): Promise<AnyLang[]> {
  if (!canTranslate) return [];
  const { languages } = await MLKit.getDownloadedModels();
  return languages as string[] as AnyLang[];
}

/** 모바일 데이터에 연결돼 있으면 받기 전에 막는다 (알 수 없으면 그냥 시도) */
function onCellular() {
  const c = (navigator as unknown as { connection?: { type?: string } }).connection;
  return c?.type === 'cellular';
}

/** 번역 데이터 받기 : 한 언어씩 차례로 */
export async function downloadLangs(langs: AnyLang[], onEach?: (l: AnyLang) => void): Promise<void> {
  if (!canTranslate) throw new Error('번역 데이터는 앱에서만 받을 수 있어요.');
  if (onCellular()) throw new Error('번역 데이터는 와이파이에서만 받아져요. 와이파이에 연결해 주세요.');
  for (const l of langs) {
    onEach?.(l);
    await withTimeout(
      MLKit.downloadModel({ language: l as Language }),
      DOWNLOAD_TIMEOUT,
      `${langName(l)} 번역 데이터를 받지 못했어요. 와이파이 연결을 확인해 주세요.`,
    );
  }
}

/** 번역 데이터 지우기 (영어는 기본 포함이라 지울 수 없음) */
export async function deleteLang(l: AnyLang): Promise<void> {
  await MLKit.deleteDownloadedModel({ language: l as Language });
}

async function translateApi(text: string, from: AnyLang, to: AnyLang): Promise<Translation> {
  if (!canTranslate) throw new Error('입력 번역은 앱에서만 쓸 수 있어요. 지금은 자주 쓰는 표현만 번역돼요.');
  const have = await downloadedLangs();
  const missing = [from, to].filter((l) => !have.includes(l));
  if (missing.length) throw new ModelMissing(missing);
  const r = await withTimeout(
    MLKit.translate({ text, sourceLanguage: from as Language, targetLanguage: to as Language }),
    TRANSLATE_TIMEOUT,
    '번역하지 못했어요. 다시 시도해 주세요.',
  );
  return { text: r.text };
}

export async function translate(text: string, from: AnyLang, to: AnyLang): Promise<Translation> {
  if (from === to) return { text: text.trim() };
  const preset = findPhrase(text, from);
  if (preset) return phraseIn(preset, to);
  return translateApi(text.trim(), from, to);
}
