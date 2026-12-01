package itgeo.service;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.JsonNode;

import itgeo.common.BadRequestException;
import itgeo.common.ForbiddenException;
import itgeo.common.RecommendEligibility;
import itgeo.common.RecommendScenario;
import itgeo.common.RecommenderException;
import itgeo.common.RecommenderException.Kind;
import itgeo.dao.FieldDAO;
import itgeo.dao.RecommendDAO;
import itgeo.to.MemberTO;
import itgeo.to.RecommendCandidateTO;
import itgeo.to.RecommendClusterTO;
import itgeo.to.RecommendExcludedTO;
import itgeo.to.RecommendPickTO;
import itgeo.to.RecommendResultTO;

/**
 * 방문 대상 추천 (2단계, 2026-11-25).
 *
 * 흐름
 *   [추천]  1. 로그인한 사람과 관할 구를 확인한다
 *          2. 내 보관함 건물을 DB 에서 조회한다 (RecommendDAO)
 *          3. 추천 대상만 남긴다 (RecommendCandidatePolicy)
 *          4. 추천 서버에 보낸다 (RecommenderClient → FastAPI → scikit-learn)
 *          5. 돌아온 건물 ID 가 내가 보낸 후보 안에 있는지 다시 확인한다
 *          6. 화면에 줄 결과를 만든다.  여기까지 DB 에는 아무것도 쓰지 않는다
 *   [저장]  담당자가 [방문 리스트에 저장] 을 눌렀을 때만.
 *          7. 추천받았던 건물이 지금도 추천 대상인지 DB 에서 다시 확인한다
 *          8. 기존 리스트 저장 기능(FieldService.saveField)과 달력 기능(ScheduleService.add)으로 저장한다
 *
 * 추천 알고리즘(K-means · 우선순위 규칙)은 이 클래스에 없다. 추천 서버가 계산한 순서 · 군집 · 사유를 그대로 옮긴다.
 */
@Service
public class RecommendService {

	private static final Logger log = LoggerFactory.getLogger(RecommendService.class);

	public static final int VISIT_COUNT_DEFAULT = 5;
	public static final int VISIT_COUNT_MAX = 10;
	static final String TITLE_PREFIX = "추천 방문 ";

	@Autowired
	RecommendDAO recommendDAO;

	@Autowired
	FieldDAO fieldDAO;

	@Autowired
	RecommenderClient recommenderClient;

	@Autowired
	FieldService fieldService;

	@Autowired
	ScheduleService scheduleService;

	// =====================================================================
	// 추천
	// =====================================================================

	/**
	 * 방문 대상 추천. DB 에 쓰지 않는다.
	 *
	 * @param member       로그인한 사람 (세션)
	 * @param targetDate   기준일 yyyy-MM-dd
	 * @param visitCount   방문 수 (비우면 5)
	 * @param scenarioKey  base | rain | cold (비우면 base)
	 * @param sggCd        구 코드. 구청 계정은 비워도 되고(소속 구), 다른 구를 넣으면 거절한다. 시청 계정은 꼭 넣는다
	 */
	public RecommendResultTO recommend(MemberTO member, String targetDate, Integer visitCount, String scenarioKey, String sggCd) {
		String gu = allowedGu(member, sggCd);
		String date = validDate(targetDate);
		int count = validVisitCount(visitCount);
		RecommendScenario scenario = RecommendScenario.of(scenarioKey);

		List<RecommendCandidateTO> archived = recommendDAO.getArchivedBuildings(member.getUserId(), gu, scenario.getSavedScenarioKeys(), date);

		RecommendResultTO result = newResult(gu, date, count, scenario);
		List<RecommendCandidateTO> candidates = pickCandidates(archived, scenario, result);
		addScopeNotes(result, member.getUserId(), gu, scenario, archived.size());

		if (candidates.isEmpty()) {
			result.getNotes().add("추천할 수 있는 건물이 없습니다. 보관함에 이 시나리오로 저장한 건물이 있는지, 이미 다른 리스트에 담았는지 확인해 주세요.");
			return result;
		}

		JsonNode response = recommenderClient.recommend(result.getToken(), date,
				result.getStartName(), result.getStartLat(), result.getStartLng(), count, candidates);

		fillFromRecommender(result, response, candidates, count);
		log.info("recommend gu={} scenario={} date={} archived={} candidates={} picks={}",
				gu, scenario.getKey(), date, archived.size(), candidates.size(), result.getPicks().size());
		return result;
	}

