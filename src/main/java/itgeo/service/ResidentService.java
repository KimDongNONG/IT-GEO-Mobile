package itgeo.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import itgeo.dao.ResidentDAO;
import itgeo.to.FloorStatTO;
import itgeo.to.ResidentCountTO;
import itgeo.to.ResidentTO;

/**
 * 거주자 조회. 개인정보는 여기서 가림 처리하고 원문은 내보내지 않는다.
 * 지도·리스트·상세 = 집계만 / 거주 가구 탭 = 가림 카드 / 정보 확인하기 = 동·호수만
 * 모달 "복지 연계" 칸은 원본 값(support_type / detect_result) 그대로 — 임의 규칙 없음 (5-1). 판단은 map-panel.js welfare()
 */
@Service
public class ResidentService {

	@Autowired
	ResidentDAO dao;

	// 건물별 집계 ("고위험고립 2가구 · 75세 이상 3명")
	public ResidentCountTO getResidentCount(String bldId) {
		ResidentCountTO cnt = dao.getResidentCount(bldId);
		return cnt == null ? new ResidentCountTO() : cnt;
	}

	// 3D 층 색칠 : 층별 가구 수 · 취약 가구 수 (개인정보 없음)
	public List<FloorStatTO> getFloorStat(String bldId) {
		return dao.getFloorStat(bldId);
	}

	// 거주 가구 탭 : 세대 카드 (이름·생년월일 가림, 태그 생성)
	public List<ResidentTO> getResidentList(String bldId) {
		List<ResidentTO> list = dao.getResidentList(bldId);
		for (ResidentTO r : list) {
			r.setHeadNm(maskName(r.getHeadNm()));
			r.setBirthDay(maskBirth(r.getBirthDay()));
			r.setDongNm(null);   // 동·호수는 "정보 확인하기" 에서만
			r.setHoNm(null);
			fillTags(r);
			fillCrisis(r);
		}
		return list;
	}

	/*
	 * ---------- 모달 : 소득 구간 · 위기 신호 · 확인해 볼 제도 (2026-11-29, revision 2-1) ----------
	 * 규칙 · 근거 = reference/docs/시뮬레이션_결과.md (더미 36컬럼 시뮬레이션 1121). 판정이 아니라 "이 가구에 이 제도를 물어봐라" 안내.
	 * 건물 점수 · 후보 · 순위에는 쓰지 않는다. 기준 금액은 아래 상수 한 곳 (2026년 값, 확정 전에 고시문으로 다시 확인할 것)
	 */
	/** 지방세 체납 신호 기준 (원). 금액 상관없이 세면 14.8% 가구가 해당돼 30만원 이상만 */
	private static final long LOCAL_TAX_MIN = 300_000L;
	/** 기초연금 · 장애인연금 선정기준액 (소득인정액 월, 원) : 2026 단독 247만 · 부부 395.2만 (2025 = 228만 · 364.8만) */
	private static final long PENSION_SINGLE = 2_470_000L, PENSION_COUPLE = 3_952_000L;
	/** 근로장려금 총소득 기준 (연, 원) : 단독 2,200만 · 홑벌이 3,200만 · 맞벌이 4,400만 (2025년 소득분부터 맞벌이 3,800만 → 4,400만) */
	private static final long EITC_SINGLE = 22_000_000L, EITC_ONE = 32_000_000L, EITC_TWO = 44_000_000L;

	private static boolean y(String v) { return "Y".equals(v); }
	private static String won(long v) { return v >= 10_000 ? String.format("%,d만원", v / 10_000) : String.format("%,d원", v); }
	private static String day(String d) { return d != null && d.length() == 8 ? d.substring(0, 4) + "." + d.substring(4, 6) + "." + d.substring(6) : "-"; }

