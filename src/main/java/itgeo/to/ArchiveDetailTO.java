package itgeo.to;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnore;

import lombok.Data;

/**
 * 05 건물 확인 이력 (archivedetail.do) 한 화면 분량.
 * 상단 = 건물 + 내 보관함 저장분(factor) + 요약 숫자, 가운데 = 확인 기록 타임라인, 오른쪽 = 이관 · 분석 반영 · 인수인계
 */
@Data
public class ArchiveDetailTO {
	private BuildingTO building;                 // 건물 + 현재 기준 점수 (mapper-building.getBuilding)
	private List<ScoreItemTO> scoreItems;        // 사전 탐지 요인 (hit = 해당)
	private ResidentCountTO residents;
	private ArchiveTO factor;                    // 내 보관함의 이 건물 (저장 점수). 없으면 null
	private Long planId;                         // 내 현장확인 리스트에 담긴 plan (없으면 현장 체크 입력 불가)

	private List<RecordTO> records = new ArrayList<>();     // 최신순
	private List<TransferTO> transfers = new ArrayList<>();
	private List<MemoTO> memos = new ArrayList<>();

	// 요약
	private int checkCnt;            // 조사 기록 수 (방문 결과와 상관없음)
	private String outcome;          // 내 리스트 기준 이 건물의 현재 상태 코드 (mapper-status.outcome)
	private String lastCheckedAt;    // 최근 확인일
	private String lastUserNm;       // 담당자 (최근 방문자)
	private String lastRankNm;
	private int scoreAdj;            // 점수 보정 합
	private String transferDept;     // "주택과 점검 요청" (최근)

	/** 확인 완료인지. 조사 기록이 있어도 부재 · 거부 · 보류로 끝났으면 false */
	public boolean isCheckDone() { return itgeo.common.VisitOutcome.isDone(outcome); }
	/** 상단 배지 글자 ("확인 완료" · "부재 · 재방문 필요" …). 내 리스트에 남긴 기록이 없으면 "" */
	public String getOutcomeLabel() { return itgeo.common.VisitOutcome.labelOf(outcome); }

	/** AI 보고서 기간 : 현장조사이력 중 가장 오래된 날 yyyy-MM-dd (records 는 최근이 위), 기록이 없으면 "" */
	public String getReportFrom() {
		return records == null || records.isEmpty() ? "" : records.get(records.size() - 1).getVisitedAt().substring(0, 10);
	}
	/** AI 보고서 기간 : 가장 최근 날 */
	public String getReportTo() {
		return records == null || records.isEmpty() ? "" : records.get(0).getVisitedAt().substring(0, 10);
	}

	/** 저장 점수 (보관함에 없으면 현재 점수) */
	public int getSavedScore() {
		return factor != null && factor.getVulnerabilityScore() != null ? factor.getVulnerabilityScore() : building.getDisplayScore() != null ? building.getDisplayScore() : (int) Math.round(building.getScore());   // 모델 B = 환산 점수 버림 정수
	}
	public int getAdjustedScore() { return getSavedScore() + scoreAdj; }
	public String getAdjText() { return (scoreAdj >= 0 ? "+" : "") + scoreAdj; }

	// ================= 2026-12-01 전면 개편 (피그마 W05-N2) =================

	/** 현장 사진 전체 수 (상단 요약 · 오른쪽 사진 칸) */
	@JsonIgnore public int getPhotoCnt() {
		int n = 0;
		if (records != null) for (RecordTO r : records) n += r.getPhotos().size();
		return n;
	}

	/** 사전 탐지 요인 칩의 기준 기록 : 현장 체크가 있는 가장 최근 기록 (없으면 null) */
	@JsonIgnore public RecordTO getLastCheckRecord() {
		if (records != null) for (RecordTO r : records) if (r.getChecks() != null && !r.getChecks().isEmpty()) return r;
		return null;
	}

	/** 가장 최근 부서 전달 (없으면 null) */
	@JsonIgnore public TransferTO getLastTransfer() {
		return transfers == null || transfers.isEmpty() ? null : transfers.get(0);
	}

	/** 타임라인 (최근이 위) : 회신 대기 → 현장 확인 · 부서 전달 · 분석 저장을 시간순으로 섞고, 연도가 바뀌는 곳에 연도 줄 */
	@JsonIgnore public List<TimelineTO> getTimeline() {
		List<TimelineTO> items = new ArrayList<>();
		if (records != null) {
			int n = records.size(), cum = 0;
			for (int i = n - 1; i >= 0; i--) {               // 오래된 것부터 : 회차 · 보정 전후 점수
				RecordTO r = records.get(i);
				TimelineTO t = new TimelineTO(TimelineTO.VISIT, r.getVisitedAt());
				t.setRecord(r);
				t.setVisitNo(n - i);
				int adj = r.getScoreAdj() == null ? 0 : r.getScoreAdj();
				if (adj != 0) {
					t.setScoreBefore(getSavedScore() + cum);
					t.setScoreAfter(getSavedScore() + cum + adj);
				}
				cum += adj;
				items.add(t);
			}
		}
		if (transfers != null) for (TransferTO tr : transfers) {
			TimelineTO t = new TimelineTO(TimelineTO.SEND, tr.getCreatedAt());
			t.setTransfer(tr);
			t.setWithRecord(tr.getRecordId() != null);
			items.add(t);
		}
		if (factor != null && factor.getEvaluatedAt() != null) items.add(new TimelineTO(TimelineTO.SAVE, factor.getEvaluatedAt()));

		java.util.Map<String, Integer> order = java.util.Map.of(TimelineTO.SAVE, 0, TimelineTO.VISIT, 1, TimelineTO.SEND, 2);
		items.sort((a, b) -> {
			int c = String.valueOf(b.getAt()).compareTo(String.valueOf(a.getAt()));
			return c != 0 ? c : order.get(b.getKind()) - order.get(a.getKind());
		});

		List<TimelineTO> out = new ArrayList<>();
		TransferTO last = getLastTransfer();
		if (last != null && !"REPLIED".equals(last.getStatus())) {
			TimelineTO w = new TimelineTO(TimelineTO.WAIT, null);
			w.setTransfer(last);
			out.add(w);
		}
		int prevYear = java.time.LocalDate.now().getYear();
		for (TimelineTO t : items) {
			int y = t.getYearOf();
			if (y > 0 && y != prevYear) {
				TimelineTO yr = new TimelineTO(TimelineTO.YEAR, null);
				yr.setYear(y);
				out.add(yr);
				prevYear = y;
			}
			out.add(t);
		}
		return out;
	}