	/** 빈 결과 틀 : 요청 조건 · 출발 위치(구청) · 저장할 때 쓸 token */
	private static RecommendResultTO newResult(String gu, String date, int count, RecommendScenario scenario) {
		Object[] office = FieldService.guOffice(gu);     // [이름, 위도, 경도]

		RecommendResultTO result = new RecommendResultTO();
		result.setToken(UUID.randomUUID().toString());
		result.setTargetDate(date);
		result.setSggCd(gu);
		result.setGuName(MapService.GU_NAME.getOrDefault(gu, gu));
		result.setScenario(scenario.getKey());
		result.setScenarioLabel(scenario.getLabel());
		result.setVisitCountAsked(count);
		result.setStartName((String) office[0]);
		result.setStartLat((Double) office[1]);
		result.setStartLng((Double) office[2]);
		result.setRevisitDateUsed(false);
		return result;
	}

	/**
	 * 보관함 건물을 규칙으로 나눈다. 후보는 돌려주고, 뺀 건물은 이유별로 세어 result 에 적는다.
	 * 방문 거부 · 조사 보류 건물은 "따로 확인" 목록에 담는다.
	 */
	private static List<RecommendCandidateTO> pickCandidates(List<RecommendCandidateTO> archived, RecommendScenario scenario, RecommendResultTO result) {
		List<RecommendCandidateTO> candidates = new ArrayList<>();
		for (RecommendCandidateTO building : archived) {
			RecommendEligibility eligibility = RecommendCandidatePolicy.judge(building, scenario);
			if (eligibility.isCandidate()) {
				candidates.add(building);
				continue;
			}
			result.getExcludedCounts().merge(eligibility.getLabel(), 1, Integer::sum);
			if (eligibility == RecommendEligibility.REVIEW_NEEDED) {
				result.getReviewNeeded().add(toReviewItem(building));
			}
		}
		result.setArchivedCount(archived.size());
		result.setCandidateCount(candidates.size());
		return candidates;
	}

	private static RecommendExcludedTO toReviewItem(RecommendCandidateTO building) {
		RecommendExcludedTO item = new RecommendExcludedTO();
		item.setBldId(building.getBldId());
		item.setTitle(building.getTitle());
		item.setAddr(building.getAddr());
		item.setScore(building.getScore());
		item.setOutcome(building.getOutcome());
		item.setOutcomeLabel(building.getOutcomeLabel());
		item.setLastVisitedAt(building.getLastVisitedAt());
		return item;
	}

	/** 사용자에게 알릴 것 : 어떤 저장 건끼리 비교했는지, 재방문 예정일을 쓰지 않았다는 것 */
	private void addScopeNotes(RecommendResultTO result, long userId, String gu, RecommendScenario scenario, int comparedCount) {
		if (scenario.isOldBuildingOnly()) {
			result.getNotes().add("한파는 따로 점수식이 없습니다. 기본 B 점수를 쓰고, 사용승인 연도가 " + RecommendScenario.coldYearMax() + "년까지인 건물만 대상으로 했습니다.");
		} else {
			result.getNotes().add(scenario.getLabel() + " 기준으로 저장한 점수끼리만 비교했습니다.");
		}
		int otherBasis = recommendDAO.countArchivedBuildings(userId, gu) - comparedCount;
		if (otherBasis > 0) {
			result.getNotes().add("다른 기준으로만 저장한 건물 " + otherBasis + "동은 점수 기준이 달라 이번 비교에 넣지 않았습니다.");
		}
		result.getNotes().add("재방문 예정일은 따로 관리하지 않습니다. 실제 방문 기록의 부재 횟수와 현재 방문 상태로 우선순위를 정했습니다.");
	}

	// =====================================================================
	// 추천 서버 응답 읽기
	// =====================================================================

