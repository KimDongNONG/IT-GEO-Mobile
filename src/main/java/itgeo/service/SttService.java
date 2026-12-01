package itgeo.service;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import itgeo.common.AudioFormat;
import itgeo.common.VoiceException;

/**
 * [녹음 STT] 음성 파일 → 글자 (OpenAI Whisper /audio/transcriptions). DB 는 모른다 (MobileService 가 저장).
 *   app.stt.base-url · app.stt.api-key  비면 app.llm.base-url · app.llm.api-key
 *   app.stt.model                       기본 gpt-4o-mini-transcribe (길이 한도 초과 시 app.stt.fallback-model = whisper-1)
 *   app.stt.timeout-sec                 기본 300
 * Java HttpClient 에는 multipart 가 없어서 본문을 직접 만든다 (라이브러리 추가 없음).
 * 무음 · 잡음 구간에서 Whisper 가 지어내는 문장은 verbose_json 의 no_speech_prob · compression_ratio 로 걸러 낸다 (완전하지 않음, docs 참고).
 * 로그에는 녹취 내용을 남기지 않는다.
 */
@Service
public class SttService {

	private static final Logger log = LoggerFactory.getLogger(SttService.class);
	private static final ObjectMapper JSON = new ObjectMapper();

	/** 받는 언어 : auto(기본, 자동 판정) · ko · 소통지원 화면의 6개 언어 */
	public static final java.util.List<String> LANGS = java.util.List.of("ko", "auto", "en", "zh", "vi", "ja", "ru", "th");

	@Value("${app.stt.base-url:}") String sttBase;
	@Value("${app.llm.base-url:https://api.openai.com/v1}") String llmBase;
	@Value("${app.stt.api-key:}") String sttKey;
	@Value("${app.llm.api-key:}") String llmKey;
	@Value("${app.stt.model:gpt-4o-mini-transcribe}") String model;
	/** model 이 길이 한도(input_too_large)로 거절할 때 쓸 모델. 비면 대체 없음 */
	@Value("${app.stt.fallback-model:whisper-1}") String fallbackModel;
	@Value("${app.stt.timeout-sec:300}") int timeoutSec;

	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();

	/** 변환 결과 */
	public static class Result {
		public final String text;        // 걸러 낸 뒤 글자 (빈 문자열 가능)
		public final String language;    // Whisper 판정 언어 (korean, english …)
		public final double durationSec; // Whisper 가 읽은 음성 길이
		public final long elapsedMs;     // Whisper 응답까지 걸린 시간
		public final int droppedSegments;// 무음 · 반복 판정으로 뺀 구간 수
		public final String model;       // 실제로 쓴 모델
		Result(String text, String language, double durationSec, long elapsedMs, int dropped, String model) {
			this.text = text; this.language = language; this.durationSec = durationSec; this.elapsedMs = elapsedMs; this.droppedSegments = dropped; this.model = model;
		}
	}

	/**
	 * file 을 변환. ext = AudioFormat.sniff 결과, lang = LANGS 중 하나 ("auto" 면 language 를 보내지 않음).
	 * app.stt.model 이 길이 한도를 넘는다고 거절하면(input_too_large) app.stt.fallback-model 로 한 번 더.
	 * 실패 → VoiceException (STT_FAILED 503 재전송 / STT_REJECTED 422 재전송해도 같음)
	 */
	public Result transcribe(Path file, String ext, String lang) {
		try {
			return call(model, file, ext, lang);
		} catch (TooLong e) {
			if (blank(fallbackModel) || fallbackModel.equals(model)) throw new VoiceException(422, "STT_REJECTED", false, "음성이 너무 길어 변환할 수 없습니다.");
			log.info("[STT] {} 길이 한도 초과 → {} 로 변환", model, fallbackModel);
			try {
				return call(fallbackModel, file, ext, lang);
			} catch (TooLong e2) {
				throw new VoiceException(422, "STT_REJECTED", false, "음성이 너무 길어 변환할 수 없습니다.");
			}
		}
	}

	/** 모델이 길이 한도로 거절 */
	private static class TooLong extends Exception {
		private static final long serialVersionUID = 1L;
	}

