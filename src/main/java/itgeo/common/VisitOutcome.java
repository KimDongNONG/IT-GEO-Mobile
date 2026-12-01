package itgeo.common;

/**
 * 현장 확인 상태의 글자 (2026-11-25).
 * 어떤 방문을 완료로 칠지는 mapper-status.xml 한 곳에서 정하고, SQL 이 아래 코드 중 하나를 돌려준다.
 * 이 enum 은 그 코드를 화면 글자로 바꾸기만 한다. 여기서 방문 결과(MET · ABSENT …)를 다시 해석하지 않는다.
 *
 *   NONE          조사 기록 없음
 *   DONE          가장 최근 방문이 면담
 *   REVISIT_DONE  부재 · 거부 · 보류 뒤에 다시 가서 면담 (완료로 센다)
 *   ABSENT        가장 최근 방문이 부재
 *   REFUSED       가장 최근 방문이 거부
 *   HOLD          가장 최근 방문이 기타
 */
public enum VisitOutcome {
	NONE("", false),
	DONE("확인 완료", true),
	REVISIT_DONE("재방문 완료", true),
	ABSENT("부재 · 재방문 필요", false),
	REFUSED("방문 거부", false),
	HOLD("조사 보류", false);

	private final String label;
	private final boolean done;

	VisitOutcome(String label, boolean done) {
		this.label = label;
		this.done = done;
	}

	public String getLabel() {
		return label;
	}

	/** 완료로 세는 상태인지 (mapper-status.doneOutcomes 와 같은 목록) */
	public boolean isDone() {
		return done;
	}

	/** SQL 이 준 코드 → enum. 비었거나 모르는 값은 NONE */
	public static VisitOutcome of(String code) {
		if (code == null || code.isBlank()) return NONE;
		try {
			return valueOf(code);
		} catch (IllegalArgumentException e) {
			return NONE;
		}
	}

	public static String labelOf(String code) {
		return of(code).getLabel();
	}

	public static boolean isDone(String code) {
		return of(code).isDone();
	}
}
