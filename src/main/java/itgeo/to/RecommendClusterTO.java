package itgeo.to;

import java.io.Serializable;

import lombok.Data;

/** K-means 공간 군집 1개 (지도 표시용). */
@Data
public class RecommendClusterTO implements Serializable {
	private static final long serialVersionUID = 1L;

	private int clusterId;
	private int size;                 // 이 군집에 든 후보 건물 수
	private double centerLat;
	private double centerLng;
	private int pickedCount;          // 그중 이번에 추천된 건물 수
}
