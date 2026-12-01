package itgeo.service;

import itgeo.common.RecommendEligibility;
import itgeo.common.RecommendScenario;
import itgeo.common.VisitOutcome;
import itgeo.to.RecommendCandidateTO;

/**
 * 보관함 건물 1동을 방문 추천 후보로 쓸지 정하는 규칙 (한 곳에 모아 둔다).
 *
 * DB 도 추천 서버도 부르지 않는 순수한 판단이라 값만 넣어 바로 시험할 수 있다 (RecommendCandidatePolicyTest).
 * 추천을 만들 때와 저장할 때 같은 규칙을 쓴다. 그래서 추천을 받은 뒤 상태가 바뀐 건물은 저장 단계에서 걸러진다.
 *
 * 규칙 (위에서부터 먼저 맞는 것 하나)
 *   1. 한파 시나리오인데 사용승인 연도가 기준(1979년) 이후이거나 모름  → 한파 대상 아님
 *   2. 현재 상태가 확인 완료 · 재방문 완료                              → 제외
 *   3. 현재 상태가 방문 거부 · 조사 보류                                → 자동 추천에서 빼고 "따로 확인" 목록으로
 *        (거부한 곳을 다시 찾아갈지, 보류를 언제 풀지는 정해진 정책이 없다. 여기서 새로 정하지 않는다)
 *   4. 좌표가 없음                                                     → 제외 (거리 계산을 할 수 없다)
 *   5. 내 다른 리스트에서 방문을 기다리는 중                            → 제외 (같은 건물을 두 일정에 넣지 않는다)
 *   6. 그 밖 (방문 전, 부재)                                           → 후보.  부재는 재방문 후보로 남는다
 */
public final class RecommendCandidatePolicy {

	private RecommendCandidatePolicy() {
	}

	public static RecommendEligibility judge(RecommendCandidateTO building, RecommendScenario scenario) {
		if (scenario.isOldBuildingOnly() && !isColdTarget(building)) {
			return RecommendEligibility.COLD_NOT_TARGET;
		}

		VisitOutcome outcome = VisitOutcome.of(building.getOutcome());
		if (outcome.isDone()) {
			return RecommendEligibility.DONE;
		}
		if (outcome == VisitOutcome.REFUSED || outcome == VisitOutcome.HOLD) {
			return RecommendEligibility.REVIEW_NEEDED;
		}

		if (building.getLat() == null || building.getLng() == null) {
			return RecommendEligibility.NO_COORDINATE;
		}
		if (building.getWaitingSurveyId() != null) {
			return RecommendEligibility.WAITING_IN_LIST;
		}
		return RecommendEligibility.CANDIDATE;
	}

	/** 한파 대상 : 사용승인 연도를 알고, 그 연도가 기준 이하인 건물 (지도 분석의 한파 기준과 같다) */
	static boolean isColdTarget(RecommendCandidateTO building) {
		Integer year = building.getUseaprYear();
		return year != null && year <= RecommendScenario.coldYearMax();
	}

	/** 부재로 끝나 다시 가야 하는 건물인지 (추천 서버에 revisit_needed 로 보낸다) */
	public static boolean needsRevisit(RecommendCandidateTO building) {
		return VisitOutcome.of(building.getOutcome()) == VisitOutcome.ABSENT;
	}
}
