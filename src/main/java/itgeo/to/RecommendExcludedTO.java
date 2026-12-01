package itgeo.to;

import java.io.Serializable;

import lombok.Data;

/** 자동 추천에서 뺀 건물 중 담당자가 따로 확인해야 하는 건물 (방문 거부 · 조사 보류). */
@Data
public class RecommendExcludedTO implements Serializable {
	private static final long serialVersionUID = 1L;

	private String bldId;
	private String title;
	private String addr;
	private int score;
	private String outcome;
	private String outcomeLabel;
	private String lastVisitedAt;
}
