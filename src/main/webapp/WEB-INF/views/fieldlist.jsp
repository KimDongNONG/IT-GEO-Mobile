<%@ page language="java" contentType="text/html; charset=UTF-8" pageEncoding="UTF-8"%>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<%@ taglib prefix="fn" uri="jakarta.tags.functions" %>
<c:set var="pageTitle" value="방문 리스트"/>
<c:set var="pageCss" value="pages"/>
<c:set var="activeMenu" value="field"/>
<c:set var="ctx" value="${pageContext.request.contextPath}"/>
<!DOCTYPE html>
<html lang="ko">
<%@ include file="/WEB-INF/views/include/head.jspf" %>
<body>
<%@ include file="/WEB-INF/views/include/header.jspf" %>
<%-- 이 화면 전용 스타일 --%>
<link rel="stylesheet" href="${ctx}/resources/css/fieldlist.css">

<%--
  현장 확인 리스트 + 현장 확인 상세(예전 fielddetail.jsp)를 한 화면에.
  왼쪽 = 리스트 카드 (||| · 상태 점 · 이름 · 건물 수 · 상태 · ⌄). ⌄ 를 누르면 그 리스트의 건물이 펼쳐지고 오른쪽 지도에 동선이 그려진다.
  오른쪽 = 큰 지도 + 경로 · 소요시간 카드 (이동수단을 바꾸면 api/field/mode.do 로 저장, TMAP 경로는 api/field/walk.do).
  화면 두 가지 (가운데 동그라미 버튼으로 바꾼다, 마지막 선택은 브라우저에 기억) :
    리스트 크게 (.list-wide)      = 넓은 리스트(구분 · 취약 요인 · 취약 가구까지) + 작은 지도(약도) + 지도 아래 경로 카드
    지도 크게   (기본, .map-wide) = 좁은 리스트 + 큰 지도 + 지도 위에 뜬 경로 카드
  이 화면은 저장된 리스트만 보여 준다. 새로 만드는 일(추천받기 · 직접 고르기)은 [+ 새 현장확인 리스트] 의 만들기 화면에서 한다.
