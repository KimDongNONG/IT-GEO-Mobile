package itgeo.service;

import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import itgeo.common.RecommenderException;
import itgeo.common.RecommenderException.Kind;
import itgeo.to.RecommendCandidateTO;

/**
 * 추천 서버(FastAPI, scikit-learn) 호출.
 *
 * 추천 알고리즘은 여기에 없다. 후보 건물을 JSON 으로 보내고 결과 JSON 을 받아 오는 일만 한다.
 * 브라우저는 추천 서버를 직접 부르지 않는다. 늘 이 클래스를 거친다.
 *
 * 설정 (app.properties)
 *   app.recommender.url          추천 서버 주소. 기본 http://127.0.0.1:8765  (이 PC 안 주소만 허용)
 *   app.recommender.timeout-sec  응답을 기다리는 시간(초). 기본 8
 *
 * 보내는 값 (POST /recommend) : Java 쪽 이름 → JSON 이름
 *   기준일               → target_date        "2026-12-01"
 *   출발 위치            → start_point        { name, lat, lng }
 *   방문 수              → options.visit_count
 *   후보 건물마다        → candidates[]
 *       bldId            → bld_id
 *       lat, lng         → lat, lng
 *       score            → saved_score        (보관함 저장 점수)
 *       absentCount      → absent_count       (실제 방문 기록에서 센 부재 횟수)
 *       부재로 끝남       → revisit_needed
 *       (보내지 않음)      revisit_due         재방문 예정일은 DB 에 없으므로 만들어 보내지 않는다
 *
 * 받는 값은 RecommendService 가 읽는다 (recommendations[], clustering, route, algorithm, warnings, api).
 */
@Component
public class RecommenderClient {

