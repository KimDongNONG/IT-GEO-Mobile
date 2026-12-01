package itgeo.to;

import lombok.Data;

// 보관함 한 행 = vulnerability_factor 1건 (+ 리스트 · 건물 · 상태)
@Data
public class ArchiveRowTO {
	private long factorId;
	private long vulnerabilityId;
	private String title;           // 분석 리스트 이름
	private String bldId;
	private String sggCd;
	private String emdNm;
	private String addr;
	private String bldNm;
	private String useNm;
	private double lat;
	private double lng;
	private int score;              // 저장 당시 점수 (vulnerability_score)
	private Double rawScore;        // 모델 B 원점수 = 계산 점수 (vulnerability_factor.score, 2026-11-27). 그 전 저장분 · legacy 는 null
	/** 원점수 표시 글자 ("46.25"), 없으면 null (보관함 · 05 화면에서 회색 작은 글씨) */
	public String getRawText() { return rawScore == null ? null : String.format("%.2f", rawScore); }
	private int vulnHhCnt;          // 취약 가구 수 (bld_resident_stat)
	private int prioritySum;        // 가구 가점 합
	private String factorText;      // 현재 기본 기준으로 계산한 요인 ("지하층 · 노후")
	private int priorityRank;       // 내 보관함 안 점수 순위 (우선순위 추정)
	private String status;          // TODO | DOING | DONE (statusExpr)
	private String outcome;         // 건물의 현재 상태 코드 : NONE | DONE | REVISIT_DONE | ABSENT | REFUSED | HOLD (mapper-status.outcome)
	private String savedAt;         // evaluated_at (yyyy-MM-dd)
	private String scenKey;         // 저장할 때 쓴 가중치 시나리오 : base | rain | heat | cold | custom (mapper-archive.scenExpr)
	private String scenBase;        // custom 일 때 어느 프리셋에서 고쳤는지 (criteria.scenario)
	private Long surveyId;          // 담긴 현장확인 리스트 (있으면)
	private String surveyTitle;
	private String checkedAt;       // 가장 최근 조사 기록을 남긴 날 (방문 결과와 상관없음)

	/** 구분 칸 글자 (지도 왼쪽 위 시나리오 버튼 이름과 같게 : map-config.js SCENARIOS) */
	public String getScenLabel() {
		return scenName(scenKey);
	}

	/** 구분 칸 마우스 올림 설명. 사용자 설정이면 어느 프리셋에서 고쳤는지 */
	public String getScenTitle() {
		if ("custom".equals(scenKey)) return scenName(scenBase) + " 가중치에서 직접 고쳐서 저장";
		return scenName(scenKey) + " 가중치로 분석해서 저장";
	}

	public static String scenName(String key) {
		if (key == null) return "기본";
		switch (key) {
		case "rain": return "폭우";
		case "heat": return "폭염";
		case "cold": return "한파";
		case "custom": return "사용자 설정";
		default: return "기본";
		}
	}

	public String getStatusLabel() {
		try { return itgeo.common.WorkStatus.valueOf(status).getLabel(); } catch (Exception e) { return status; }
	}

	/** 방문 결과 글자 ("부재 · 재방문 필요" · "재방문 완료" …). 조사 기록이 없으면 "" */
	public String getOutcomeLabel() {
		return itgeo.common.VisitOutcome.labelOf(outcome);
	}
	// 저장 점수의 산식 : "b" = 점수 모델 B 환산 점수로 저장 (보관함 리스트 criteria JSON 의 model). null = 산식 정보 없이 저장된 기존 점수
	private String scoreModel;
	// 모델 B 저장 점수의 계산 기준 (2026-11-24) : "B 기본" | "B 폭우" | "B 기본 + 한파 현장확인 표시". 그 전 저장분 · legacy 는 null (mapper-archive.savedBasisExpr)
	@com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL) private String scoreBasis;
	/** 폭우 시나리오 점수로 저장했는지 (기본 B 환산 점수와 다른 기준) */
	@com.fasterxml.jackson.annotation.JsonIgnore public boolean isRainBasis() { return "B 폭우".equals(scoreBasis); }
	/** 한파 보기에서 저장했는지 ("B 기본 + 한파 현장확인 표시", 2026-11-30 화면 "한파" 표시용) */
	@com.fasterxml.jackson.annotation.JsonIgnore public boolean isColdBasis() { return scoreBasis != null && scoreBasis.contains("한파"); }
}
