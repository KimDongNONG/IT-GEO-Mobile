package itgeo.common;

import java.nio.charset.StandardCharsets;

/**
 * [녹음 STT] 음성 파일의 실제 형식을 앞부분 바이트(시그니처)로 판정한다. 확장자 · 브라우저가 알려 준 type 은 믿지 않는다.
 * 받는 형식 = Whisper 가 받는 형식 중 휴대폰에서 나오는 것 : webm · m4a(mp4) · ogg · wav · flac · mp3.
 * AAC 원본(ADTS, .aac) 은 컨테이너가 아니라 Whisper 가 받지 않으므로 null (→ 415).
 */
public final class AudioFormat {

	private AudioFormat() {}

	/** 판정에 필요한 앞부분 바이트 수 */
	public static final int SNIFF_BYTES = 64;

	/** 실제 형식 → 확장자 (webm, m4a, ogg, wav, flac, mp3). 모르는 형식이면 null */
	public static String sniff(byte[] b) {
		if (b == null || b.length < 4) return null;
		int n = b.length;
		// WebM / Matroska : EBML 1A 45 DF A3 + DocType "webm" (Chrome MediaRecorder)
		if (u(b, 0) == 0x1A && u(b, 1) == 0x45 && u(b, 2) == 0xDF && u(b, 3) == 0xA3) {
			return ascii(b, 0, Math.min(n, SNIFF_BYTES)).contains("webm") ? "webm" : null;   // mkv 는 Whisper 가 받지 않음
		}
		// MP4 / M4A / 3GP : 4번째 바이트부터 "ftyp" (안드로이드 기본 녹음 앱 · 삼성 음성 녹음)
		if (n >= 12 && "ftyp".equals(ascii(b, 4, 8))) {
			String brand = ascii(b, 8, 12);
			if (brand.startsWith("3g")) return null;   // 3GP(AMR) 는 Whisper 비지원
			return "m4a";
		}
		if ("OggS".equals(ascii(b, 0, 4))) return "ogg";
		if (n >= 12 && "RIFF".equals(ascii(b, 0, 4)) && "WAVE".equals(ascii(b, 8, 12))) return "wav";
		if ("fLaC".equals(ascii(b, 0, 4))) return "flac";
		if ("ID3".equals(ascii(b, 0, 3))) return "mp3";
		// MPEG 오디오 프레임 : FF Ex/Fx 이고 layer 비트가 00 이 아님 (00 = AAC ADTS → 거절)
		if (u(b, 0) == 0xFF && (u(b, 1) & 0xE0) == 0xE0 && (u(b, 1) & 0x06) != 0) return "mp3";
		return null;
	}

	/** 확장자 → Whisper 에 보낼 Content-Type */
	public static String contentType(String ext) {
		switch (ext) {
		case "webm": return "audio/webm";
		case "m4a": return "audio/mp4";
		case "ogg": return "audio/ogg";
		case "wav": return "audio/wav";
		case "flac": return "audio/flac";
		case "mp3": return "audio/mpeg";
		default: return "application/octet-stream";
		}
	}

	private static int u(byte[] b, int i) {
		return b[i] & 0xFF;
	}

	private static String ascii(byte[] b, int from, int to) {
		return new String(b, from, Math.max(0, Math.min(to, b.length) - from), StandardCharsets.ISO_8859_1);
	}
}
