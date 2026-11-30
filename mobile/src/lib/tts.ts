// 읽어주기 (M7 소통지원) : 폰의 음성 엔진으로 문장을 소리 내어 읽는다
//   앱 = @capacitor-community/text-to-speech (안드로이드 TextToSpeech, 보통 Google 음성 엔진)
//        안드로이드 웹뷰에는 브라우저 음성 합성(speechSynthesis)이 없어서 플러그인을 쓴다
//   웹(npm run dev) = 같은 플러그인이 브라우저 음성 합성으로 읽는다
import { Capacitor } from '@capacitor/core';
import { TextToSpeech } from '@capacitor-community/text-to-speech';

/** 폰에 그 언어 음성이 없을 때 */
export class TtsLangMissing extends Error {}

const errText = (e: unknown) =>
  e instanceof Error ? e.message : typeof e === 'object' && e && 'error' in e ? String((e as { error: unknown }).error) : String(e ?? '');

/** 읽기 시작 (이전에 읽던 것은 멈춤). 다 읽을 때까지 기다리지 않는다 */
export async function speakText(text: string, lang: string, langName: string, onError?: (msg: string) => void): Promise<void> {
  const native = Capacitor.isNativePlatform();
  if (native) {
    const { supported } = await TextToSpeech.isLanguageSupported({ lang }).catch(() => ({ supported: true }));
    if (!supported) throw new TtsLangMissing(`이 폰에 ${langName} 읽기 음성이 없어요. 음성 데이터 설치 화면을 열게요.`);
  } else if (!('speechSynthesis' in window)) {
    throw new Error('이 기기에서는 읽어주기를 쓸 수 없어요.');
  }
  // 다 읽으면 끝나는 약속이라 기다리지 않고, 다음 읽기로 끊긴 경우(interrupted · canceled)는 오류로 보지 않는다
  TextToSpeech.speak({ text, lang, rate: 0.9, category: 'playback' }).catch((e) => {
    const m = errText(e);
    if (/interrupted|canceled|cancelled/i.test(m)) return;
    console.warn('[tts]', m);
    onError?.('읽어주지 못했어요.');
  });
}

export function stopSpeaking() {
  TextToSpeech.stop().catch(() => undefined);
}

/** 안드로이드 음성 데이터 설치 화면 */
export function openTtsInstall() {
  TextToSpeech.openInstall().catch(() => undefined);
}