	private static void fillCrisis(ResidentTO r) {
		Double m = r.getMedIncRatio();
		boolean basic = y(r.getBasicLivingYn()), near = y(r.getNearPoorYn());

		// 소득 구간 : 칩이 아니라 글자 (중위 50% 이하가 40% 가구라 칩 의미가 없음)
		if (m == null) r.setIncomeBand("소득 자료 없음");
		else {
			String band = m <= 0.32 ? "32% 이하" : m <= 0.48 ? "32~48%" : m <= 0.75 ? "48~75%" : m <= 1.0 ? "75~100%" : "100% 초과";
			String st = m > 0.5 ? "" : basic ? " (기초수급)" : near ? " (차상위)" : " (기초수급 아님)";
			r.setIncomeBand("기준중위소득 " + band + st);
		}

		// 위기 신호 6개
		boolean nhis = y(r.getArrearsYn()), elec = y(r.getElecArrearsYn()), loss = r.getEiLossDay() != null, close = r.getBizCloseCnt() > 0;
		List<String> s = r.getSignals();
		if (nhis) s.add("건보료 체납");
		if (elec) s.add("전기요금 체납");
		if (r.getNatlTaxCnt() > 0) s.add("국세 체납");
		if (r.getLocalTaxMax() >= LOCAL_TAX_MIN) s.add("지방세 체납 30만원 이상");
		if (loss) s.add("최근 실직");
		if (close) s.add("최근 폐업");

		// 확인해 볼 제도 (규칙 8개)
		List<String> p = r.getPrograms();
		long recog = r.getRecogIncMonAmt() == null ? Long.MAX_VALUE : r.getRecogIncMonAmt();
		boolean couple = r.getHhType() != null && r.getHhType().contains("부부");
		if (m != null && m <= 0.48 && !basic && !s.isEmpty()) p.add("기초생활보장 신청 확인");
		if (m != null && m > 0.48 && m <= 0.50 && !basic && !near) p.add("차상위계층 신청 확인");
		if ((loss || close || elec || nhis) && m != null && m <= 0.75 && !basic) p.add("긴급복지 지원 확인");
		long tot = r.getWageSum() + r.getGiSum();
		long eitcMax = (r.getHhMbrCnt() == null || r.getHhMbrCnt() <= 1) ? EITC_SINGLE : r.getEarnerCnt() >= 2 ? EITC_TWO : EITC_ONE;
		if (tot > 0 && tot < eitcMax && !y(r.getEitcYn())) p.add("근로장려금 신청 안내");
		if (r.getOld65NoPensionCnt() > 0 && recog <= (couple ? PENSION_COUPLE : PENSION_SINGLE)) p.add("기초연금 신청 확인");
		if (r.getSevere18NoPensionCnt() > 0 && recog <= PENSION_SINGLE) p.add("장애인연금 신청 확인");
		if ((basic || near || r.getDsblCnt() > 0) && (r.getGasDcType() == null || r.getGasDcType().isBlank())) p.add("가스요금 감면 신청 안내");
		if (r.getLossNoUiCnt() > 0) p.add("실업급여 신청 확인");

		// 원래 값 5묶음 (줄을 펼치면 보임)
		Map<String, List<String>> d = r.getDetail();
		List<String> inc = new ArrayList<>();
		inc.add("기준중위소득 대비 " + (m == null ? "-" : Math.round(m * 100) + "%"));
		inc.add("소득인정액 월 " + (r.getRecogIncMonAmt() == null ? "-" : won(r.getRecogIncMonAmt())));
		if (r.getWageSum() > 0) inc.add("근로소득 총급여 " + won(r.getWageSum()));
		if (r.getGiSum() > 0) inc.add("종합소득 " + won(r.getGiSum()));
		d.put("소득", inc);
		List<String> sup = new ArrayList<>();
		if (basic) sup.add("기초생활수급");
		if (near) sup.add("차상위계층");
		if (r.getPensionCnt() > 0) sup.add("기초연금 " + r.getPensionCnt() + "명");
		if (r.getDsblPension() != null) sup.add(r.getDsblPension() + (r.getDsblPensionAmt() > 0 ? " 월 " + won(r.getDsblPensionAmt()) : ""));
		if (y(r.getEitcYn())) sup.add("근로장려금" + (r.getEitcAmt() != null && r.getEitcAmt() > 0 ? " " + won(r.getEitcAmt()) : ""));
		if (y(r.getCtcYn())) sup.add("자녀장려금" + (r.getCtcAmt() != null && r.getCtcAmt() > 0 ? " " + won(r.getCtcAmt()) : ""));
		if (r.getNpsType() != null) sup.add("국민연금 " + r.getNpsType() + (r.getNpsAmt() > 0 ? " 월 " + won(r.getNpsAmt()) : ""));
		if (r.getVetType() != null) sup.add("보훈 " + r.getVetType() + (r.getVetAmt() > 0 ? " 월 " + won(r.getVetAmt()) : ""));
		if (r.getUiCnt() > 0) sup.add("실업급여" + (r.getUiAmt() > 0 ? " 월 " + won(r.getUiAmt()) : ""));
		d.put("받는 지원", sup);
		List<String> arr = new ArrayList<>();
		if (nhis) arr.add("건보료 체납");
		if (elec) arr.add("전기요금 체납");
		if (r.getNatlTaxCnt() > 0) arr.add("국세 체납" + (r.getNatlTaxAmt() > 0 ? " " + won(r.getNatlTaxAmt()) : ""));
		if (r.getLocalTaxAmt() > 0) arr.add("지방세 체납 " + won(r.getLocalTaxAmt()));
		d.put("체납", arr);
		List<String> job = new ArrayList<>();
		if (loss) job.add("고용보험 상실 " + day(r.getEiLossDay()));
		if (close) job.add("폐업" + (r.getBizCloseInd() != null ? " (" + r.getBizCloseInd() + ")" : "") + (r.getBizCloseDay() != null ? " " + day(r.getBizCloseDay()) : ""));
		d.put("일자리 변화", job);
		List<String> qual = new ArrayList<>();
		if (r.getGasDcType() != null && !r.getGasDcType().isBlank()) qual.add("가스요금 감면 " + r.getGasDcType());
		if (r.getCopayCnt() > 0) qual.add("차상위 본인부담경감");
		if (r.getNhisQual() != null) qual.add("건강보험 " + r.getNhisQual());
		d.put("감면·자격", qual);
	}