	private static final Logger log = LoggerFactory.getLogger(RecommenderClient.class);
	private static final ObjectMapper JSON = new ObjectMapper();
	private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);

	@Value("${app.recommender.url:http://127.0.0.1:8765}")
	String baseUrl;

	@Value("${app.recommender.timeout-sec:8}")
	int timeoutSec;

	private final HttpClient http = HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build();

	/**
	 * 추천 요청 1건. 성공하면 추천 서버의 응답 JSON 을 그대로 돌려준다.
	 * 실패하면 RecommenderException (종류 : 연결 못 함 · 시간 초과 · 입력 거절 · 서버 오류 · 응답 이상).
	 */
	public JsonNode recommend(String requestId, String targetDate, String startName, double startLat, double startLng,
			int visitCount, List<RecommendCandidateTO> candidates) {
		URI uri = recommendUri();
		String body = toJson(buildRequest(requestId, targetDate, startName, startLat, startLng, visitCount, candidates));

		HttpRequest request = HttpRequest.newBuilder(uri)
				.timeout(Duration.ofSeconds(Math.max(1, timeoutSec)))
				.header("Content-Type", "application/json; charset=UTF-8")
				.POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
				.build();

		HttpResponse<String> response = send(request);
		checkStatus(response);
		return parse(response.body());
	}

	/** 추천 서버에 보낼 요청 본문 (JSON 으로 바꾸기 전의 Map). 시험에서 모양을 확인하려고 따로 뺐다 */
	static Map<String, Object> buildRequest(String requestId, String targetDate, String startName, double startLat, double startLng,
			int visitCount, List<RecommendCandidateTO> candidates) {
		Map<String, Object> startPoint = new LinkedHashMap<>();
		startPoint.put("name", startName);
		startPoint.put("lat", startLat);
		startPoint.put("lng", startLng);

		Map<String, Object> options = new LinkedHashMap<>();
		options.put("visit_count", visitCount);

		List<Map<String, Object>> candidateList = new ArrayList<>();
		for (RecommendCandidateTO building : candidates) {
			Map<String, Object> one = new LinkedHashMap<>();
			one.put("bld_id", building.getBldId());
			one.put("lat", building.getLat());
			one.put("lng", building.getLng());
			one.put("saved_score", building.getScore());
			one.put("absent_count", building.getAbsentCount());
			one.put("revisit_needed", RecommendCandidatePolicy.needsRevisit(building));
			candidateList.add(one);
		}

		Map<String, Object> request = new LinkedHashMap<>();
		request.put("request_id", requestId);
		request.put("target_date", targetDate);
		request.put("start_point", startPoint);
		request.put("options", options);
		request.put("candidates", candidateList);
		return request;
	}

	/** 추천 서버 주소. 이 PC 안(127.0.0.1 · localhost) 주소가 아니면 부르지 않는다 (건물 자료가 밖으로 나가지 않게) */
	URI recommendUri() {
		URI uri;
		try {
			uri = URI.create(baseUrl.trim().replaceAll("/+$", "") + "/recommend");
		} catch (RuntimeException e) {
			throw new RecommenderException(Kind.DOWN, "추천 서버 주소 설정(app.recommender.url)을 읽을 수 없음");
		}
		if (!isLoopback(uri.getHost())) {
			throw new RecommenderException(Kind.DOWN, "추천 서버 주소가 이 PC 안 주소가 아님 (app.recommender.url)");
		}
		return uri;
	}

	static boolean isLoopback(String host) {
		return "127.0.0.1".equals(host) || "localhost".equalsIgnoreCase(host) || "[::1]".equals(host);
	}

	private static String toJson(Map<String, Object> request) {
		try {
			return JSON.writeValueAsString(request);
		} catch (Exception e) {
			throw new RecommenderException(Kind.BAD_RESPONSE, "추천 요청을 만들지 못함", e);
		}
	}

	private HttpResponse<String> send(HttpRequest request) {
		try {
			return http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		} catch (HttpConnectTimeoutException | ConnectException e) {
			log.warn("recommender down : {}", e.toString());
			throw new RecommenderException(Kind.DOWN, "추천 서버에 연결하지 못함", e);
		} catch (HttpTimeoutException e) {
			log.warn("recommender timeout after {}s", timeoutSec);
			throw new RecommenderException(Kind.TIMEOUT, "추천 서버 응답 시간 초과", e);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new RecommenderException(Kind.TIMEOUT, "추천 서버 응답을 기다리다 멈춤", e);
		} catch (Exception e) {
			log.warn("recommender call failed : {}", e.toString());
			throw new RecommenderException(Kind.DOWN, "추천 서버 호출 실패", e);
		}
	}

	/** 200 이 아니면 종류를 나눠 예외로. 로그에는 상태 코드와 오류 코드만 남긴다 (건물 자료는 남기지 않는다) */
	private static void checkStatus(HttpResponse<String> response) {
		int status = response.statusCode();
		if (status == 200) return;

		String errorCode = errorCodeOf(response.body());
		log.warn("recommender HTTP {} code={}", status, errorCode);
		if (status == 504) {
			throw new RecommenderException(Kind.TIMEOUT, "추천 서버 계산 시간 초과 (HTTP 504)");
		}
		if (status >= 400 && status < 500) {
			throw new RecommenderException(Kind.REJECTED, "추천 서버가 입력을 거절함 (HTTP " + status + " " + errorCode + ")");
		}
		throw new RecommenderException(Kind.SERVER_ERROR, "추천 서버 오류 (HTTP " + status + " " + errorCode + ")");
	}

	private static String errorCodeOf(String body) {
		try {
			return JSON.readTree(body).path("error").path("code").asText("");
		} catch (Exception e) {
			return "";
		}
	}

	private static JsonNode parse(String body) {
		try {
			JsonNode root = JSON.readTree(body);
			if (root == null || !root.isObject()) {
				throw new RecommenderException(Kind.BAD_RESPONSE, "추천 서버 응답이 JSON 객체가 아님");
			}
			return root;
		} catch (RecommenderException e) {
			throw e;
		} catch (Exception e) {
			throw new RecommenderException(Kind.BAD_RESPONSE, "추천 서버 응답을 읽지 못함", e);
		}
	}
}