	/** 지금 상태 단계 막대 한 칸 : state = done / now / todo / opt (부서 전달 · 회신처럼 필수가 아닌 단계, 회색 점선 원) */
	@Data
	public static class StepTO {
		private final String label;
		private final String sub;
		private final String state;
	}

	/**
	 * 지금 상태 (배송조회형) : 분석 저장 → 현장 확인 → 부서 전달 → 회신. "지금" = 마지막으로 끝난 단계의 다음 칸
	 * 부서 전달 · 회신은 필수가 아니라서 아직 안 했으면 "지금"으로 강조하지 않고 opt (회색 점선 원)로 단계가 있다는 것만 보인다.
	 * 단, 부서에 이미 넘겼으면 회신은 실제로 기다리는 단계라 "지금"으로 둔다.
	 */
	@JsonIgnore public List<StepTO> getSteps() {
		TransferTO tr = getLastTransfer();
		boolean[] done = {
				factor != null,
				records != null && !records.isEmpty(),
				tr != null,
				tr != null && "REPLIED".equals(tr.getStatus())
		};
		int now = getNowStep();
		String dept = tr == null ? "부서" : tr.getDeptNm();
		String[] labels = { "분석 저장", "현장 확인", dept + " 전달", "회신" };
		String[] subs = {
				factor != null ? mmdd(factor.getEvaluatedAt()) : "보관함에 없음",
				done[1] ? mmddhhmm(lastCheckedAt) + " · " + records.size() + "회째" : "확인 전",
				done[2] ? mmddhhmm(tr.getCreatedAt()) : "필요할 때만",
				done[3] ? "완료" : done[2] ? "대기 중" : "넘긴 뒤"
		};
		List<StepTO> out = new ArrayList<>();
		for (int i = 0; i < 4; i++) {
			String state = done[i] ? "done"
					: i == 3 && done[2] ? "now"          // 넘겼으면 회신은 기다리는 중
					: i >= 2 ? "opt"                      // 부서 전달 · 회신 : 선택 단계
					: i == now ? "now" : "todo";
			out.add(new StepTO(labels[i], subs[i], state));
		}
		return out;
	}

	/** 지금 단계 번호 (0 ~ 3, 모두 끝났으면 4) */
	@JsonIgnore public int getNowStep() {
		TransferTO tr = getLastTransfer();
		if (tr != null) return "REPLIED".equals(tr.getStatus()) ? 4 : 3;
		if (records != null && !records.isEmpty()) return 2;
		return factor != null ? 1 : 0;
	}

	/** 지금 상태 제목 ("주택과 회신 대기 중") */
	@JsonIgnore public String getStatusTitle() {
		TransferTO tr = getLastTransfer();
		switch (getNowStep()) {
			case 4: return tr.getDeptNm() + " 회신 완료";
			case 3: return tr.getDeptNm() + " 회신 대기 중";
			case 2: return isCheckDone() || getOutcomeLabel().isEmpty() ? "현장 확인 완료" : getOutcomeLabel();
			default: return "현장 확인 전";
		}
	}

	/** 지금 상태 설명 ("11-04 11:00 점검 요청을 보냈어요 · 김구로 주무관") */
	@JsonIgnore public String getStatusSub() {
		TransferTO tr = getLastTransfer();
		switch (getNowStep()) {
			case 4: return mmddhhmm(tr.getCreatedAt()) + " " + tr.getReqType() + " · " + tr.getUserNm() + " · 회신을 받았어요";
			case 3: return mmddhhmm(tr.getCreatedAt()) + " " + tr.getReqType() + "을 보냈어요 · " + tr.getUserNm();
			case 2: return "최근 확인 " + mmddhhmm(lastCheckedAt) + (lastUserNm == null ? "" : " · " + lastUserNm + (lastRankNm == null ? "" : " " + lastRankNm));
			case 1: return mmdd(factor.getEvaluatedAt()) + " \"" + factor.getTitle() + "\"에 저장했어요";
			default: return "보관함에 없는 건물이에요";
		}
	}

	private static String mmdd(String s) {
		return s != null && s.length() >= 10 ? s.substring(5, 10) : (s == null ? "" : s);
	}

	private static String mmddhhmm(String s) {
		return s != null && s.length() >= 16 ? s.substring(5, 16) : mmdd(s);
	}

	/** 사전 탐지 요인 라벨 ("지하층 · 침수 · 노후") */
	public String getDetectedText() {
		StringBuilder sb = new StringBuilder();
		if (scoreItems != null) for (ScoreItemTO it : scoreItems) if (it.isHit()) { if (sb.length() > 0) sb.append(" · "); sb.append(it.getLabel()); }
		return sb.toString();
	}
}
