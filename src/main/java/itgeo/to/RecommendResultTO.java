package itgeo.to;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import lombok.Data;

/**
 * 방문 추천 결과 (api/field/recommend.do 응답).
 * 이 결과는 "제안"이다. DB 에는 아무것도 저장되지 않았고, 담당자가 [방문 리스트에 저장] 을 눌러야 저장된다.
 * 같은 객체를 세션에 잠시 보관해 두었다가 저장 요청이 오면 token 으로 찾아 다시 검증한다.
 */
@Data
public class RecommendResultTO implements Serializable {
	private static final long serialVersionUID = 1L;

	private boolean ok = true;
	private String token;                 // 이 추천을 저장할 때 보내는 값 (한 번 만든 추천 = 한 token)

	private String targetDate;            // 추천 기준일 yyyy-MM-dd
	private String sggCd;
	private String guName;
	private String scenario;              // base | rain | cold
	private String scenarioLabel;
	private int visitCountAsked;          // 요청한 방문 수
	private double radiusM;               // 추천 서버가 쓴 반경 (미터)

	private String startName;             // 출발 위치 (구청)
	private double startLat;
	private double startLng;

	private int archivedCount;            // 이 구 · 이 시나리오로 내 보관함에 있는 건물 수 (같은 건물은 1동으로)
	private int candidateCount;           // 그중 추천 후보로 쓴 건물 수
	private Map<String, Integer> excludedCounts = new LinkedHashMap<>();   // 뺀 이유별 건물 수 (화면 글자 → 수)

	private List<RecommendPickTO> picks = new ArrayList<>();               // 추천된 건물 (방문 순서대로)
	private List<RecommendExcludedTO> reviewNeeded = new ArrayList<>();    // 따로 확인할 건물 (거부 · 보류)
	private List<RecommendClusterTO> clusters = new ArrayList<>();

	private double straightKmTotal;       // 출발 위치부터 방문 순서대로 이은 직선거리 합 (km)
	private String distanceBasis;         // "직선거리이며 도로 경로가 아님" 안내

	private String algorithmName;
	private String kmeansLibrary;         // scikit-learn 버전 포함
	private boolean revisitDateUsed;      // 재방문 예정일을 썼는가 (실제 DB 에는 없으므로 false)
	private List<String> notes = new ArrayList<>();                        // 사용자에게 알릴 참고 사항

	private Long savedSurveyId;           // 저장했다면 그 리스트 ID (같은 추천을 두 번 저장하지 않게 하는 표시)
}
