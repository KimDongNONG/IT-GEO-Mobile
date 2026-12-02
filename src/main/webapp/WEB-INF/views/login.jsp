<%@ page language="java" contentType="text/html; charset=UTF-8" pageEncoding="UTF-8"%>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<%--
  로그인 · 전체화면 (2026-12-01) : 피그마 "로그인 개편 · 전체화면" (L01 ~ L15).
  동네 장면(js/login.js 의 canvas)을 화면 전체에 깔고, 가운데에 유리 창을 띄운다.
   - 로그인 전 : 로그인 창. 배경을 누르면 거의 투명, 창 위에 0.65초 머물거나 입력칸을 누르면 불투명.
   - 로그인 후 : 메뉴 v3. 로고 + 큰 [취약시설 찾기] + 아래 4칸(방문 리스트 · 업무 캘린더 · 보관함 · 대시보드).
                소속 · 로그아웃(서울시청 계정은 데이터 업데이트도)은 화면 아래 시간 막대 위.
   - 창 색은 하늘 색을 따라간다 : 밝은 하늘 = 밝은 유리, 어두운 하늘 = 남색 유리 (body[data-tone], login.js).
  라이트/다크 테마와 상관없는 화면이라 공통 head.jspf(테마 · common.css)를 쓰지 않는다.
  POST login.do (LoginController) : 실패하면 msg · loginId 를 다시 보여 준다. 성공하면 loginform.do 로 돌아와 메뉴가 보인다.
