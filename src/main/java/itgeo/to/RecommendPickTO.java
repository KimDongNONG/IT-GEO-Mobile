package itgeo.to;

import java.io.Serializable;

import lombok.Data;

/**
 * 추천된 건물 1동 (화면에 그대로 내려가는 한 줄).
 * 건물 정보는 DB 에서 조회한 값이고, 방문 순서 · 군집 · 우선순위 · 거리는 추천 서버(FastAPI)가 계산한 값이다.
 */
@Data
public class RecommendPickTO implements Serializable {
	private static final long serialVersionUID = 1L;

	private int visitOrder;           // 방문 순서 (1부터)
	private long factorId;
	private String bldId;
	private String title;
	private String addr;
	private String emdNm;
	private double lat;
	private double lng;

	private int score;                // 저장 당시 점수
	private String scoreBasis;        // 그 점수의 계산 기준
	private String outcome;           // 현재 방문 상태 코드
	private String outcomeLabel;      // 현재 방문 상태 글자 (기록이 없으면 "방문 전")
	private int absentCount;
	private String lastVisitedAt;

	private int clusterId;            // K-means 공간 군집 번호
	private int priorityRank;         // 후보 전체에서의 우선순위 (1 = 가장 먼저)
	private String pickStep;          // 추천 서버가 고른 단계 (C1 ~ C5)
	private String reason;            // 사용자가 읽는 추천 사유
	private String reasonDetail;      // 추천 서버가 돌려준 사유 원문 (거리 · 순위 숫자 포함)
	private double legKm;             // 앞 지점에서의 직선거리 (km)
}
