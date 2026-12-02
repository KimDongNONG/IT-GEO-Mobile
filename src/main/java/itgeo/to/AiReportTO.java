package itgeo.to;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnore;

import lombok.Data;

/**
 * AI 현장 확인보고서 한 건 (미리보기 · PDF · HWPX 가 모두 이 내용을 그린다).
 * 생성 직후에는 세션에 초안(draftId)으로 두었다가, [다운로드] 때 파일로 만들어 서버에 저장하고 ai_report 에 남긴다.
 */
@Data
public class AiReportTO implements Serializable {
	private static final long serialVersionUID = 1L;

	private String draftId;
	private String bldId;
	private String format;           // PDF / HWPX
	private String title;            // 2025.10.14~2026.11.22 AI 보고서
	private String periodFrom;       // yyyy-MM-dd
	private String periodTo;
	private int recordCnt;
	private String createdAt;        // yyyy-MM-dd HH:mm
	private String writer;           // 만든 사람 (이름 직급 · 부서)

	private List<String[]> facts = new ArrayList<>();        // 대상 시설 표 [항목, 내용]
	private List<Section> sections = new ArrayList<>();      // AI 가 쓴 본문
	private List<String[]> history = new ArrayList<>();      // 사용한 현장조사이력 표 [방문 일시, 담당자, 방문 결과, 현장 체크, 관찰 메모]

	// ===== 2026-12-02 한 장 브리핑형 (PDF). HWPX · 미리보기 조각은 위 facts · sections · history 를 그대로 쓴다 =====
	private String place;            // 건물 이름 ("가리봉동 12-34 ○○빌라")
	private String addr;
	private String useText;          // "다세대주택 · 지상 4층 / 지하 1층"
	private int savedScore;
	private int adjustedScore;
	private String adjText;          // "+5"
	private String statusTitle;      // "주택과 회신 대기 중"
	private List<String[]> chips = new ArrayList<>();        // 핵심 숫자 [이름, 값] ("방문", "3회")
	@JsonIgnore
	private String mapImg;           // 위치 지도 PNG data URL (ReportMap). 크기가 커서 DB(content JSON)에는 남기지 않는다
	private List<String[]> nearby = new ArrayList<>();       // 반경 100m 주변 건물 [이름, 용도, 거리 m] (이름이 같은 동은 가장 가까운 하나)
	private String nearbyMix;        // "단독주택 26 · 공동주택 17 · 근린생활시설 11" (반경 100m 용도 구성)
	private List<String[]> steps = new ArrayList<>();        // 경과 [날짜 MM.dd, 무엇, 설명] 오래된 순
	private String summary;          // AI : 한눈에 보기 (2 ~ 3문장)
	private List<String> findings = new ArrayList<>();       // AI : 현장에서 확인된 것 (짧은 항목)
	private String hhSummary;        // 거주 가구 요약 ("12가구 · 21명 · 취약 가구 3")
	private List<String[]> households = new ArrayList<>();   // 우선 확인 가구 상위 5 [순위, 층, 세대주(가림), 가구, 가점, 취약 유형, 확인해 볼 제도, 복지 연계]
	private List<Photo> photos = new ArrayList<>();          // 현장 사진 + AI 한 줄
	private String opinion;          // AI : 종합 의견
	private List<String> actions = new ArrayList<>();        // AI : 후속 조치

	@Data
	public static class Photo implements Serializable {
		private static final long serialVersionUID = 1L;
		private int no;
		@JsonIgnore
		private String img;          // 보고서용으로 줄인 JPEG data URL
		private String note;         // AI 한 줄 ("벽면 하단 검은 얼룩 → 곰팡이 의심됨")
		private String date;         // 찍은 기록의 방문 일시
		private String label;        // 앱에서 붙인 라벨
	}

	@Data
	public static class Section implements Serializable {
		private static final long serialVersionUID = 1L;
		private String heading;
		private String body;

		public Section() {}

		public Section(String heading, String body) {
			this.heading = heading;
			this.body = body;
		}
	}
}
