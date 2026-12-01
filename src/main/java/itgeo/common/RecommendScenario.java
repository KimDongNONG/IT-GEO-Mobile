package itgeo.common;

import java.util.List;

import itgeo.to.AnalysisCriteriaTO;

/**
 * 방문 추천에서 고르는 점수 시나리오.
 *
 * 저장 점수는 시나리오마다 계산 기준이 다르다. 기준이 다른 점수를 한 줄로 세워 비교하지 않으려고,
 * 추천할 때 시나리오를 하나 고르고 그 기준으로 저장한 건물끼리만 비교한다.
 *
 *   BASE  기본 B   기본 B 로 저장한 건물
 *   RAIN  폭우     폭우 기준으로 저장한 건물 (기본 B 와 가중치 · 환산 기준이 다르다)
 *   COLD  한파     따로 점수식이 없다. 기본 B 점수를 그대로 쓰고 사용승인 연도가 COLD_YEAR_MAX 이전인 건물만 대상으로 한다.
 *                 그래서 기본 B 로 저장한 건물과 한파로 저장한 건물(둘 다 기본 B 점수)을 함께 본다
 */
public enum RecommendScenario {
	BASE("base", "기본 B", List.of("base"), false),
	RAIN("rain", "폭우", List.of("rain"), false),
	COLD("cold", "한파", List.of("base", "cold"), true);

	private final String key;
	private final String label;
	private final List<String> savedScenarioKeys;   // 이 시나리오에서 후보로 보는 "저장할 때의 시나리오"
	private final boolean oldBuildingOnly;          // 사용승인 연도 필터를 거는가

	RecommendScenario(String key, String label, List<String> savedScenarioKeys, boolean oldBuildingOnly) {
		this.key = key;
		this.label = label;
		this.savedScenarioKeys = savedScenarioKeys;
		this.oldBuildingOnly = oldBuildingOnly;
	}

	public String getKey() { return key; }
	public String getLabel() { return label; }
	public List<String> getSavedScenarioKeys() { return savedScenarioKeys; }
	public boolean isOldBuildingOnly() { return oldBuildingOnly; }

	/** 한파 대상으로 보는 사용승인 연도의 상한 (지도 분석의 한파 기준과 같은 값) */
	public static int coldYearMax() {
		return AnalysisCriteriaTO.COLD_YEAR_MAX;
	}

	/** 화면 값 → 시나리오. 비었으면 기본 B, 모르는 값이면 BadRequestException */
	public static RecommendScenario of(String key) {
		if (key == null || key.isBlank()) return BASE;
		for (RecommendScenario scenario : values()) {
			if (scenario.key.equals(key.trim())) return scenario;
		}
		throw new BadRequestException("추천 시나리오를 확인해 주세요. (기본 B · 폭우 · 한파 중 하나)");
	}
}
