package itgeo.to;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import lombok.Data;

/**
 * 05 건물 확인 이력 타임라인 한 칸 = survey_record 1건 (+ visit_history · 담당자 · 이 기록에서 넘긴 이관).
 * factor_check JSON({"ugrnd":"Y","flood":"?","added":["반지하 창문 2곳"]}) 은 ArchiveService 가 checks / added 로 풀어 준다.
 */
@Data
public class RecordTO {
	private long recordId;
	private long planId;
	private long visitId;
	private String visitedAt;        // yyyy-MM-dd HH:mm
	private String result;           // MET / ABSENT / REFUSED / OTHER
	private long userId;
	private String userNm;
	private String rankNm;
	private String content;          // 관찰 메모
	private String factorCheck;      // 원본 JSON
	private Integer scoreAdj;        // 점수 보정 (-10 ~ +10)
	private String createdAt;

	// 이 기록에서 넘긴 부서 이관 (최근 1건)
	private String transferDept;
	private String transferReq;
	private String transferStatus;   // SENT / REPLIED
	private String transferAt;       // MM-dd

	// 서비스가 채움
	private Map<String, String> checks = new LinkedHashMap<>();   // 요인 키 → Y / N / ?
	private List<String> added = new ArrayList<>();               // 새로 발견한 요인
	private String checkText;                                     // "지하층 맞음 · 옥탑 아님 · 침수 판단 어려움 · 새로 발견: …"
	private List<String> confirmed = new ArrayList<>();           // Y 로 확정된 요인 라벨 (분석 반영 칸)

	// 모바일 앱에서 저장한 기록만 (survey_record_detail · survey_photo, ArchiveService.fillAppDetail)
	private String source;                                        // APP (웹 기록은 null)
	private String residentStatus;                                // 양호 / 주의 / 긴급 / 부재
	private Map<String, Integer> scores = new LinkedHashMap<>();  // 항목 키 → 1~5 (MobileService.SCORE_LABELS)
	private List<String> supports = new ArrayList<>();            // 필요한 지원
	private List<PhotoTO> photos = new ArrayList<>();             // 현장 사진
	private String transcript;                                    // 녹취록 (survey_record_detail.transcript, 없으면 null)
	private String transcriptStatus;                              // [녹음 STT] null 녹음 없음 / QUEUED / PROCESSING / DONE / FAILED
	private String transcriptError;                               // FAILED 이유 코드
	private String transcriptLang;                                // Whisper 판정 언어 (korean …)
	private String transcriptModel;                               // 실제로 쓴 변환 모델
	private Boolean transcriptTruncated;                          // 앞부분만 저장됨
	private String transcribedAt;                                 // 변환 완료 yyyy-MM-dd HH:mm

	/** 05 화면 · 보고서용 녹음 상태 : NONE / QUEUED / PROCESSING / DONE / FAILED (예전 방식 녹취록만 있으면 DONE). DB 값 그대로 */
	public String getVoiceState() {
		if (transcriptStatus != null) return transcriptStatus;
		return transcript != null && !transcript.isBlank() ? "DONE" : "NONE";
	}
	/** FAILED 이유 → 화면 문구 */
	public String getVoiceErrorText() {
		if (transcriptError == null) return "변환 오류";
		switch (transcriptError) {
		case "STT_EMPTY": return "음성이 인식되지 않음";
		case "STT_REJECTED": return "파일을 변환할 수 없음";
		case "SERVER_RESTART": return "서버 재시작으로 중단";
		case "STALE": return "변환이 시간 안에 끝나지 않음";
		case "QUEUE_FULL": return "변환 대기열이 가득 참";
		case "SAVE_FAILED": return "서버 저장 오류";
		default: return "변환 오류";
		}
	}
	/** 최대 글자 수를 넘어 앞부분만 저장된 녹취록 */
	public boolean isVoiceTruncated() {
		return Boolean.TRUE.equals(transcriptTruncated);
	}

	/** 대기 · 변환 중 (보고서 생성을 막는 상태) */
	public boolean isVoiceBusy() {
		return "QUEUED".equals(transcriptStatus) || "PROCESSING".equals(transcriptStatus);
	}

	/** 한국어가 아니면 화면에 언어를 표시 */
	public String getVoiceLangText() {
		if (transcriptLang == null || "korean".equals(transcriptLang)) return null;
		switch (transcriptLang) {
		case "english": return "영어";
		case "chinese": return "중국어";
		case "vietnamese": return "베트남어";
		case "japanese": return "일본어";
		case "russian": return "러시아어";
		case "thai": return "태국어";
		default: return transcriptLang;
		}
	}

	/** 웹 타임라인용 "건물 주변 3 · 침수 흔적·배수 4 …" */
	public String getScoreText() {
		StringBuilder sb = new StringBuilder();
		for (Map.Entry<String, Integer> e : scores.entrySet()) {
			if (sb.length() > 0) sb.append(" · ");
			sb.append(itgeo.service.MobileService.SCORE_LABELS.getOrDefault(e.getKey(), e.getKey())).append(' ').append(e.getValue());
		}
		return sb.toString();
	}
	public boolean isFromApp() { return "APP".equals(source); }

	public String getResultLabel() {
		if ("MET".equals(result)) return "면담";
		if ("ABSENT".equals(result)) return "부재";
		if ("REFUSED".equals(result)) return "거부";
		if ("OTHER".equals(result)) return "기타";
		return "-";
	}
	public boolean isHasYes() { return checks.containsValue("Y"); }
	public boolean isHasNo() { return checks.containsValue("N"); }
}
