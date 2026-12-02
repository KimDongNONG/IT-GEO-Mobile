package itgeo.controller;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpSession;
import itgeo.common.BadRequestException;
import itgeo.service.FieldService;
import itgeo.service.RouteService;
import itgeo.service.ScheduleService;
import itgeo.to.MemberTO;
import itgeo.to.ScheduleEventTO;
import itgeo.to.WalkPathTO;

// 현장확인 JSON API (myabweb EmpRESTController 패턴)
@RestController
public class FieldRESTController {

	@Autowired
	FieldService fieldService;

	@Autowired
	RouteService routeService;

	@Autowired
	ScheduleService scheduleService;

	// POST api/field/walk.do?lngs=..&lats=..&mode=walk|transit|car (출발점부터 방문 순서대로) : 현장확인 동선 경로 (TMAP). appKey 는 서버에만
	@PostMapping(value = "api/field/walk.do", produces = "application/json;charset=UTF-8")
	public WalkPathTO walk(@RequestParam("lngs") double[] lngs, @RequestParam("lats") double[] lats,
			@RequestParam(value = "mode", defaultValue = "walk") String mode) {
		return routeService.walkPath(lngs, lats, mode);
	}

	// POST api/field/mode.do?listId&moveMode(walk|transit|car) : 03-2 소요시간 카드에서 이동수단 바꾸면 저장
	@PostMapping(value = "api/field/mode.do", produces = "application/json;charset=UTF-8")
	public Map<String, Object> mode(@RequestParam("listId") long listId, @RequestParam("moveMode") String moveMode, HttpSession session) {
		MemberTO m = (MemberTO) session.getAttribute("loginMember");
		boolean ok = fieldService.updateMoveMode(m.getUserId(), m.isGuUser() ? m.getSggCd() : null, listId, moveMode);
		Map<String, Object> out = new HashMap<>();
		out.put("ok", ok);
		out.put("moveMode", FieldService.moveModeOf(moveMode));
		return out;
	}

	// GET api/field/schedule.do?start&end : 현장확인 리스트 이번 주 달력 (풀캘린더가 보이는 범위를 붙여서 부름). 내 일정만
	// 현황관리 전용 계정(2026-12-01, 시청 demo) : 구청 demo 계정들의 일정을 보기만 한다. gu 를 주면 그 구만
	@GetMapping(value = "api/field/schedule.do", produces = "application/json;charset=UTF-8")
	public List<ScheduleEventTO> schedule(@RequestParam("start") String start, @RequestParam("end") String end,
			@RequestParam(value = "gu", required = false) String gu, HttpSession session) {
		MemberTO m = (MemberTO) session.getAttribute("loginMember");
		if (m.isOverviewUser()) return scheduleService.guEvents(itgeo.service.DashboardService.scopeGu(m, gu), m.getUserId(), start, end);
		return scheduleService.myEvents(m.getUserId(), start, end);
	}

	// POST api/field/schedule/add.do?surveyId&date(yyyy-MM-dd) : 리스트를 달력 날짜에 끌어다 놓음
	@PostMapping(value = "api/field/schedule/add.do", produces = "application/json;charset=UTF-8")
	public Map<String, Object> scheduleAdd(@RequestParam("surveyId") long surveyId, @RequestParam("date") String date, HttpSession session) {
		MemberTO m = (MemberTO) session.getAttribute("loginMember");
		return result(() -> { cityReadOnly(m); scheduleService.add(m.getUserId(), m.isGuUser() ? m.getSggCd() : null, surveyId, date); });
	}

	// POST api/field/schedule/move.do?scheduleId&date : 달력에서 일정을 다른 날로 끌어 옮김
	@PostMapping(value = "api/field/schedule/move.do", produces = "application/json;charset=UTF-8")
	public Map<String, Object> scheduleMove(@RequestParam("scheduleId") long scheduleId, @RequestParam("date") String date, HttpSession session) {
		MemberTO m = (MemberTO) session.getAttribute("loginMember");
		return result(() -> { cityReadOnly(m); scheduleService.move(m.getUserId(), scheduleId, date); });
	}

	// POST api/field/schedule/delete.do?scheduleId : 달력에서 × 로 뺌
	@PostMapping(value = "api/field/schedule/delete.do", produces = "application/json;charset=UTF-8")
	public Map<String, Object> scheduleDelete(@RequestParam("scheduleId") long scheduleId, HttpSession session) {
		MemberTO m = (MemberTO) session.getAttribute("loginMember");
		return result(() -> { cityReadOnly(m); scheduleService.delete(m.getUserId(), scheduleId); });
	}

	// 현황관리 전용 계정은 달력을 보기만 한다 (일정 넣기 · 옮기기 · 빼기는 구청 계정). LoginInterceptor 가 먼저 막고, 여기서 한 번 더 막는다
	private static void cityReadOnly(MemberTO m) {
		if (m.isOverviewUser()) throw new BadRequestException("현황관리 계정은 일정을 보기만 할 수 있습니다. 일정은 구청 계정에서 바꿉니다.");
	}

	// 달력 저장 응답 : 성공 {ok:true}, 막힘 {ok:false, msg:"이유"}
	private Map<String, Object> result(Runnable job) {
		Map<String, Object> out = new HashMap<>();
		try {
			job.run();
			out.put("ok", true);
		} catch (BadRequestException e) {
			out.put("ok", false);
			out.put("msg", e.getMessage());
		}
		return out;
	}
}
