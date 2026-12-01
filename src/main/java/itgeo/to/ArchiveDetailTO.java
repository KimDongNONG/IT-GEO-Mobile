package itgeo.to;

import java.util.ArrayList;
import java.util.List;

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

	/** 사전 탐지 요인 라벨 ("지하층 · 침수 · 노후") */
	public String getDetectedText() {
		StringBuilder sb = new StringBuilder();
		if (scoreItems != null) for (ScoreItemTO it : scoreItems) if (it.isHit()) { if (sb.length() > 0) sb.append(" · "); sb.append(it.getLabel()); }
		return sb.toString();
	}
}