	/** 추천 서버 응답을 확인하고 result 에 옮긴다. 약속과 다르면 결과를 쓰지 않고 RecommenderException(BAD_RESPONSE) */
	private static void fillFromRecommender(RecommendResultTO result, JsonNode response, List<RecommendCandidateTO> candidates, int askedCount) {
		Map<String, RecommendCandidateTO> sentById = new HashMap<>();
		for (RecommendCandidateTO building : candidates) {
			sentById.put(building.getBldId(), building);
		}

		JsonNode recommendations = response.path("recommendations");
		checkRecommendations(recommendations, sentById, askedCount);

		for (JsonNode one : recommendations) {
			RecommendCandidateTO building = sentById.get(one.path("bld_id").asText());
			result.getPicks().add(toPick(one, building));
		}
		fillClusters(result, response.path("clustering").path("clusters"));

		JsonNode route = response.path("route");
		result.setStraightKmTotal(route.path("straight_km_total").asDouble(0));
		result.setDistanceBasis(route.path("distance_basis").asText("위경도 직선거리 (도로 거리 · 이동시간 아님)"));

		JsonNode algorithm = response.path("algorithm");
		result.setAlgorithmName(algorithm.path("name").asText(""));
		result.setKmeansLibrary("scikit-learn " + algorithm.path("versions").path("scikit-learn").asText(""));
		result.setRadiusM(algorithm.path("rules").path("radius_m").asDouble(0));

		for (JsonNode warning : response.path("warnings")) {
			result.getNotes().add(warning.asText());
		}
	}

	/**
	 * 추천 서버가 돌려준 건물 목록 다시 확인.
	 *   - 내가 보낸 후보 안의 건물인가 (보내지 않은 ID 가 섞이면 전체를 버린다)
	 *   - 같은 건물이 두 번 나오지 않는가
	 *   - 요청한 방문 수를 넘지 않는가, 순서가 1부터 차례인가
	 */
	static void checkRecommendations(JsonNode recommendations, Map<String, RecommendCandidateTO> sentById, int askedCount) {
		if (!recommendations.isArray() || recommendations.isEmpty()) {
			throw new RecommenderException(Kind.BAD_RESPONSE, "추천 결과가 비어 있음");
		}
		if (recommendations.size() > askedCount) {
			throw new RecommenderException(Kind.BAD_RESPONSE, "요청한 방문 수보다 많은 결과");
		}
		Set<String> seen = new HashSet<>();
		int expectedOrder = 1;
		for (JsonNode one : recommendations) {
			String bldId = one.path("bld_id").asText("");
			if (!sentById.containsKey(bldId)) {
				throw new RecommenderException(Kind.BAD_RESPONSE, "보내지 않은 건물이 결과에 있음");
			}
			if (!seen.add(bldId)) {
				throw new RecommenderException(Kind.BAD_RESPONSE, "같은 건물이 결과에 두 번 있음");
			}
			if (one.path("visit_order").asInt(-1) != expectedOrder) {
				throw new RecommenderException(Kind.BAD_RESPONSE, "방문 순서가 차례대로가 아님");
			}
			expectedOrder++;
		}
	}

	/** 추천된 건물 1동 : 건물 정보는 DB 값, 순서 · 군집 · 우선순위 · 거리는 추천 서버 값 */
	private static RecommendPickTO toPick(JsonNode one, RecommendCandidateTO building) {
		RecommendPickTO pick = new RecommendPickTO();
		pick.setFactorId(building.getFactorId());
		pick.setBldId(building.getBldId());
		pick.setTitle(building.getTitle());
		pick.setAddr(building.getAddr());
		pick.setEmdNm(building.getEmdNm());
		pick.setLat(building.getLat());
		pick.setLng(building.getLng());
		pick.setScore(building.getScore());
		pick.setScoreBasis(building.getScoreBasis());
		pick.setOutcome(building.getOutcome());
		pick.setOutcomeLabel(building.getOutcomeLabel().isEmpty() ? "방문 전" : building.getOutcomeLabel());
		pick.setAbsentCount(building.getAbsentCount());
		pick.setLastVisitedAt(building.getLastVisitedAt());

		pick.setVisitOrder(one.path("visit_order").asInt());
		pick.setClusterId(one.path("cluster_id").asInt());
		pick.setPriorityRank(one.path("priority_rank").asInt());
		pick.setPickStep(one.path("pick_step").asText(""));
		pick.setReasonDetail(one.path("reason").asText(""));
		pick.setLegKm(one.path("straight_km_from_previous").asDouble(0));
		pick.setReason(friendlyReason(pick));
		return pick;
	}