--%>
<%-- .fx-page : 헤더 아래 남은 높이에 딱 맞춤 (페이지 스크롤 없음, 리스트 칸 안에서만 스크롤). fieldlist.css --%>
<div class="page fx-page">
  <div class="page-head"><h1>방문 리스트</h1></div>
  <c:if test="${not empty msg}"><div class="flash"><c:out value="${msg}"/></div></c:if>
  <%-- 추천 리스트를 저장하고 넘어왔을 때의 안내 (아래 스크립트가 채운다) --%>
  <div class="flash" id="flSavedFlash" role="status" hidden></div>

  <div class="page-head fl-search-row" style="margin-bottom:0">
    <div class="tabs" style="margin-bottom:0;border:0">
      <a href="${ctx}/fieldlist.do?tab=doing" class="${tab == 'doing' ? 'active' : ''}">진행중 <b>${doingCnt}</b></a>
      <a href="${ctx}/fieldlist.do?tab=done" class="${tab == 'done' ? 'active' : ''}">완료됨 <b>${doneCnt}</b></a>
    </div>
    <div class="right">
      <form method="get" action="${ctx}/fieldlist.do" class="search-wrap">
        <input type="hidden" name="tab" value="${tab}">
        <input class="field" name="q" value="<c:out value='${q}'/>" placeholder="리스트 이름 검색">
        <button type="submit" title="검색">⌕</button>
      </form>
      <a class="btn btn-primary" href="${ctx}/fieldedit.do?listId=0">+ 새 방문 리스트</a>
    </div>
  </div>
  <div class="fl-divider" style="border-bottom:1px solid var(--line);margin:0 0 16px"></div>

  <div class="fx-split map-wide" id="fxSplit">
    <%-- ===== 왼쪽 : 리스트 카드 ===== --%>
    <%-- 제목 줄 · 카드 목록(이 칸 안에서만 스크롤) · 맨 아래 [+] 상자. 카드는 하나씩 떨어진 상자 + 왼쪽 상태 색 띠 --%>
    <div class="fx-side">
      <div class="fx-box-head">
        <h3>내 방문 리스트 <b class="fx-cnt">${fn:length(list)}</b></h3>
        <small>리스트를 펼치면 오른쪽 지도에 동선과 소요시간이 나옵니다.</small>
      </div>

      <div class="fx-list">
        <c:forEach var="f" items="${list}">
          <c:set var="st" value="${f.stage}"/>
          <div class="fx-card st-${st}" data-id="${f.surveyId}" data-sgg="${empty f.items ? f.sggCd : f.items[0].sggCd}"
               data-mode="${empty f.moveMode ? 'walk' : fn:toLowerCase(f.moveMode)}" data-title="<c:out value='${f.title}'/>">
            <div class="fx-row">
              
              <div class="tx">
                <b><c:out value="${f.title}"/></b>
                <small>${f.itemCnt}개 건물 · ${f.doneCnt}개 완료<c:if test="${not empty f.emdNm}"> · <c:out value="${f.guName}"/> <c:out value="${f.emdNm}"/></c:if></small>
              </div>
              <span class="fx-badge st-${st}">${st == 'todo' ? '조사 전' : (st == 'done' ? '확인 완료' : '조사 중')}</span>
              <button type="button" class="fx-caret" title="건물 펼치기" aria-label="건물 펼치기"></button>
            </div>

            <div class="fx-body">
              <div class="fx-cap"><c:out value="${f.title}"/> · 건물 ${f.itemCnt}곳 · 방문 순서</div>
              <%-- 방문일 : 업무 캘린더에 넣은 날짜가 있으면 아래 스크립트가 채운다 (api/field/schedule.do) --%>
              <div class="fx-cap fx-date" hidden></div>
              <c:forEach var="it" items="${f.items}" varStatus="s">
                <div class="fx-item" data-lat="${it.lat}" data-lng="${it.lng}" data-km="${it.legKm}"
                     data-order="${it.visitOrder == null ? s.index + 1 : it.visitOrder}" data-checked="${it.checked}" data-title="<c:out value='${it.title}'/>">
                  <span class="num ${it.checked ? 'done' : ''}">${it.checked ? '✓' : (it.visitOrder == null ? s.index + 1 : it.visitOrder)}</span>
                  <div class="ti">
                    <a href="${ctx}/archivedetail.do?bldId=${it.bldId}" title="건물 확인 이력"><c:out value="${it.title}"/></a>
                    <span class="addr"><c:out value="${it.addr}"/></span>
                    <span class="leg"><span class="leg-from">${s.first ? '출발지에서 ' : '이전 지점에서 '}</span><span class="leg-min">${it.legMin}</span>분 <span class="leg-km">(${it.legKm}km)</span></span>
                  </div>
                  <span class="bd"><span class="badge scen scen-${it.scenKey}" title="<c:out value='${it.scenTitle}'/>"><c:out value="${it.scenLabel}"/></span></span>
                  <span class="fac"><c:out value="${empty it.factorText ? '해당 요인 없음' : it.factorText}"/><small> · 취약 가구 ${it.vulnHhCnt}</small></span>
                  <div class="sc"><b>${it.score}</b></div>   <%-- 2026-11-30 다예 : "취약도" · "B 환산" · "기존" 글자 뺌 (점수 숫자만) --%>
                  <div class="ck">
                    <c:choose>
                      <c:when test="${it.checked}"><span class="badge done"><c:out value="${it.outcomeLabel}"/></span></c:when>
                      <c:otherwise>
                        <%-- 부재 · 거부 · 보류로 끝난 건물 : 결과를 보여 주고, 다시 가서 확인하면 누를 수 있게 버튼은 남긴다 --%>
                        <c:if test="${not empty it.outcomeLabel}"><span class="badge doing"><c:out value="${it.outcomeLabel}"/></span></c:if>
                        <%-- 이 버튼은 누르는 즉시 방문 결과를 면담(MET)으로 저장한다 (fieldcheck.do). 그래서 이름을 하는 일대로 쓰고, 저장 전에 한 번 묻는다 --%>
                        <form method="post" action="${ctx}/fieldcheck.do" class="fx-check" data-title="<c:out value='${it.title}'/>">
                          <input type="hidden" name="planId" value="${it.planId}"><input type="hidden" name="listId" value="${f.surveyId}">
                          <button type="submit" class="btn btn-line btn-sm" title="이 건물을 면담한 것으로 기록합니다 (확인 완료)">면담 완료</button>
                        </form>
                      </c:otherwise>
                    </c:choose>
                  </div>
                </div>
              </c:forEach>
              <c:if test="${empty f.items}"><div class="fx-empty">담긴 건물이 없습니다. "편집"에서 보관함 건물을 담으세요.</div></c:if>
              <div class="fx-foot">
                <a class="btn btn-line btn-sm" href="${ctx}/fieldedit.do?listId=${f.surveyId}">편집</a>
                <c:choose>
                  <c:when test="${f.visitedCnt > 0}"><button type="button" class="btn btn-line btn-sm fx-del" disabled title="현장 확인 기록이 있는 리스트는 건물 확인 이력을 지키기 위해 삭제할 수 없습니다">리스트 삭제</button></c:when>
                  <c:otherwise><button type="button" class="btn btn-line btn-sm fx-del" data-id="${f.surveyId}" data-title="<c:out value='${f.title}'/>">리스트 삭제</button></c:otherwise>
                </c:choose>
              </div>
            </div>

          </div>
        </c:forEach>

        <c:if test="${empty list}"><div class="fx-empty">${tab == 'done' ? '완료된 리스트가 없습니다.' : '진행 중인 리스트가 없습니다.'}</div></c:if>
      </div>

      <%-- 새 리스트 만들기 (제목 줄 버튼과 같은 일. 리스트 칸 맨 아래에 붙어 있다) --%>
      <%-- .fx-add-size = 리스트 카드 머리와 같은 두 줄(이름 · 건물 수)을 안 보이게 넣어 상자 높이를 카드와 똑같이 맞춘다 --%>
      <a class="fx-add" href="${ctx}/fieldedit.do?listId=0" title="새 방문 리스트"><span class="fx-add-size" aria-hidden="true"><b>&nbsp;</b><small>&nbsp;</small></span><span class="fx-add-ico">+</span></a>
    </div>

    <%-- ===== 가운데 : 리스트 크게 ↔ 지도 크게 ===== --%>
    <div class="fx-toggle-col">
      <button type="button" class="fx-toggle" id="fxToggle" title="리스트 크게 보기" aria-label="리스트 크게 보기"><i></i></button>
      <small class="fx-toggle-tx" id="fxToggleTx">리스트 크게</small>
    </div>

    <%-- ===== 오른쪽 : 지도 + 경로 · 소요시간 카드 (펼친 리스트 기준) ===== --%>
    <div class="fx-mapcol">
    <div class="fd-map fx-map" id="fxMap">
      <div class="nmap" id="map"></div>
      <div class="map-ctrl"><button type="button" id="zoomIn" title="확대">+</button><button type="button" id="zoomOut" title="축소">−</button></div>
      <div class="fx-map-empty" id="fxMapEmpty" style="display:none"></div>
    </div>
      <div class="card route-card" id="routeCard">
        <div class="card-head"><h3>경로 · 소요시간</h3><small id="rtCap">리스트를 펼쳐 주세요</small></div>
        <%@ include file="/WEB-INF/views/include/mode-icons.jspf" %>
        <div class="route-modes" id="routeModes">
          <div data-mode="walk" title="도보 4km/h">${icoWalk}도보<b><span>-</span><small>분</small><em class="rt-est" hidden>추정</em></b></div>
          <div data-mode="transit" title="대중교통 15km/h">${icoTransit}대중교통<b><span>-</span><small>분</small><em class="rt-est" hidden>추정</em></b></div>
          <div data-mode="car" title="자동차 20km/h">${icoCar}자동차<b><span>-</span><small>분</small><em class="rt-est" hidden>추정</em></b></div>
        </div>
        <div class="route-stats">
          <div>이동 거리<b id="rtKm">-</b></div>
          <div>현장 확인 예상<b id="rtCheck">-</b></div>
          <div>총 소요<b id="rtTotal">-</b></div>
          <div>출발 → 예상 종료<b id="rtEnd">-</b></div>

        </div>
      </div>
    </div>
  </div>
