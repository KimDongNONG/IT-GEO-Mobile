package itgeo.interceptor;

import org.springframework.web.servlet.HandlerInterceptor;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

public class LoginInterceptor implements HandlerInterceptor {

	@Override
	public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
			throws Exception {
		//session에서 loginMember를 가져온다. 있으면 true 리턴 없으면 loginform으로 redirect
		HttpSession session = request.getSession();
		Object loginMember = session.getAttribute("loginMember");
		// [테스트 환경] 계정 정보(비밀번호 칸 포함)가 통째로 콘솔 로그에 찍히던 줄을 뺐다. 실제 반영 여부는 보고서 06 참고
		if(loginMember != null) {
			request.setAttribute("scoreModelB", itgeo.to.AnalysisCriteriaTO.modelBConfig());   // JSP 공통 : 점수 모델 B 면 true (저장 점수 산식 표시 등)
			return true;
		}
		// JSON API(api/...do, 모바일 앱 포함)는 로그인 화면으로 보내지 않고 401 + {ok:false}
		if (request.getRequestURI().contains("/api/")) {
			response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
			response.setContentType("application/json;charset=UTF-8");
			response.getWriter().write("{\"ok\":false,\"login\":false,\"msg\":\"로그인이 필요합니다.\"}");
			return false;
		}
		String contextPath = request.getContextPath();
		response.sendRedirect(contextPath + "/loginform.do");
		return false;

	}
}