--%>
<c:set var="ctx" value="${pageContext.request.contextPath}"/>
<c:set var="me" value="${sessionScope.loginMember}"/>
<!doctype html>
<html lang="ko"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>${empty me ? '로그인' : '바로 가기'} | ITGEO</title>
<%@ include file="include/favicon.jspf" %>
<link rel="stylesheet" href="https://fonts.googleapis.com/css2?family=Noto+Sans+KR:wght@400;500;700&family=IBM+Plex+Mono:wght@500&display=swap">
<link rel="stylesheet" href="${ctx}/resources/css/login.css">
</head>
<body class="${empty me ? 'is-login' : 'is-menu'}" data-tone="light">
<div class="app">
  <section class="scene" id="scene" aria-label="시간 흐름에 따라 바뀌는 동네 장면">
    <canvas id="cv"></canvas>
    <div class="cap">
      <h1 id="headline">지도 위에서 찾고,<br>현장에서 확인합니다</h1>
      <p class="sys">공간정보 기반 주거환경 취약요인 분석 및 가구 현장조사 지원 시스템</p>
    </div>
    <button class="replay" id="replay" type="button">인트로 다시 보기</button>
    <div class="hud" id="hud">
      <div class="clock" id="clock">14:20<small>오후</small></div>
      <input id="time" type="range" min="0" max="24" step="0.0833" aria-label="시간 이동">
      <button class="chip" id="play" type="button" aria-pressed="false">▶ 하루 흐름</button>
      <div class="chips" role="group" aria-label="날씨">
        <span class="wx" id="wx">기상청 연동 · 시연용</span>
        <button class="chip" data-w="clear" aria-pressed="true" type="button">맑음</button>
        <button class="chip" data-w="cloud" aria-pressed="false" type="button">흐림</button>
        <button class="chip" data-w="rain" aria-pressed="false" type="button">비</button>
        <button class="chip" data-w="snow" aria-pressed="false" type="button">눈</button>
      </div>
      <div class="hint">
        <span>장면을 좌우로 끌면 시간이 흐릅니다. 배경을 누르면 ${empty me ? '로그인 창이' : '메뉴가'} 옅어지고, 창 위에 잠시 머물면 다시 또렷해집니다.</span>
        <span class="foot">본 서비스는 내부 분석 지원용 시스템입니다.</span>
      </div>
    </div>
  </section>

  <div class="stage">
  <c:choose>
    <c:when test="${empty me}">
      <%-- 로그인 창 (L01 ~ L03, L05 ~ L07) --%>
      <div class="dlg login-dlg" id="dlg" role="dialog" aria-labelledby="loginTitle">
        <img class="logo logo-light" src="${ctx}/resources/img/itgeo-logo-light.png" alt="IT-GEO">
        <img class="logo logo-dark" src="${ctx}/resources/img/itgeo-logo-dark.png" alt="IT-GEO">
        <h2 id="loginTitle">로그인</h2>
        <p class="desc">사원번호와 비밀번호를 입력해 주세요.</p>
        <form id="login" action="${ctx}/login.do" method="post" novalidate>
          <c:if test="${not empty msg}"><p class="srv-msg" role="alert"><c:out value="${msg}"/></p></c:if>
          <label class="f" for="loginId">사원번호 (아이디)</label>
          <input class="input" id="loginId" name="loginId" value="<c:out value='${loginId}'/>" placeholder="아이디 입력" autocomplete="username">
          <div class="msg" id="idMsg"></div>
          <label class="f f2" for="pw">비밀번호</label>
          <input class="input" id="pw" name="pw" type="password" placeholder="비밀번호 입력" autocomplete="current-password">
          <div class="msg" id="pwMsg"></div>
          <div class="row">
            <label class="chk"><input type="checkbox" id="saveId">사원번호 저장</label>
            <a href="#" onclick="return false">비밀번호 찾기</a>
          </div>
          <button class="btn" id="go" type="submit">로그인</button>
        </form>
        <ul class="notice">
          <li>비밀번호 5회 연속 오류 시 계정 잠금 → 본인 인증 후 해제</li>
          <li>30분 동안 입력이 없으면 자동 로그아웃</li>
        </ul>
      </div>
    </c:when>
    <c:otherwise>
      <%-- 로그인 후 바로 가기 = 메뉴 v3 (L12 ~ L15) --%>
      <nav class="dlg menu-dlg" id="dlg" aria-label="바로 가기">
        <img class="logo logo-light" src="${ctx}/resources/img/itgeo-logo-light.png" alt="IT-GEO">
        <img class="logo logo-dark" src="${ctx}/resources/img/itgeo-logo-dark.png" alt="IT-GEO">
        <a class="go-map" id="goMap" href="${ctx}/map.do">
          <img src="${ctx}/resources/img/login/menu-map.svg" width="58" height="58" alt="">
          <span>취약시설 찾기</span>
        </a>
        <div class="tiles">
          <a class="tile" href="${ctx}/fieldlist.do">
            <img class="ic-light" src="${ctx}/resources/img/login/menu-list-light.svg" width="30" height="30" alt="">
            <img class="ic-dark" src="${ctx}/resources/img/login/menu-list-dark.svg" width="30" height="30" alt="">
            <span>방문 리스트</span></a>
          <a class="tile" href="${ctx}/calendar.do">
            <img class="ic-light" src="${ctx}/resources/img/login/menu-calendar-light.svg" width="30" height="30" alt="">
            <img class="ic-dark" src="${ctx}/resources/img/login/menu-calendar-dark.svg" width="30" height="30" alt="">
            <span>업무 캘린더</span></a>
          <a class="tile" href="${ctx}/archive.do">
            <img class="ic-light" src="${ctx}/resources/img/login/menu-archive-light.svg" width="30" height="30" alt="">
            <img class="ic-dark" src="${ctx}/resources/img/login/menu-archive-dark.svg" width="30" height="30" alt="">
            <span>보관함</span></a>
          <a class="tile" href="${ctx}/dashboard.do">
            <img class="ic-light" src="${ctx}/resources/img/login/menu-dashboard-light.svg" width="30" height="30" alt="">
            <img class="ic-dark" src="${ctx}/resources/img/login/menu-dashboard-dark.svg" width="30" height="30" alt="">
            <span>대시보드</span></a>
        </div>
      </nav>
      <div class="me">
        <span class="who"><c:out value="${me.deptNm}"/> · <c:out value="${me.userNm}"/></span>
        <%-- 데이터 업데이트 : 서울시청 계정만 (dataupdate.do 는 들어오자마자 업데이트 모달을 연다) --%>
        <c:if test="${not me.guUser}">
          <a class="pill" href="${ctx}/dataupdate.do"><img src="${ctx}/resources/img/login/menu-update.svg" width="13" height="13" alt="">데이터 업데이트</a>
        </c:if>
        <a class="pill" href="${ctx}/logout.do">로그아웃</a>
      </div>
    </c:otherwise>
  </c:choose>
  </div>
</div>

<script src="${ctx}/resources/js/login.js"></script>
</body></html>
