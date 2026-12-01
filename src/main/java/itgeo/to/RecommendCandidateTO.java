package itgeo.to;

import lombok.Data;

/**
 * 방문 추천 후보를 고르기 전의 "내 보관함 건물 1동" (mapper-recommend.getArchivedBuildings 의 한 줄).
 * 이 건물을 추천 후보로 쓸 수 있는지는 RecommendCandidatePolicy 가 아래 값으로 판단한다.
 */
@Data
public class RecommendCandidateTO {
	private long factorId;            // 보관함 저장 1건 (vulnerability_factor). 리스트에 담을 때 이 값을 쓴다
	private String bldId;
	private String sggCd;
	private String emdNm;
	private String addr;
	private String bldNm;
	private String useNm;
	private Double lat;
	private Double lng;
	private Integer useaprYear;       // 사용승인 연도 (모르면 null). 한파 시나리오의 대상 여부에 쓴다

	private int score;                // 보관함에 저장할 때의 점수 (화면에 보이는 환산 점수)
	private String scenKey;           // 저장할 때의 시나리오 : base | rain | cold | custom
	private String scoreBasis;        // 저장 점수의 계산 기준 글자 ("B 기본" 등)
	private String savedAt;           // yyyy-MM-dd

	private String outcome;           // 건물의 현재 상태 코드 (mapper-status.outcome) : NONE | DONE | REVISIT_DONE | ABSENT | REFUSED | HOLD
	private int absentCount;          // 내 방문 기록 중 부재 횟수
	private int visitCount;           // 내 방문 기록 수
	private String lastVisitedAt;     // 가장 최근 방문일 (없으면 null)

	private Long waitingSurveyId;     // 방문을 기다리는 중인 내 다른 리스트 (없으면 null)
	private String waitingSurveyTitle;

	/** 화면에 보일 건물 이름 : 건물명 → 없으면 용도 → 없으면 주소 */
	public String getTitle() {
		if (bldNm != null && !bldNm.isBlank()) return bldNm;
		if (useNm != null && !useNm.isBlank()) return useNm;
		return addr;
	}

	public String getOutcomeLabel() {
		return itgeo.common.VisitOutcome.labelOf(outcome);
	}
}
