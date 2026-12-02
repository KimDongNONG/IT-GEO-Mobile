package itgeo.to;

import lombok.Data;

/**
 * AI 현장 확인보고서 "주변 건물" 한 줄 (2026-12-02). 대상 건물에서 반경 100m 안 건물, 가까운 순.
 * mapper-building.getNearbyList 가 채운다. 개인 정보 없음 (건물 대장 값만)
 */
@Data
public class NearbyTO {
	private String bldId;
	private String bldNm;
	private String useNm;
	private String addr;
	private int dist;          // 대상 건물까지 거리 (m, 반올림)
}
