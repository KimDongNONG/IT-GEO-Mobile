package itgeo.common;

import java.util.List;

/**
 * 시연용 demo 계정의 역할 (2026-12-01). 새 표 · 새 컬럼 없이 로그인 ID 로 구분한다.
 *   - 시청 demo(OVERVIEW_LOGIN) = 현황관리 전용 : 아래 구청 demo 계정들의 현장조사 기록을 모아서 보기만 한다
 *   - 구청 demo(SOURCE_LOGINS)  = 현장조사 : 보통 구청 계정과 권한 · 화면이 같다
 * 다른 계정(admin · guro · yang · ydp · guro2 …)의 권한과 화면은 이 구분과 상관없이 그대로다.
 */
public final class DemoRole {

	/** 현황관리 전용 계정 (MemberTO.isOverviewUser) */
	public static final String OVERVIEW_LOGIN = "demo";

	/** 현황관리 계정이 모아서 보는 계정. 이 세 계정의 기록만 집계한다 (다른 구청 계정 기록은 넣지 않는다) */
	public static final List<String> SOURCE_LOGINS = List.of("demo_guro", "demo_yang", "demo_ydp");

	private DemoRole() {
	}
}