	/**
	 * 추천 사유를 담당자가 읽기 쉬운 문장으로.
	 * 추천 서버의 선정 단계(C1 ~ C5)를 말로 풀기만 한다. 왜 골랐는지를 여기서 다시 계산하지 않는다.
	 * 거리 · 순위 같은 숫자는 추천 서버 원문(reasonDetail)에 있고 화면에 같이 보인다.
	 */
	static String friendlyReason(RecommendPickTO pick) {
		String step = pick.getPickStep();
		String revisit = pick.getAbsentCount() > 0 ? " 지난 방문 때 부재여서 다시 가야 하는 곳입니다." : "";
		if (step.startsWith("C1")) {
			return "후보 가운데 우선순위가 가장 높은 건물입니다." + revisit;
		}
		if (step.startsWith("C2")) {
			return "우선순위 1위 건물 가까이에 있으면서 먼저 확인할 필요가 큰 건물입니다." + revisit;
		}
		if (step.startsWith("C3")) {
			return "우선순위 1위 건물과 같은 구역(군집)에 있어 함께 방문하기 좋습니다." + revisit;
		}
		if (step.startsWith("C4")) {
			return "구역(군집)은 다르지만 우선순위 1위 건물 가까이에 있습니다." + revisit;
		}
		if (step.startsWith("C5")) {
			return "가까운 후보가 모자라 우선순위 1위 건물에서 가까운 순서로 채웠습니다." + revisit;
		}
		return "추천 서버가 고른 건물입니다." + revisit;
	}

	/** 군집 목록 (지도 표시용) + 군집마다 이번에 추천된 건물 수 */
	private static void fillClusters(RecommendResultTO result, JsonNode clusters) {
		Map<Integer, Integer> pickedPerCluster = new HashMap<>();
		for (RecommendPickTO pick : result.getPicks()) {
			pickedPerCluster.merge(pick.getClusterId(), 1, Integer::sum);
		}
		for (JsonNode one : clusters) {
			RecommendClusterTO cluster = new RecommendClusterTO();
			cluster.setClusterId(one.path("cluster_id").asInt());
			cluster.setSize(one.path("size").asInt());
			cluster.setCenterLat(one.path("center_lat").asDouble());
			cluster.setCenterLng(one.path("center_lng").asDouble());
			cluster.setPickedCount(pickedPerCluster.getOrDefault(cluster.getClusterId(), 0));
			result.getClusters().add(cluster);
		}
	}

	// =====================================================================
	// 저장 (담당자가 눌렀을 때만)
	// =====================================================================

	/**
	 * 추천 결과를 방문 리스트로 저장하고 기준일 달력에 넣는다. 저장한 리스트 ID 를 돌려준다.
	 *
	 * 화면이 보낸 건물 ID 는 "화면이 보고 있는 추천이 서버가 가진 추천과 같은지" 확인하는 데만 쓴다.
	 * 실제로 저장하는 건물은 서버가 보관한 추천(stored)과 지금 DB 에서 다시 조회한 값으로 정한다.
	 * 하나라도 조건에 맞지 않으면 아무것도 저장하지 않는다 (트랜잭션).
	 */
	@Transactional
	public long saveRecommendation(MemberTO member, RecommendResultTO stored, List<String> bldIdsOnScreen) {
		String gu = allowedGu(member, stored.getSggCd());
		if (stored.getPicks().isEmpty()) {
			throw new BadRequestException("저장할 추천 건물이 없습니다.");
		}
		checkSameAsStored(stored, bldIdsOnScreen);

		RecommendScenario scenario = RecommendScenario.of(stored.getScenario());
		List<Long> factorIds = stillEligibleFactorIds(member.getUserId(), gu, scenario, stored);

		String memberGu = member.isGuUser() ? member.getSggCd() : null;
		String title = nextTitle(member.getUserId(), stored);
		long surveyId = fieldService.saveField(member.getUserId(), memberGu, 0, title, null, factorIds);
		scheduleService.add(member.getUserId(), memberGu, surveyId, stored.getTargetDate());

		log.info("recommendation saved surveyId={} gu={} date={} buildings={}", surveyId, gu, stored.getTargetDate(), factorIds.size());
		return surveyId;
	}

