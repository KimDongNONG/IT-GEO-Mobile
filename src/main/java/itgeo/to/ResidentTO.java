package itgeo.to;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonIgnore;

import lombok.Data;

/**
 * 거주 가구 카드 1장 (가구 단위. residentId = household.hh_id)
 * 이름·생년월일은 서비스에서 가림 처리한 값만 내보낸다. 동·호수는 resident.do 로 따로.
 */
@Data
public class ResidentTO {
	private long residentId;
	private String resFlr;
	private String dongNm;        // resident.do 응답에서만 채움
	private String hoNm;          // resident.do 응답에서만 채움
	private Integer hhMbrCnt;
	private String hhType;
	private String riskGrade;
	private String headNm;        // 가림: 김○희
	private String birthDay;      // 가림: 47****
	private Integer maxAge;
	private int old75Cnt;
	private int severeCnt;
	private int pensionCnt;
	private String nearPoorYn;
	private String basicLivingYn;
	private String careBurdenYn;
	private String arrearsYn;
	private String blindSpotYn;   // 사각지대 (복지 체계 밖, +15)
	private String blindSpotType;
	private int priority;         // 거주자 우선 점수 (mapper-resident priorityExpr)
	private String priorityText;  // 가점 내역 "고위험고립 30 · 지하층 10 · 기초연금 3" (12단계 모달 툴팁, ResidentService 가 priorityExpr 와 같은 규칙으로)
	private String supportType;   // 가구원 지원연계 (공적급여 · 민간자원 · 기타서비스, 여러 개면 ' · ' 로)  → 모달 "복지 연계" 원본 값
	private String detectResult;  // 가구원 처리결과 (조치완료 · 단순상담 · 미처리 …)                       → 지원연계 없을 때 그대로
	private List<String> tags = new ArrayList<>();      // 취약 유형 태그 (가점 요인)
	private List<String> benefits = new ArrayList<>();  // 수급 확인용 태그 (기초생활 · 차상위 · 기초연금) : 취약 유형 칸에 점선으로

	// ---------- 2026-11-29 (revision 2-1) 모달 : 소득 구간 · 위기 신호 · 확인해 볼 제도 · 원래 값 5묶음 (ResidentService.fillCrisis 가 채움) ----------
	// 건물 점수 · 후보 · 순위에는 쓰지 않는다. 더미(시연용 가상 데이터)라 화면에 그렇게 표시한다
	private Double medIncRatio;                          // 기준중위소득 대비 (1.0 = 100%). 모달 [위기 신호 순] 정렬에 쓴다
	private String incomeBand;                           // "기준중위소득 32% 이하 (기초수급 아님)" 같은 구간 글자
	private List<String> signals = new ArrayList<>();    // 위기 신호 6개 중 해당 (건보료 체납 · 전기요금 체납 · 국세 체납 · 지방세 체납 30만원 이상 · 최근 실직 · 최근 폐업)
	private List<String> programs = new ArrayList<>();   // 확인해 볼 제도 (규칙 8개, 판정이 아니라 "물어볼 것" 안내)
	private Map<String, List<String>> detail = new LinkedHashMap<>();   // 원래 값 5묶음 : 소득 / 받는 지원 / 체납 / 일자리 변화 / 감면·자격

	// 위 값을 만드는 원래 값 (응답에는 안 내보냄. 화면에는 detail 로 정리해서)
	@JsonIgnore private Long recogIncMonAmt;   // 소득인정액 월 (원)
	@JsonIgnore private String elecArrearsYn;
	@JsonIgnore private String gasDcType;
	@JsonIgnore private String eitcYn;
	@JsonIgnore private Long eitcAmt;
	@JsonIgnore private String ctcYn;
	@JsonIgnore private Long ctcAmt;
	@JsonIgnore private int natlTaxCnt;
	@JsonIgnore private long natlTaxAmt;
	@JsonIgnore private long localTaxMax;
	@JsonIgnore private long localTaxAmt;
	@JsonIgnore private String eiLossDay;
	@JsonIgnore private int lossNoUiCnt;
	@JsonIgnore private int uiCnt;
	@JsonIgnore private long uiAmt;
	@JsonIgnore private int bizCloseCnt;
	@JsonIgnore private String bizCloseDay;
	@JsonIgnore private String bizCloseInd;
	@JsonIgnore private long wageSum;
	@JsonIgnore private long giSum;
	@JsonIgnore private int earnerCnt;
	@JsonIgnore private int old65NoPensionCnt;
	@JsonIgnore private int severe18NoPensionCnt;
	@JsonIgnore private int dsblCnt;
	@JsonIgnore private String dsblPension;
	@JsonIgnore private long dsblPensionAmt;
	@JsonIgnore private String npsType;
	@JsonIgnore private long npsAmt;
	@JsonIgnore private String vetType;
	@JsonIgnore private long vetAmt;
	@JsonIgnore private int copayCnt;
	@JsonIgnore private String nhisQual;
}