</div>

<form id="flDeleteForm" method="post" action="${ctx}/fielddelete.do" style="display:none"><input type="hidden" name="listId" id="flDeleteId"><input type="hidden" name="tab" value="${tab}"></form>

<script>
  window.navermap_authFailure = function () { document.getElementById('map').innerHTML = '<div class="map-error"><b>네이버 지도 인증 실패</b></div>'; };
  window.FX_OPEN = '<c:out value="${openId}"/>';   /* fieldlist.do?open=리스트ID : 처음 펼칠 리스트 */
  window.FX_GU = '<c:out value="${sessionScope.loginMember.sggCd}"/>';   /* 담당 구 (서울시청 = 빈 값) : 펼친 리스트가 없을 때 지도 가운데 */
</script>
<script src="https://oapi.map.naver.com/openapi/v3/maps.js?ncpKeyId=<c:out value='${naverClientId}'/>"></script>
<script src="${ctx}/resources/js/common.js"></script>
<script src="${ctx}/resources/js/field-map.js"></script>
<script>
  $(function () {
    var FM = window.FieldMap, MODE_NM = { walk: '도보', transit: '대중교통', car: '자동차' };
    var CHECK_MIN = 20, START_MIN = 9 * 60 + 30;    /* 건물당 현장 확인 20분 · 09:30 출발 (예전 상세와 같은 값) */
    function pad(n) { return (n < 10 ? '0' : '') + n; }
    function tt(min) { return min >= 60 ? Math.floor(min / 60) + '시간 ' + (min % 60) + '분' : min + '분'; }
    function endText(total) { var e = START_MIN + total; return '09:30 → ' + pad(Math.floor(e / 60) % 24) + ':' + pad(e % 60); }
    function startOf(sgg) { return FM.GU_OFFICE[sgg] || FM.GU_OFFICE['11530']; }

    /* 첫 건물 줄의 "출발지에서" → "구로구청에서" */
    $('.fx-card').each(function () { $(this).find('.fx-item').first().find('.leg-from').text(startOf(String($(this).data('sgg'))).name + '에서 '); });

    /* ---------- 지도 ---------- */
    var map = null;
    /* 처음 가운데 = 담당 구 구청 (서울시청 계정은 첫 리스트의 구, 그것도 없으면 구로구청) */
    var home = startOf(window.FX_GU || String($('.fx-card').first().data('sgg') || ''));
    if (window.naver && naver.maps && naver.maps.Map) {
      map = new naver.maps.Map('map', { center: new naver.maps.LatLng(home.lat, home.lng), zoom: 14, zoomControl: false, mapDataControl: false, scaleControl: false });
      $('#zoomIn').on('click', function () { if (map) map.setZoom(map.getZoom() + 1, true); });
      $('#zoomOut').on('click', function () { if (map) map.setZoom(map.getZoom() - 1, true); });
      var prevFail = window.navermap_authFailure;
      window.navermap_authFailure = function () { map = null; if (prevFail) prevFail(); };
    }
    var $info = $('<div class="map-float tc walk-info"></div>').appendTo('#fxMap').hide();
    var drawn = [], dash = null, routeLine = null, seq = 0, cur = null, lastBounds = null, lastPts = [], lastAll = [];

    /* ---------- 리스트 크게 ↔ 지도 크게 ---------- */
    var VIEW_KEY = 'itgeo.fxView', $split = $('#fxSplit');
    function mapWide() { return $split.hasClass('map-wide'); }
    /* 지도 크게 : 경로 카드가 지도 오른쪽 위에 떠 있어서 그만큼 비우고 맞춘다 */
    function fitRoute() {
      if (!map || !lastBounds) return;
      syncSize();                                          /* 맞추기 전에 지금 칸 크기를 먼저 알려 준다 */
      var wide = mapWide() || !lastPts.length;
      /* 지도 크게 : 출발지 포함 전체 동선 (오른쪽은 경로 카드 자리) / 약도 : 출발지(구청)는 빼고 담긴 건물만 (동 단위로 크게) */
      fitTo(wide ? lastAll : lastPts, wide ? { top: 60, right: 400, bottom: 40, left: 40 } : { top: 50, right: 36, bottom: 36, left: 36 });
    }

    /* 점들이 지도 칸(#fxMap) 안에 다 들어오는 줌 · 가운데를 직접 계산해서 한 번에 넣는다 (애니메이션 없음).
       네이버 fitBounds 는 움직이는 도중에 다른 리스트를 누르거나 크기가 바뀌면 엉뚱한 곳에 멈출 수 있어서 쓰지 않는다.
       계산 = 웹 메르카토르 (256px 타일, 네이버 지도 v3 기본 지도와 같은 줌 단계) */
    function merc(ll) { var s = Math.sin(ll.lat() * Math.PI / 180); return { x: (ll.lng() + 180) / 360, y: 0.5 - Math.log((1 + s) / (1 - s)) / (4 * Math.PI) }; }
    function unmerc(x, y) { var n = Math.PI - 2 * Math.PI * y; return new naver.maps.LatLng(180 / Math.PI * Math.atan(0.5 * (Math.exp(n) - Math.exp(-n))), x * 360 - 180); }
    function fitTo(pts, pad) {
      if (!pts || !pts.length) return;
      var box = document.getElementById('fxMap');
      var aw = Math.max(80, box.clientWidth - pad.left - pad.right), ah = Math.max(80, box.clientHeight - pad.top - pad.bottom);
      var x0 = Infinity, x1 = -Infinity, y0 = Infinity, y1 = -Infinity;
      pts.forEach(function (ll) { var m = merc(ll); x0 = Math.min(x0, m.x); x1 = Math.max(x1, m.x); y0 = Math.min(y0, m.y); y1 = Math.max(y1, m.y); });
      var MAX_Z = 17, z = MAX_Z;
      var kx = x1 > x0 ? aw / ((x1 - x0) * 256) : Infinity, ky = y1 > y0 ? ah / ((y1 - y0) * 256) : Infinity;
      if (isFinite(Math.min(kx, ky))) z = Math.min(MAX_Z, Math.floor(Math.log(Math.min(kx, ky)) / Math.LN2));
      z = Math.max(8, z);
      var scale = 256 * Math.pow(2, z);
      /* 여백이 한쪽만 크면(경로 카드 자리) 그만큼 가운데를 옮겨서 점들이 남은 자리 가운데에 오게 */
      var cx = (x0 + x1) / 2 + (pad.right - pad.left) / 2 / scale, cy = (y0 + y1) / 2 + (pad.bottom - pad.top) / 2 / scale;
      map.setZoom(z, false);
      map.setCenter(unmerc(cx, cy));
    }
    /* 지도 칸 크기를 네이버 지도에 다시 알려 준다 (칸이 커지는 동안 매 프레임 · 끝나면 경로 맞춤) */
    function syncSize() {
      if (!map) return;
      /* 크기는 바깥 칸(#fxMap)에서 잰다. 네이버 지도는 setSize 때 #map 에 px 크기를 직접 박아 넣어서,
         #map 을 재면 지도 크게(넓을 때) 크기가 그대로 남아 약도에서 지도 가운데가 칸 밖으로 밀리고 건물이 잘렸다 */
      var box = document.getElementById('fxMap'), el = document.getElementById('map');
      var w = box.clientWidth, h = box.clientHeight;
      if (!w || !h) return;
      el.style.width = w + 'px'; el.style.height = h + 'px';
      map.setSize(new naver.maps.Size(w, h));
    }
    /* 리스트 크게 : 지도 높이 = 오른쪽 칸 높이 − 경로 카드 높이 − 간격. 경로 카드 높이(+ 간격)를 재서 --fx-rc-h 로 넘긴다 (fieldlist.css .fx-map · .fx-toggle-col).
       지도 크게 · 좁은 화면에서는 쓰지 않으므로 재지 않는다 (경로 카드가 지도 위에 떠 있거나 아래로 쌓임) */
    function measureRc() {
      if (narrowMq.matches || mapWide()) return;
      var rc = document.getElementById('routeCard');
      $split[0].style.setProperty('--fx-rc-h', (rc.offsetHeight ? rc.offsetHeight + GAP : 0) + 'px');
    }
    function resizeMap() { measureRc(); syncSize(); fitRoute(); }
    /* 지도 칸 크기가 바뀌면(버튼 · 창 크기 · 스크롤바 등 무엇 때문이든) 바로 네이버 지도에 알려 준다 */
    if (map && window.ResizeObserver) new ResizeObserver(function () { syncSize(); }).observe(document.getElementById('fxMap'));

    /* 칸 너비를 px 로 정해 준다. fr(남는 칸) ↔ px 는 브라우저가 중간값을 못 만들어서 뚝 끊기기 때문에
       둘 다 px 로 바꿔야 grid-template-columns 가 부드럽게 움직인다. 숫자는 fieldlist.css 와 같게 */
    var GAP = 12, TOG = 56, SIDE = 440, MINI = 520, ANIM_MS = 420, FADE_MS = 140;
    var narrowMq = window.matchMedia('(max-width: 1100px)');
    function applyCols(wide) {
      var W = $split[0].clientWidth;
      if (narrowMq.matches || !W) { $split[0].style.gridTemplateColumns = ''; return; }
      var c = wide ? [SIDE, W - TOG - SIDE - GAP * 2] : [W - TOG - MINI - GAP * 2, MINI];
      $split[0].style.gridTemplateColumns = c[0] + 'px ' + TOG + 'px ' + c[1] + 'px';
    }
    function setView(wide, save) {
      $split.toggleClass('map-wide', wide).toggleClass('list-wide', !wide);
      var label = wide ? '리스트 크게' : '지도 크게';
      $('#fxToggle').attr({ title: label + ' 보기', 'aria-label': label + ' 보기' });
      $('#fxToggleTx').text(label);
      if (save) { try { localStorage.setItem(VIEW_KEY, wide ? 'map' : 'list'); } catch (e) {} }
    }
    /* 칸이 움직이는 동안 지도도 같이 따라 커지게 (안 그러면 늘어난 자리가 회색으로 비었다가 끝에 한 번에 찬다) */
    function follow(ms, done) {
      var t0 = null;
      (function step(ts) {
        if (t0 === null) t0 = ts;
        syncSize();
        if (ts - t0 < ms) requestAnimationFrame(step); else done();
      })(performance.now());
    }
    var busy = false;
    $('#fxToggle').on('click', function () {
      if (busy) return;
      busy = true;
      var wide = !mapWide();
      applyCols(!wide);                                   /* 출발 값도 px 로 고정 */
      $split.addClass('fx-anim');                         /* ① 경로 카드 · 요인 칸 살짝 사라짐 */
      setTimeout(function () {
        setView(wide, true);                              /* ② 칸 · 지도 높이가 부드럽게 바뀜 */
        measureRc();                                      /*    리스트 크게로 갈 때 지도 높이 목표값(경로 카드 자리)을 먼저 정해 둔다 */
        applyCols(wide);
        follow(ANIM_MS, function () {
          resizeMap();                                    /* ③ 경로 다시 맞추고 */
          $split.removeClass('fx-anim');                  /*    경로 카드 다시 나타남 */
          busy = false;
        });
      }, FADE_MS);
    });
    var resizeTimer = null;
    $(window).on('resize', function () {
      $split.addClass('fx-noanim'); applyCols(mapWide());   /* 창 크기 바꿀 때는 애니메이션 없이 */
      clearTimeout(resizeTimer);
      resizeTimer = setTimeout(function () { $split.removeClass('fx-noanim'); resizeMap(); }, 200);
    });
    var savedView = null;
    try { savedView = localStorage.getItem(VIEW_KEY); } catch (e) {}
    $split.addClass('fx-noanim');                         /* 처음 그릴 때는 애니메이션 없이 */
    var startWide = savedView !== 'list';                 /* 처음 들어오면 지도 크게. 직접 리스트 크게로 바꾼 적이 있을 때만 리스트 크게 */
    setView(startWide, false);
    applyCols(startWide);
    setTimeout(function () { $split.removeClass('fx-noanim'); }, 50);
    measureRc();                                          /* 지도가 없어도(인증 실패) 칸 높이 · 가운데 버튼 위치는 맞춘다 */
    if (map) resizeMap();

    function clearMap() {
      drawn.forEach(function (m) { m.setMap(null); }); drawn = [];
      if (dash) { dash.setMap(null); dash = null; }
      if (routeLine) { routeLine.setMap(null); routeLine = null; }
      $info.hide();
    }

    /* 카드 하나 → { id, $card, start, items[], km, checkMin, mode } */
    function readCard($c) {
      var items = $c.find('.fx-item').map(function () {
        var $i = $(this);
        return { lat: Number($i.data('lat')), lng: Number($i.data('lng')), km: Number($i.data('km')) || 0, order: $i.data('order'),
                 checked: String($i.data('checked')) === 'true', title: String($i.data('title')) };
      }).get().filter(function (p) { return !isNaN(p.lat) && !isNaN(p.lng); });
      var km = Math.round(items.reduce(function (s, p) { return s + p.km; }, 0) * 10) / 10;
      return { id: String($c.data('id')), $card: $c, title: String($c.data('title')), start: startOf(String($c.data('sgg'))),
               items: items, km: km, checkMin: items.length * CHECK_MIN, mode: String($c.data('mode') || 'walk') };
    }

    /* 직선거리 추정으로 카드 숫자 채우기 (TMAP 이 오기 전 · 못 받았을 때) */
    function applyStraight() {
      if (!cur) return;
      $('#routeModes > div').removeClass('on').each(function () {
        var m = $(this).data('mode');
        $(this).toggleClass('on', m === cur.mode).find('b > span').text(FM.minutes(cur.km, m));
      });
      $('#routeModes .rt-est').prop('hidden', false);          /* 세 칸 모두 직선거리 추정 (2026-12-02 QA X-14) */
      var total = FM.minutes(cur.km, cur.mode) + cur.checkMin;
      $('#rtCap').text(cur.start.name + ' 출발 · ' + cur.items.length + '곳 · 직선거리 추정');
      $('#rtKm').text(cur.km + 'km');
      $('#rtCheck').html(cur.checkMin + '분 <small>(' + cur.items.length + '동 × ' + CHECK_MIN + '분)</small>');
      $('#rtTotal').text(tt(total));
      $('#rtEnd').text(endText(total));
      cur.$card.find('.leg-min').each(function () { var k = Number($(this).closest('.fx-item').data('km')) || 0; $(this).text(k > 0 ? Math.max(1, FM.minutes(k, cur.mode)) : 0); });   /* 가까워도 0분 대신 1분 */
      cur.$card.find('.leg-km').each(function () { $(this).text('(' + $(this).closest('.fx-item').data('km') + 'km)'); });
    }

    /* TMAP 응답으로 카드 숫자 교체. legs[i] = 출발→1, 1→2 … = i 번째 건물 줄 */
    function applyRoute(r) {
      var move = Math.max(1, Math.round(r.totalTime / 60)), total = move + cur.checkMin;
      $('#rtKm').text((r.totalDistance / 1000).toFixed(1) + 'km');
      $('#rtTotal').text(tt(total));
      $('#rtEnd').text(endText(total));
      $('#routeModes > div.on b > span').text(move);
      $('#routeModes > div.on .rt-est').prop('hidden', true);  /* 고른 수단만 TMAP 실제 값. 나머지 두 칸은 '추정' 표시 그대로 */
      cur.$card.find('.fx-item').each(function (i) {
        var leg = (r.legs || [])[i]; if (!leg) return;
        $(this).find('.leg-min').text(Math.max(1, Math.round(leg.time / 60)));
        $(this).find('.leg-km').text('(' + (leg.distance / 1000).toFixed(1) + 'km' + (leg.straight ? ' · 직선' : '') + ')');
      });
      $('#rtCap').text(cur.start.name + ' 출발 · ' + cur.items.length + '곳 · TMAP ' + (MODE_NM[r.mode] || '도보') + ' 경로');
    }

    function loadRoute() {
      if (!map || !cur || !cur.items.length) return;
      var my = ++seq, c = cur;
      var pts = [c.start].concat(c.items).map(function (p) { return { lat: p.lat, lng: p.lng }; });
      $info.text('경로 찾는 중…').show();
      FM.walkPath(pts, c.mode).done(function (r) {
        if (my !== seq || !map) return;
        if (dash) dash.setMap(null);
        if (routeLine) routeLine.setMap(null);
        routeLine = FM.drawWalk(map, r, 5);
        $info.html(FM.walkText(r));
        applyRoute(r);
      }).fail(function (msg) {
        if (my !== seq) return;
        if (routeLine) { routeLine.setMap(null); routeLine = null; }
        if (dash) dash.setMap(map);
        applyStraight();
        if (msg) $info.text(msg + ' (직선으로 표시)'); else $info.hide();
      });
    }

    /* 리스트 하나를 오른쪽 지도 · 경로 카드에 보여 주기 */
    function show($c) {
      cur = readCard($c);
      $('#routeCard').show();
      if (!cur.items.length) {
        $('#fxMapEmpty').text('"' + cur.title + '" 에 담긴 건물이 없습니다.').show();
      } else $('#fxMapEmpty').hide();
      applyStraight();
      measureRc();                             /* 경로 카드가 다시 보이거나 안내 줄이 바뀌면 지도 높이도 맞춘다 */
      if (!map) return;
      seq++;                                   /* 앞 리스트의 늦은 TMAP 응답은 버린다 */
      clearMap();
      if (!cur.items.length) { lastBounds = null; lastPts = []; lastAll = []; map.setCenter(new naver.maps.LatLng(cur.start.lat, cur.start.lng)); return; }
      var path = [new naver.maps.LatLng(cur.start.lat, cur.start.lng)];
      drawn.push(new naver.maps.Marker({ position: path[0], map: map, zIndex: 90, title: '출발 · ' + cur.start.name,
        icon: { content: '<div class="mk-inv start-pin">출발</div>', anchor: new naver.maps.Point(16, 16) } }));
      cur.items.forEach(function (it, i) {
        var ll = new naver.maps.LatLng(it.lat, it.lng);
        drawn.push(new naver.maps.Marker({ position: ll, map: map, zIndex: 100 + i, title: it.title,
          icon: { content: '<div class="mk-inv num-pin' + (it.checked ? ' done' : '') + '">' + (it.checked ? '✓' : it.order) + '</div>', anchor: new naver.maps.Point(14, 14) } }));
        path.push(ll);
      });
      dash = new naver.maps.Polyline({ map: map, path: path, strokeColor: '#4a8fe0', strokeWeight: 4, strokeStyle: 'shortdash', strokeOpacity: 0.95, zIndex: 50 });
      var b = new naver.maps.LatLngBounds(path[0], path[0]);
      path.forEach(function (p) { b.extend(p); });
      lastBounds = b;
      lastPts = path.slice(1);                           /* 건물만 (0번 = 출발지) */
      lastAll = path.slice();                            /* 출발지 + 건물 */
      fitRoute();
      loadRoute();
    }

    /* 이동수단 바꾸기 : 펼친 리스트에 저장 + 다시 계산 */
    $('#routeModes').on('click', '> div', function () {
      var mode = $(this).data('mode');
      if (!cur || mode === cur.mode) return;
      var c = cur;
      Common.api('POST', 'api/field/mode.do', { listId: c.id, moveMode: mode }).done(function (res) {
        if (!res || !res.ok) { Common.toast('이동수단을 저장하지 못했습니다.'); return; }
        c.mode = mode; c.$card.attr('data-mode', mode).data('mode', mode);
        if (c !== cur) return;
        applyStraight();
        loadRoute();
        mapToast(MODE_NM[mode] + ' 기준으로 저장했습니다.');
      });
    });
    /* 지도 위 가운데에 뜨는 알림 (2026-12-01) : 공통 토스트(#app-toast)를 지도 윗변 아래 10px 로 옮겨 띄운다.
       화면 아래 가운데에 뜨면 지도 아래로 옮긴 TMAP 안내 줄과 겹치므로. 사라진 뒤에는 원래 자리(공통)로 되돌린다 */
    var mapToastT = null;
    function mapToast(msg) {
      var r = document.getElementById('fxMap').getBoundingClientRect();
      var $el = $('#app-toast');
      if (!$el.length) $el = $('<div id="app-toast" class="toast" role="status"></div>').appendTo('body');
      $el.addClass('on-map').css({ top: r.top + 10, left: r.left + r.width / 2 });
      Common.toast(msg);
      clearTimeout(mapToastT);
      mapToastT = setTimeout(function () { $el.removeClass('on-map').css({ top: '', left: '' }); }, 3000);
    }

    /* 카드 머리를 누르면 펼침 (하나만). 펼친 리스트가 지도에 나온다. 링크 · 버튼은 제외, ⌄ 는 포함 */
    $('.fx-row').on('click', function (e) {
      if ($(e.target).closest('a, button:not(.fx-caret)').length) return;
      var $c = $(this).closest('.fx-card'), open = !$c.hasClass('open');
      $('.fx-card').not($c).removeClass('open');
      $c.toggleClass('open', open);
      if (open) show($c);
    });

    /* 리스트 삭제 */
    $('.fx-del[data-id]').on('click', function () {
      /* 대상 상자 아래 줄 = 카드 머리의 "N개 건물 · N개 완료 · 구 동" → "건물 N개 · N개 완료 · 구 동" */
      var id = $(this).data('id'), sub = $.trim($(this).closest('.fx-card').find('.fx-row .tx small').first().text()).replace(/^(\d+)개 건물/, '건물 $1개');
      Common.dialog({
        title: '리스트를 삭제할까요?',
        html: Common.dlgTarget(String($(this).data('title')), sub, '담긴 건물은 보관함에 그대로 남습니다.'),
        okText: '삭제'
      }).done(function (ok) {
        if (!ok) return;
        $('#flDeleteId').val(id);
        $('#flDeleteForm').trigger('submit');
      });
    });

    /* [면담 완료] : 누르면 바로 방문 결과가 면담으로 저장되므로 저장 전에 한 번 묻는다 (저장 처리 자체는 예전 그대로 fieldcheck.do) */
    $('.fx-check').on('submit', function (e) {
      var form = this;
      if ($(form).data('confirmed')) return;
      e.preventDefault();
      Common.dialog({
        title: '면담 완료로 기록할까요?',
        html: '<b>' + Common.esc($(form).data('title')) + '</b><br>방문 결과가 <b>면담</b>으로 바로 저장되고, 이 건물은 확인 완료가 됩니다.<br>'
          + '<small>부재 · 거부 · 기타 결과는 건물 이름을 눌러 [현장 확인 결과 입력]에서 기록합니다.</small>',
        okText: '면담 완료로 기록'
      }).done(function (ok) {
        if (!ok) return;
        $(form).data('confirmed', true);
        form.submit();
      });
    });

    /* 방문일 : 업무 캘린더에 넣은 날짜를 펼친 리스트에 보여 준다 (달력이 쓰는 일정 API 를 읽기만 한다).
       일정 API 는 한 번에 두 달까지만 주므로, 지난 두 달과 앞으로 두 달을 나눠 읽는다. 그 밖의 날짜에 잡힌 일정은 여기에 나오지 않는다 */
    var DOW = ['일', '월', '화', '수', '목', '금', '토'], SCHEDULE_SPAN_DAYS = 60;
    function dayLabel(text) {
      var m = /^(\d{4})-(\d{2})-(\d{2})/.exec(text || '');
      if (!m) return '';
      var d = new Date(Number(m[1]), Number(m[2]) - 1, Number(m[3]));
      return (d.getMonth() + 1) + '월 ' + d.getDate() + '일 (' + DOW[d.getDay()] + ')';
    }
    function ymd(d) { return d.getFullYear() + '-' + pad(d.getMonth() + 1) + '-' + pad(d.getDate()); }
    function daysFromToday(n) { var d = new Date(); d.setDate(d.getDate() + n); return d; }
    function readSchedule(fromDay, toDay) {
      return $.getJSON(Common.url('api/field/schedule.do'), { start: ymd(daysFromToday(fromDay)), end: ymd(daysFromToday(toDay)) });
    }
    function showVisitDates() {
      if (!$('.fx-card').length) return;
      var daysBySurvey = {};
      function collect(events) {
        (events || []).forEach(function (ev) {
          var days = daysBySurvey[ev.surveyId] = daysBySurvey[ev.surveyId] || [];
          if (days.indexOf(ev.start) < 0) days.push(ev.start);
        });
      }
      function render() {
        $('.fx-card').each(function () {
          var days = (daysBySurvey[String($(this).data('id'))] || []).sort();
          if (!days.length) return;
          $(this).find('.fx-date').text('방문일 ' + days.map(dayLabel).join(', ') + ' · 업무 캘린더에 등록됨').prop('hidden', false);
        });
      }
      readSchedule(-SCHEDULE_SPAN_DAYS, 0).done(collect).always(function () {
        readSchedule(0, SCHEDULE_SPAN_DAYS).done(collect).always(render);
      });
    }
    showVisitDates();

    /* 추천 리스트를 저장하고 넘어온 직후 : 실제로 만들어진 리스트 이름으로 안내한다 (field-recommend.js 가 남긴 표시를 한 번 읽고 지운다) */
    (function showSavedFlash() {
      var saved = null;
      try {
        saved = JSON.parse(sessionStorage.getItem('itgeo.fieldlist.saved') || 'null');
        sessionStorage.removeItem('itgeo.fieldlist.saved');
      } catch (error) { saved = null; }
      if (!saved || String(saved.surveyId) !== String(window.FX_OPEN)) return;
      var $card = $('.fx-card[data-id="' + saved.surveyId + '"]');
      if (!$card.length) return;
      /* 방금 저장한 리스트는 맨 위에 둔다. 서버 정렬(최근 수정 순)로도 보통 맨 위지만, 수정 시각이 지금보다 뒤인 리스트가 있으면 그 아래로 가기 때문이다 */
      var $top = $('.fx-card').first();
      if ($top[0] !== $card[0]) $card.insertBefore($top);
      var name = '「' + String($card.data('title')) + '」';
      $('#flSavedFlash').text(saved.already
        ? '이미 저장한 추천입니다. ' + name + ' 리스트를 열었습니다.'
        : name + ' 리스트를 저장했습니다. ' + saved.dateLabel + ' 업무 캘린더에도 넣었습니다.').prop('hidden', false);
    })();

    /* 처음 : ?open= 의 리스트(저장하고 넘어왔을 때)만 펼친다. 없으면 전부 닫힌 채로 두고 지도는 담당 구 가운데 + 안내 */
    var $first = window.FX_OPEN ? $('.fx-card[data-id="' + window.FX_OPEN + '"]') : $();
    if ($first.length) { $first.addClass('open'); show($first); $first[0].scrollIntoView({ block: 'nearest' }); }
    else if ($('.fx-card').length) { $('#fxMapEmpty').text('왼쪽에서 리스트를 펼치면 동선과 소요시간이 나옵니다.').show(); }
    else { $('#routeCard').hide(); measureRc(); $('#fxMapEmpty').text('방문 리스트가 없습니다. [+ 새 방문 리스트] 로 만들어 보세요.').show(); }
  });
</script>
</body>
</html>
 
