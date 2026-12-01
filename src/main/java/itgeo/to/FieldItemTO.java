package itgeo.to;

import lombok.Data;

// 현장확인 리스트 항목 1건 = survey_plan (+ factor · building · 확인 기록)
@Data
public class FieldItemTO {
	private Long planId;
	private long surveyId;
	private long factorId;
	private String bldId;
	private Integer visitOrder;
	private String planDate;
	// building
	private String addr;
	private String bldNm;
	private String useNm;
	private String emdNm;
	private String sggCd;
	private String useaprDay;
	private Integer grndFlr;
	private Integer ugrndFlr;
	private double lat;
	private double lng;
	private String welfNm;
	private double welfDist;
	private String hospNm;
	private double hospDist;
	// factor
	private int score;              // 저장 당시 점수
	private String factorText;
	private int vulnHhCnt;          // 취약 가구 수 (bld_resident_stat)
	private String scenKey;         // 저장할 때 쓴 가중치 시나리오 : base | rain | heat | cold | custom (mapper-archive.scenExpr)
	private String scenBase;        // custom 일 때 어느 프리셋에서 고쳤는지
	// 이 항목에 직접 남긴 기록 중 가장 최근 것 (survey_record + visit_history). 없으면 null
	private String checkedAt;
	private String checkResult;     // MET / ABSENT / REFUSED / OTHER
	private String checkContent;
	// 건물의 현재 상태 코드 (mapper-status.outcome). 다른 리스트에서 재방문해 완료한 것도 반영된다
	private String outcome;
	// 경로 (서비스가 계산)
	private double legKm;           // 이전 지점에서 거리
	private int legMin;             // 이전 지점에서 도보 분

	/** 확인 완료인지. 조사 기록이 있어도 부재 · 거부 · 보류로 끝났으면 false */
	public boolean isChecked() { return itgeo.common.VisitOutcome.isDone(outcome); }
	/** 방문 결과 글자 ("확인 완료" · "부재 · 재방문 필요" …). 조사 기록이 없으면 "" */
	public String getOutcomeLabel() { return itgeo.common.VisitOutcome.labelOf(outcome); }
	/** 구분 칸 글자 · 마우스 올림 설명 (보관함 · 리스트 편집과 같은 이름) */
	public String getScenLabel() { return ArchiveRowTO.scenName(scenKey); }
	public String getScenTitle() {
		if ("custom".equals(scenKey)) return ArchiveRowTO.scenName(scenBase) + " 가중치에서 직접 고쳐서 저장";
		return ArchiveRowTO.scenName(scenKey) + " 가중치로 분석해서 저장";
	}
	public String getTitle() {
		String s = Common.shortAddr(addr);
		return bldNm != null && !bldNm.isBlank() ? s + " " + bldNm : useNm != null ? s + " " + useNm : s;
	}
	public String getBuildingInfo() {
		String yr = useaprDay != null && useaprDay.length() == 8 ? useaprDay.substring(0, 4) + "년" : "준공 미상";
		String fl = (grndFlr != null ? "지상 " + grndFlr + "층" : "") + (ugrndFlr != null && ugrndFlr > 0 ? " · 지하 " + ugrndFlr + "층" : "");
		return yr + (fl.isEmpty() ? "" : " · " + fl);
	}

	/** JSP 에서 쓰는 주소 줄이기 ("서울특별시 구로구 가리봉동 12-34" → "가리봉동 12-34") */
	public static class Common {
		public static String shortAddr(String addr) {
			if (addr == null) return "";
			return addr.replaceFirst("^서울특별시\\s+", "").replaceFirst("^\\S+구\\s+", "");
		}
	}
	// 저장 점수의 산식 : "b" = 점수 모델 B 환산 점수로 저장 (보관함 리스트 criteria JSON 의 model). null = 산식 정보 없이 저장된 기존 점수
	private String scoreModel;
}
