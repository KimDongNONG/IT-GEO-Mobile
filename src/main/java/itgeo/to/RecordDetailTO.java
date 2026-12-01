package itgeo.to;

import lombok.Data;

/** 앱 현장 기록 상세 1줄 (survey_record_detail) */
@Data
public class RecordDetailTO {
	private long recordId;
	private String residentStatus;   // 양호 / 주의 / 긴급 / 부재
	private String scores;           // JSON {"around":3,"flood":4,…}
	private String supports;         // 쉼표 구분
	private String source = "APP";
	private String transcript;       // 녹취록 (Whisper 변환 결과, 없으면 null)
	// [녹음 STT] 상태 (db 01_voice_columns.sql)
	private String transcriptStatus;    // null 녹음 없음 / QUEUED / PROCESSING / DONE / FAILED
	private String transcriptUploadId;  // 녹음 1개 id
	private String transcriptAttemptId; // 서버 시도 id
	private String transcriptQueuedAt;  // 받은 시각 yyyy-MM-dd HH:mm:ss
	private String transcriptError;     // FAILED 이유 코드
	private String transcriptLang;      // Whisper 판정 언어
	private String transcriptModel;     // 실제로 쓴 변환 모델
	private Boolean transcriptTruncated;// 최대 글자 수를 넘어 앞부분만 저장
	private String transcriptStartedAt; // yyyy-MM-dd HH:mm:ss
	private String transcribedAt;       // yyyy-MM-dd HH:mm
}
