package itgeo.to;

import java.util.ArrayList;
import java.util.List;

import lombok.Data;

// 현장확인 리스트 1개 = survey_list (+ 건물 수 · 진행). 클래스명은 화면 기준(Field) 그대로
@Data
public class FieldListTO {
	private long surveyId;
	private long userId;
	private String title;
	private String createdAt;
	private String updatedAt;
	private int itemCnt;            // survey_plan 수
	private int doneCnt;            // 건물의 현재 상태가 완료인 항목 수 (부재 · 거부 · 보류는 세지 않는다)
	private int visitedCnt;         // 이 리스트에서 조사 기록을 남긴 항목 수 (결과와 상관없음)
	private String sggCd;           // 리스트의 구 (survey_list.sgg_cd, 한 리스트 = 한 구). 옛 리스트는 첫 건물 기준
	private String moveMode;        // WALK | TRANSIT | CAR
	private String emdNm;
	private String firstAddr;       // "가리봉동 12-34 다세대주택 외 3동" 의 앞부분
	private List<FieldItemTO> items = new ArrayList<>();   // 상세 · 펼침용

	public boolean isDone() { return itemCnt > 0 && doneCnt >= itemCnt; }

	/** 리스트 진행 단계 : todo 조사 전 (기록 · 완료 없음) / doing 조사 중 / done 확인 완료 (전부 완료). 화면 색 · 글자에 쓴다 */
	public String getStage() {
		if (isDone()) return "done";
		if (doneCnt > 0 || visitedCnt > 0) return "doing";
		return "todo";
	}
	public int getProgressPct() { return itemCnt == 0 ? 0 : (int) Math.round(doneCnt * 100.0 / itemCnt); }
	public String getGuName() {
		if ("11530".equals(sggCd)) return "구로구";
		if ("11470".equals(sggCd)) return "양천구";
		if ("11560".equals(sggCd)) return "영등포구";
		return "";
	}
}