	// 가구가 사는 건물 id (없으면 null). 구청 계정의 관할 확인용 (15단계 A-1)
	public String getResidentBldId(long residentId) {
		return dao.getResidentBldId(residentId);
	}

	// "정보 확인하기" : 동·호수만 (호수 없으면 안내 문구)
	public ResidentTO getResidentLocation(long residentId) {
		ResidentTO r = dao.getResident(residentId);
		if (r == null) return null;
		ResidentTO out = new ResidentTO();
		out.setResidentId(r.getResidentId());
		out.setResFlr(r.getResFlr());
		out.setDongNm(r.getDongNm());
		out.setHoNm(r.getHoNm() == null || r.getHoNm().isBlank() ? "호수 미확인 · 행복e음에서 확인" : r.getHoNm());
		return out;
	}

	/** Figma 02-2-1 : 성만 보이고 나머지는 ** (김다희 → 김**) */
	static String maskName(String name) {
		if (name == null || name.isBlank()) return "이름 미확인";
		return name.trim().charAt(0) + "**";
	}

	/** 880708 → 88**** */
	static String maskBirth(String birth) {
		if (birth == null || birth.length() < 2) return "";
		return birth.substring(0, 2) + "****";
	}

	/**
	 * 태그 + 가점 내역. 내역(priorityText)은 mapper-resident priorityExpr 와 같은 규칙 · 같은 숫자여야 한다 (12단계 툴팁) :
	 * 고위험고립 30 · 사회적고립 15 · 75세 이상 15 · 심한 장애 15 · 사각지대 15 · 건보료 체납 10 · 독박돌봄 10 · 지하·옥탑층 10 · 기초생활/차상위 5 · 기초연금 3
	 */
	private static void fillTags(ResidentTO r) {
		List<String> pt = new ArrayList<>();
		if ("고위험고립".equals(r.getRiskGrade())) pt.add("고위험고립 30");
		else if ("사회적고립".equals(r.getRiskGrade())) pt.add("사회적고립 15");
		if (r.getOld75Cnt() > 0) pt.add("75세 이상 15");
		if (r.getSevereCnt() > 0) pt.add("심한 장애 15");
		if ("Y".equals(r.getBlindSpotYn())) pt.add("사각지대 15");
		if ("Y".equals(r.getArrearsYn())) pt.add("건보료 체납 10");
		if ("Y".equals(r.getCareBurdenYn())) pt.add("독박돌봄 10");
		String fl = r.getResFlr() == null ? "" : r.getResFlr();
		if (fl.startsWith("지하")) pt.add("지하층 10");
		else if (fl.equals("옥탑층")) pt.add("옥탑층 10");
		if ("Y".equals(r.getBasicLivingYn())) pt.add("기초생활 5");
		else if ("Y".equals(r.getNearPoorYn())) pt.add("차상위 5");
		if (r.getPensionCnt() > 0) pt.add("기초연금 3");
		r.setPriorityText(pt.isEmpty() ? "가점 요인 없음" : String.join(" · ", pt));

		List<String> t = r.getTags();
		if ("고위험고립".equals(r.getRiskGrade()) || "사회적고립".equals(r.getRiskGrade())) t.add(r.getRiskGrade());
		if (r.getOld75Cnt() > 0) t.add("75세 이상");
		if (r.getSevereCnt() > 0) t.add("심한 장애");
		if ("Y".equals(r.getBlindSpotYn())) t.add("사각지대" + (r.getBlindSpotType() == null || r.getBlindSpotType().isBlank() ? "" : " · " + r.getBlindSpotType()));
		if ("Y".equals(r.getArrearsYn())) t.add("건보료 체납");
		if ("Y".equals(r.getCareBurdenYn())) t.add("독박돌봄");
		String flr = r.getResFlr() == null ? "" : r.getResFlr();
		if (flr.startsWith("지하")) t.add("지하 거주");
		else if (flr.equals("옥탑층")) t.add("옥탑 거주");
		/* 수급 확인용 (이미 복지 체계 안) : 취약 유형 칸에 점선 태그로 (5-1) */
		List<String> b = r.getBenefits();
		if ("Y".equals(r.getBasicLivingYn())) b.add("기초생활");
		else if ("Y".equals(r.getNearPoorYn())) b.add("차상위");
		if (r.getPensionCnt() > 0) b.add("기초연금");
	}
}