	/** 화면이 보낸 건물 목록이 서버가 보관한 추천과 같은 건물 · 같은 순서인지 */
	static void checkSameAsStored(RecommendResultTO stored, List<String> bldIdsOnScreen) {
		List<String> storedIds = new ArrayList<>();
		for (RecommendPickTO pick : stored.getPicks()) {
			storedIds.add(pick.getBldId());
		}
		if (bldIdsOnScreen == null || !storedIds.equals(bldIdsOnScreen)) {
			throw new BadRequestException("화면의 추천 목록이 서버의 추천 결과와 다릅니다. 다시 추천을 받아 주세요.");
		}
	}

	/**
	 * 추천받았던 건물이 지금도 추천 대상인지 DB 에서 다시 확인하고, 저장에 쓸 보관함 ID(factorId)를 방문 순서대로 돌려준다.
	 * 그 사이 방문을 마쳤거나, 다른 리스트에 담았거나, 보관함에서 뺀 건물이 있으면 저장하지 않는다.
	 */
	private List<Long> stillEligibleFactorIds(long userId, String gu, RecommendScenario scenario, RecommendResultTO stored) {
		List<RecommendCandidateTO> archivedNow = recommendDAO.getArchivedBuildings(userId, gu, scenario.getSavedScenarioKeys(), stored.getTargetDate());
		Map<String, RecommendCandidateTO> nowById = new HashMap<>();
		for (RecommendCandidateTO building : archivedNow) {
			nowById.put(building.getBldId(), building);
		}

		List<Long> factorIds = new ArrayList<>();
		List<String> changed = new ArrayList<>();
		for (RecommendPickTO pick : stored.getPicks()) {
			RecommendCandidateTO now = nowById.get(pick.getBldId());
			if (now == null) {
				changed.add(pick.getTitle() + " : 보관함에 없음");
				continue;
			}
			RecommendEligibility eligibility = RecommendCandidatePolicy.judge(now, scenario);
			if (!eligibility.isCandidate()) {
				changed.add(pick.getTitle() + " : " + eligibility.getLabel());
				continue;
			}
			factorIds.add(now.getFactorId());
		}
		if (!changed.isEmpty()) {
			throw new BadRequestException("추천을 받은 뒤 상태가 바뀐 건물이 있어 저장하지 않았습니다. 다시 추천을 받아 주세요. (" + String.join(", ", changed) + ")");
		}
		return factorIds;
	}

	/** 리스트 이름 : "추천 방문 2026-12-01 (기본 B)". 같은 이름이 이미 있으면 뒤에 2, 3 … 을 붙인다 */
	private String nextTitle(long userId, RecommendResultTO stored) {
		String base = TITLE_PREFIX + stored.getTargetDate() + " (" + stored.getScenarioLabel() + ")";
		Set<String> used = new HashSet<>(fieldDAO.getAutoTitles(userId, base));
		if (!used.contains(base)) {
			return base;
		}
		int number = 2;
		while (used.contains(base + " " + number)) {
			number++;
		}
		return base + " " + number;
	}

	// =====================================================================
	// 입력값 확인
	// =====================================================================

	/**
	 * 이 사람이 추천받을 수 있는 구.
	 *   구청 계정 : 소속 구만. 다른 구를 요청하면 ForbiddenException (403)
	 *   시청 계정 : 세 구 중 하나를 꼭 골라야 한다 (한 리스트 = 한 구)
	 */
	static String allowedGu(MemberTO member, String requestedGu) {
		String requested = requestedGu == null ? "" : requestedGu.trim();
		if (member.isGuUser()) {
			if (!requested.isEmpty() && !requested.equals(member.getSggCd())) {
				throw new ForbiddenException("담당 구역이 아닌 곳은 추천받을 수 없습니다.");
			}
			return member.getSggCd();
		}
		if (!MapService.GU_NAME.containsKey(requested)) {
			throw new BadRequestException("추천받을 구를 골라 주세요.");
		}
		return requested;
	}

	static String validDate(String targetDate) {
		try {
			return LocalDate.parse(targetDate == null ? "" : targetDate.trim()).toString();
		} catch (DateTimeParseException e) {
			throw new BadRequestException("기준일을 확인해 주세요. (예: 2026-12-01)");
		}
	}

	static int validVisitCount(Integer visitCount) {
		if (visitCount == null) {
			return VISIT_COUNT_DEFAULT;
		}
		if (visitCount < 1 || visitCount > VISIT_COUNT_MAX) {
			throw new BadRequestException("방문 수는 1곳부터 " + VISIT_COUNT_MAX + "곳까지 고를 수 있습니다.");
		}
		return visitCount;
	}
}