	private Result call(String mdl, Path file, String ext, String lang) throws TooLong {
		String base = blank(sttBase) ? llmBase : sttBase;
		String key = blank(sttKey) ? llmKey : sttKey;
		if (blank(base) || blank(key)) throw new VoiceException(503, "STT_FAILED", true, "음성 변환 설정(app.stt / app.llm)이 없습니다.");
		String url = base.replaceAll("/+$", "") + "/audio/transcriptions";
		boolean whisper = mdl.startsWith("whisper");

		String boundary = "----itgeo" + UUID.randomUUID().toString().replace("-", "");
		StringBuilder head = new StringBuilder();
		field(head, boundary, "model", mdl);
		field(head, boundary, "response_format", whisper ? "verbose_json" : "json");   // gpt-4o 계열은 구간 정보 없음
		field(head, boundary, "temperature", "0");
		if (!"auto".equals(lang)) field(head, boundary, "language", lang);
		head.append("--").append(boundary).append("\r\n")
				.append("Content-Disposition: form-data; name=\"file\"; filename=\"audio.").append(ext).append("\"\r\n")
				.append("Content-Type: ").append(AudioFormat.contentType(ext)).append("\r\n\r\n");
		String tail = "\r\n--" + boundary + "--\r\n";

		HttpRequest req;
		try {
			req = HttpRequest.newBuilder(URI.create(url))
					.timeout(Duration.ofSeconds(timeoutSec))
					.header("Authorization", "Bearer " + key)
					.header("Content-Type", "multipart/form-data; boundary=" + boundary)
					.POST(HttpRequest.BodyPublishers.concat(
							HttpRequest.BodyPublishers.ofString(head.toString(), StandardCharsets.UTF_8),
							HttpRequest.BodyPublishers.ofFile(file),
							HttpRequest.BodyPublishers.ofString(tail, StandardCharsets.UTF_8)))
					.build();
		} catch (IOException e) {
			throw new VoiceException(500, "SAVE_FAILED", true, "임시 음성 파일을 읽지 못했습니다.");
		}

		long t0 = System.currentTimeMillis();
		HttpResponse<String> res;
		try {
			res = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		} catch (HttpTimeoutException e) {
			throw new VoiceException(503, "STT_FAILED", true, "음성 변환 시간이 초과되었습니다. 잠시 후 다시 보내 주세요.");
		} catch (IOException e) {
			log.warn("[STT] {} 연결 실패 : {}", mdl, e.getClass().getSimpleName());
			throw new VoiceException(503, "STT_FAILED", true, "음성 변환 서버에 연결하지 못했습니다. 잠시 후 다시 보내 주세요.");
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new VoiceException(503, "STT_FAILED", true, "음성 변환이 중단되었습니다.");
		}
		long ms = System.currentTimeMillis() - t0;

		if (res.statusCode() != 200) {
			String code = null, type = null;
			try {
				JsonNode err = JSON.readTree(res.body()).path("error");
				code = err.path("code").asText(null);
				type = err.path("type").asText(null);
			} catch (IOException | RuntimeException ignore) { /* 본문이 JSON 아님 */ }
			log.warn("[STT] {} 응답 {} ({}ms) code={} type={}", mdl, res.statusCode(), ms, code, type);   // 오류 코드만 (본문 전체는 남기지 않음)
			if ("input_too_large".equals(code)) throw new TooLong();
			// 400 = 파일 자체를 못 읽음(손상 · 너무 짧음) → 다시 보내도 같다. 401 · 429 · 5xx = 키 · 한도 · 서버 문제 → 나중에 재전송
			if (res.statusCode() == 400) throw new VoiceException(422, "STT_REJECTED", false, "음성 파일을 변환할 수 없습니다. (손상되었거나 너무 짧은 파일)");
			throw new VoiceException(503, "STT_FAILED", true, "음성 변환에 실패했습니다. 잠시 후 다시 보내 주세요.");
		}

		try {
			JsonNode n = JSON.readTree(res.body());
			String language = n.path("language").asText(null);   // gpt-4o 계열은 없음 (null)
			double dur = n.path("duration").asDouble(0);
			StringBuilder sb = new StringBuilder();
			int dropped = 0, droppedSilence = 0, droppedRepeat = 0;
			JsonNode segs = n.get("segments");
			if (whisper && segs != null && segs.isArray() && segs.size() > 0) {
				for (JsonNode s : segs) {
					double noSpeech = s.path("no_speech_prob").asDouble(0);
					double logprob = s.path("avg_logprob").asDouble(0);
					double ratio = s.path("compression_ratio").asDouble(0);
					// 무음 · 잡음에서 지어낸 구간 (2026-11-27 실측으로 정함, docs 참고)
					//  - no_speech > 0.9 : 실제 발화 구간은 최대 0.89 였음
					//  - no_speech > 0.6 && avg_logprob < -1.0 : Whisper 자체 기준
					//  - compression_ratio > 2.4 && no_speech > 0.5 : 같은 말을 되풀이해 지어냄 (실제 반복 발화는 1.4~1.7, no_speech ≈ 0)
					// 같은 문장 연속 · 앞 문장과 같음은 기준으로 쓰지 않는다 → 실제 반복 발화("도와주세요" ×3)를 지움
					if (noSpeech > 0.9 || noSpeech > 0.6 && logprob < -1.0) { dropped++; droppedSilence++; continue; }
					if (ratio > 2.4 && noSpeech > 0.5) { dropped++; droppedRepeat++; continue; }
					String seg = s.path("text").asText("").trim();
					if (seg.isEmpty()) continue;
					if (sb.length() > 0) sb.append(' ');
					sb.append(seg);
				}
			} else {
				sb.append(n.path("text").asText("").trim());
			}
			// 로그에는 녹취 내용을 남기지 않는다 (글자 수 · 제외 구간 수만)
			log.info("[STT] {} ok {}ms, {}s audio, lang={}, {} chars, 제외 구간 {} (무음 {} · 반복 {})", mdl, ms, dur, language, sb.length(), dropped, droppedSilence, droppedRepeat);
			return new Result(sb.toString(), language, dur, ms, dropped, mdl);
		} catch (IOException e) {
			throw new VoiceException(503, "STT_FAILED", true, "음성 변환 결과를 읽지 못했습니다.");
		}
	}

	private static void field(StringBuilder sb, String boundary, String name, String value) {
		sb.append("--").append(boundary).append("\r\n")
				.append("Content-Disposition: form-data; name=\"").append(name).append("\"\r\n\r\n")
				.append(value).append("\r\n");
	}

	private static boolean blank(String s) {
		return s == null || s.isBlank();
	}
}
