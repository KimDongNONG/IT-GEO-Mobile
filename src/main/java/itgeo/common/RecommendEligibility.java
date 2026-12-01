package itgeo.common;

/**
 * 보관함 건물 1동을 방문 추천 후보로 쓸 수 있는지의 판정.
 * 판정 규칙은 itgeo.service.RecommendCandidatePolicy 한 곳에 있다. 여기는 이름과 화면 글자만 둔다.
 */
public enum RecommendEligibility {
	CANDIDATE("추천 후보"),
	DONE("확인 완료 (제외)"),
	REVIEW_NEEDED("방문 거부 · 조사 보류 (자동 추천 제외, 따로 확인)"),
	WAITING_IN_LIST("다른 리스트에서 방문 대기 중 (제외)"),
	COLD_NOT_TARGET("한파 대상 아님 · 사용승인 연도 기준 (제외)"),
	NO_COORDINATE("좌표 없음 (제외)");

	private final String label;

	RecommendEligibility(String label) {
		this.label = label;
	}

	public String getLabel() {
		return label;
	}

	public boolean isCandidate() {
		return this == CANDIDATE;
	}
}
