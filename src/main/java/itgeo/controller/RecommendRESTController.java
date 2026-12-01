package itgeo.controller;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.WebUtils;

import jakarta.servlet.http.HttpSession;
import itgeo.common.BadRequestException;
import itgeo.common.RecommenderException;
import itgeo.service.RecommendService;
import itgeo.to.MemberTO;
import itgeo.to.RecommendResultTO;

/**
 * 방문 대상 추천 JSON API (2단계, 2026-11-25). 로그인한 사람만 (LoginInterceptor).
 *
 *   POST api/field/recommend.do        추천받기.  DB 에 쓰지 않는다
 *   POST api/field/recommend/save.do   추천 결과를 방문 리스트로 저장 + 기준일 달력에 넣기
 *
 * 추천 결과는 세션에 잠시 보관한다 (새 테이블을 만들지 않으려고). 저장 요청은 그 보관분의 token 을 보내고,
 * 서버는 보관해 둔 추천과 지금 DB 상태를 다시 확인한 뒤에만 저장한다.
 */
@RestController
public class RecommendRESTController {

	static final String SESSION_KEY = "visitRecommendations";
	static final int KEEP_LAST = 5;      // 세션에 보관하는 최근 추천 수

	@Autowired
	RecommendService recommendService;

	// POST api/field/recommend.do?targetDate=2026-12-01&visitCount=5&scenario=base|rain|cold&sggCd=(시청 계정만)
	@PostMapping(value = "api/field/recommend.do", produces = "application/json;charset=UTF-8")
	public RecommendResultTO recommend(@RequestParam("targetDate") String targetDate,
			@RequestParam(value = "visitCount", required = false) Integer visitCount,
			@RequestParam(value = "scenario", required = false) String scenario,
			@RequestParam(value = "sggCd", required = false) String sggCd,
			HttpSession session) {
		MemberTO member = (MemberTO) session.getAttribute("loginMember");
		RecommendResultTO result = recommendService.recommend(member, targetDate, visitCount, scenario, sggCd);
		keep(session, result);
		return result;
	}

	// POST api/field/recommend/save.do?token=..&bldIds=..&bldIds=..  (bldIds = 화면에 보이는 추천 건물, 방문 순서대로)
	@PostMapping(value = "api/field/recommend/save.do", produces = "application/json;charset=UTF-8")
	public Map<String, Object> save(@RequestParam("token") String token,
			@RequestParam(value = "bldIds", required = false) String[] bldIds,
			HttpSession session) {
		MemberTO member = (MemberTO) session.getAttribute("loginMember");
		RecommendResultTO stored = find(session, token);
		if (stored == null) {
			throw new BadRequestException("추천 결과를 찾을 수 없습니다. 다시 추천을 받아 주세요.");
		}
		List<String> bldIdsOnScreen = bldIds == null ? List.of() : Arrays.asList(bldIds);

		// 같은 추천을 두 번 저장하지 않는다 : 저장 버튼을 연달아 눌러도 두 번째 요청은 첫 번째가 끝난 뒤 "이미 저장됨"을 받는다
		synchronized (stored) {
			boolean already = stored.getSavedSurveyId() != null;
			if (!already) {
				long surveyId = recommendService.saveRecommendation(member, stored, bldIdsOnScreen);
				stored.setSavedSurveyId(surveyId);
			}
			Map<String, Object> out = new LinkedHashMap<>();
			out.put("ok", true);
			out.put("already", already);
			out.put("surveyId", stored.getSavedSurveyId());
			out.put("targetDate", stored.getTargetDate());
			out.put("msg", already ? "이미 저장한 추천입니다." : "방문 리스트에 저장하고 " + stored.getTargetDate() + " 달력에 넣었습니다.");
			return out;
		}
	}

	/** 추천 서버 문제 : 화면에는 안내 문구만, 상태 코드는 종류에 따라 (꺼짐 503 · 시간 초과 504 · 그 밖 502). 리스트를 직접 만드는 기능은 그대로 쓸 수 있다 */
	@ExceptionHandler(RecommenderException.class)
	public ResponseEntity<Map<String, Object>> recommenderProblem(RecommenderException e) {
		HttpStatus status = HttpStatus.BAD_GATEWAY;
		if (e.getKind() == RecommenderException.Kind.DOWN) status = HttpStatus.SERVICE_UNAVAILABLE;
		if (e.getKind() == RecommenderException.Kind.TIMEOUT) status = HttpStatus.GATEWAY_TIMEOUT;

		Map<String, Object> out = new LinkedHashMap<>();
		out.put("ok", false);
		out.put("kind", e.getKind().name());
		out.put("msg", e.userMessage());
		return ResponseEntity.status(status).body(out);
	}

	// ---------- 세션 보관 ----------

	/** 최근 추천 KEEP_LAST 개만 보관 (오래된 것부터 버린다) */
	private static void keep(HttpSession session, RecommendResultTO result) {
		synchronized (WebUtils.getSessionMutex(session)) {
			LinkedHashMap<String, RecommendResultTO> kept = keptIn(session);
			kept.put(result.getToken(), result);
			while (kept.size() > KEEP_LAST) {
				String oldest = kept.keySet().iterator().next();
				kept.remove(oldest);
			}
			session.setAttribute(SESSION_KEY, kept);
		}
	}

	private static RecommendResultTO find(HttpSession session, String token) {
		synchronized (WebUtils.getSessionMutex(session)) {
			return keptIn(session).get(token);
		}
	}

	@SuppressWarnings("unchecked")
	private static LinkedHashMap<String, RecommendResultTO> keptIn(HttpSession session) {
		Object kept = session.getAttribute(SESSION_KEY);
		if (kept instanceof LinkedHashMap) {
			return (LinkedHashMap<String, RecommendResultTO>) kept;
		}
		return new LinkedHashMap<>();
	}
}
