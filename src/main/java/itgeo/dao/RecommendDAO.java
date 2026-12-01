package itgeo.dao;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.ibatis.session.SqlSession;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import itgeo.to.RecommendCandidateTO;

// RecommendService 에서만 부른다. 메서드명 = mapper-recommend.xml 의 id. 읽기만 한다 (INSERT · UPDATE 없음)
@Component
public class RecommendDAO {

	@Autowired
	SqlSession session;

	/**
	 * 내 보관함 건물 (한 동에 한 줄).
	 * @param scenarioKeys 후보로 볼 "저장할 때의 시나리오" 목록 (RecommendScenario.getSavedScenarioKeys)
	 * @param targetDate   추천 기준일 yyyy-MM-dd (다른 리스트에서 이 날짜 이후 방문을 기다리는 건물인지 볼 때 쓴다)
	 */
	public List<RecommendCandidateTO> getArchivedBuildings(long userId, String gu, List<String> scenarioKeys, String targetDate) {
		Map<String, Object> p = new HashMap<>();
		p.put("userId", userId);
		p.put("gu", gu);
		p.put("scenarioKeys", scenarioKeys);
		p.put("targetDate", targetDate);
		return session.selectList("mapper-recommend.getArchivedBuildings", p);
	}

	/** 이 구의 내 보관함 건물 수 (시나리오 구분 없이) */
	public int countArchivedBuildings(long userId, String gu) {
		Map<String, Object> p = new HashMap<>();
		p.put("userId", userId);
		p.put("gu", gu);
		return session.selectOne("mapper-recommend.countArchivedBuildings", p);
	}
}
