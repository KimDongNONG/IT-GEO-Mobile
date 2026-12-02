package itgeo.controller;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import jakarta.servlet.http.HttpSession;
import itgeo.service.MapService;
import itgeo.to.AnalysisCriteriaTO;
import itgeo.to.MemberTO;

// 메인(분석 지도) 페이지. 데이터는 MapRESTController 가 JSON 으로
@Controller
public class MapController {

	@Value("${app.naver.client-id}")
	String naverClientId;

	@Value("${app.vworld.api-key:}")
	String vworldKey;

	@Value("${app.analysis.score-min:80}")
	int scoreMin;

	@Autowired
	MapService mapService;

	// GET map.do
	@GetMapping("map.do")
	public String map(@RequestParam(value = "bldId", required = false) String bldId, HttpSession session, Model model) {
		// 2026-12-02 QA X-01 : 로그인 검사를 거치지 않은 요청이 와도 지도 화면을 열지 않는다
		if (session.getAttribute("loginMember") == null) return "redirect:/loginform.do";
		AnalysisCriteriaTO criteria = new AnalysisCriteriaTO();
		criteria.setScoreMin(scoreMin);

		/* 05 [지도에서 보기] : 그 건물 상세를 바로 연다. 구청 계정은 소속 구 건물만 (15단계 A-2) — 남의 구 · 없는 건물이면 열지 않고 안내만 */
		String openMsg = "";
		if (bldId != null && !bldId.isBlank()) {
			MemberTO m = (MemberTO) session.getAttribute("loginMember");
			String sgg = mapService.getBuildingSgg(bldId);
			if (sgg == null) { openMsg = "건물을 찾을 수 없습니다."; bldId = null; }
			else if (m != null && m.isGuUser() && !m.getSggCd().equals(sgg)) { openMsg = "관할 구역 밖 건물입니다."; bldId = null; }
		}
		model.addAttribute("openBldId", bldId == null ? "" : bldId);
		model.addAttribute("openMsg", openMsg);
		model.addAttribute("naverClientId", naverClientId);
		model.addAttribute("vworldKey", vworldKey);                            // 건물 3D (resources/vworld3d/bld3d-frame.html 이 부모 창에서 읽는다)
		model.addAttribute("criteria", criteria);                              // 왼쪽 패널 기본값 (동 목록은 api/map/dongs.do)
		return "map";
	}
}
