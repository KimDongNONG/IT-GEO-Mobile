<%@ page language="java" contentType="text/html; charset=UTF-8" pageEncoding="UTF-8"%>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:set var="pageTitle" value="업무 캘린더"/>
<c:set var="pageCss" value="pages"/>

<c:set var="activeMenu" value="calendar"/>
<c:set var="ctx" value="${pageContext.request.contextPath}"/>
<!DOCTYPE html>
<html lang="ko">
<%@ include file="/WEB-INF/views/include/head.jspf" %>
<body>
<%@ include file="/WEB-INF/views/include/header.jspf" %>

<%-- 달력 공용 스타일 (현장 확인 리스트 달력과 같은 파일) + 이 페이지 전용 workcal.css --%>
<link rel="stylesheet" href="${ctx}/resources/css/pages_calendar.css">
<link rel="stylesheet" href="${ctx}/resources/css/workcal.css">

<%-- 한 화면에 딱 맞게 (revision112721 2-9) : 헤더 아래 남은 높이 = 제목 줄 + 본문(.wc-grid 가 나머지 전부). 너무 작은 창에서만 스크롤 --%>
<div class="page page-scroll wc-page${readOnly ? ' wc-ro' : ''}">
  <%-- 현황관리 계정(demo) = 현황관리 (2026-12-01) : 구청 계정들의 일정 · 리스트를 보기만 한다. 전체 / 구 하나 (calendar.do?gu=) --%>
  <c:if test="${readOnly}">
    <div class="gu-scope">
      <b class="gs-title">3개 구 일정</b>
      <a class="gs-chip${empty pickedGu ? ' on' : ''}" href="${ctx}/calendar.do">전체</a>
      <c:forEach var="g" items="${guCodes}">
        <a class="gs-chip${pickedGu == g ? ' on' : ''}" href="${ctx}/calendar.do?gu=${g}">${g == '11530' ? '구로구' : g == '11470' ? '양천구' : '영등포구'}</a>
      </c:forEach>
      <span class="gs-note">구청 계정이 잡은 방문 일정입니다 (보기 전용)</span>
    </div>
  </c:if>
  <%-- 제목 줄 : 업무 캘린더 · ‹ 2026년 11월 › · 오늘 ········ 범례 · 이번 달 리스트 n개 --%>
  <div class="wc-head">
    <h1>업무 캘린더</h1>
    <button type="button" class="wc-nav" id="wcPrev" title="이전 달">‹</button>
    <b class="wc-title" id="wcTitle"></b>
    <button type="button" class="wc-nav" id="wcNext" title="다음 달">›</button>
    <button type="button" class="btn btn-line btn-sm" id="wcToday">오늘</button>
    <div class="wc-legend">
      <span><i class="st-todo"></i>조사 전</span>
      <span><i class="st-doing"></i>조사 중</span>
      <span><i class="st-done"></i>확인 완료</span>
      <em>이번 달 리스트 <b id="wcCount">0</b>개</em>
    </div>
  </div>

  <div class="wc-grid">
    <%-- 왼쪽 : 한 달 달력. 날짜 칸을 누르면 칸 가운데 + 가 뜨고, + 를 누르면 오른쪽 아래가 체크 목록으로 바뀌어 고른 리스트를 그 날짜에 넣는다.
         일정 막대는 끌어서 다른 날로 옮기고, 막대의 × 로 뺀다 --%>
    <div id="wcCalendar" class="fl-calendar wc-calendar"></div>

    <div class="wc-side-col" id="wcSideCol">
      <%-- 오른쪽 위 : 고른 날짜의 방문 리스트. 리스트를 누르면 그 안의 건물이 펼쳐진다. 넘치면 아래 페이지 번호로 넘긴다 --%>
      <aside class="wc-side wc-day" id="wcDayBox">
        <div class="wc-side-head"><h3 id="wcDay"></h3><small id="wcDaySub"></small></div>
        <div class="wc-body" id="wcLists"></div>
        <div class="wc-pager" id="wcDayPager"></div>
      </aside>

      <%-- 오른쪽 아래 : 내 현장 확인 리스트 전부 (진행중 → 완료). 칸 높이만큼만 보이고 나머지는 페이지 번호로 넘긴다. 건물은 접혀 있다.
           날짜 칸의 + 를 누르면 같은 자리가 체크 목록(.picking)으로 바뀌고 맨 아래에 "N개 선택 · [취소] [저장]" --%>
      <aside class="wc-side wc-all" id="wcAllBox">
        <div class="wc-side-head">
          <h3 class="wc-normal">${readOnly ? '구청 방문 리스트' : '내 방문 리스트'} <b class="wc-all-cnt" id="wcAllCnt">0</b></h3>
          <small class="wc-normal">${readOnly ? '구청 계정이 만든 방문 리스트입니다. 리스트를 눌러 건물을 펼쳐 보세요.' : '달력 날짜를 누르고 가운데 + 를 눌러 일정에 넣습니다. 리스트를 눌러 건물을 펼쳐 보세요.'}</small>
          <h3 class="wc-picking" id="wcPickTitle"></h3>
          <small class="wc-picking">넣을 리스트를 체크하세요. 흐리게 체크된 것은 이미 그 날짜에 들어 있는 리스트입니다.</small>
        </div>
        <div class="wc-body" id="wcAll"></div>
        <div class="wc-pager" id="wcAllPager"></div>
        <div class="wc-pick-foot" id="wcPickFoot">
          <span class="n"><b id="wcPickN">0</b>개 선택</span>
          <button type="button" class="btn btn-line btn-sm" id="wcPickCancel">취소</button>
          <button type="button" class="btn btn-primary btn-sm" id="wcPickSave"></button>
        </div>
      </aside>
    </div>
  </div>
</div>

<%-- 리스트 정보 (이름 · 건물 수 · 완료 수 · 건물들). 화면에는 안 보이고 스크립트가 읽는다 --%>
<div id="wcData" style="display:none">
  <c:forEach var="f" items="${lists}">
    <div class="d-list" data-id="${f.surveyId}" data-gu="${f.guName}" data-title="<c:out value='${f.title}'/>" data-item-cnt="${f.itemCnt}" data-done-cnt="${f.doneCnt}" data-stage="${f.stage}">
      <c:forEach var="it" items="${f.items}">
        <i data-title="<c:out value='${it.title}'/>" data-addr="<c:out value='${it.addr}'/>" data-score="${it.score}" data-checked="${it.checked}" data-outcome-label="<c:out value='${it.outcomeLabel}'/>" data-order="${it.visitOrder}"></i>
      </c:forEach>
    </div>
  </c:forEach>
</div>

<script src="https://cdn.jsdelivr.net/npm/fullcalendar@6.1.15/index.global.min.js"></script>
<script src="https://cdn.jsdelivr.net/npm/@fullcalendar/core@6.1.15/locales/ko.global.min.js"></script>
<script src="${ctx}/resources/js/common.js"></script>
<script>
  $(function () {
    /* ---------- 리스트 정보 읽기 : LISTS[surveyId] = {id, title, itemCnt, doneCnt, status, items[]}, ORDER = 화면 순서 ---------- */
    var RO = ${readOnly ? 'true' : 'false'};   /* 현황관리 계정(demo) : 구청 일정을 보기만 (넣기 · 옮기기 · 빼기 없음) */
    var LISTS = {}, ORDER = [];
    $('#wcData .d-list').each(function () {
      var $l = $(this), id = String($l.data('id')), item = Number($l.data('itemCnt')) || 0, done = Number($l.data('doneCnt')) || 0;
      LISTS[id] = {
        id: id, title: String($l.data('title')), gu: String($l.data('gu') || ''), itemCnt: item, doneCnt: done,
        status: String($l.data('stage') || 'todo'),          /* 조사 전 · 조사 중 · 확인 완료 : 서버(FieldListTO.getStage)가 정한 값 */
        items: $l.find('i').map(function () {
          var $i = $(this);
          return { title: String($i.data('title')), addr: String($i.data('addr') || ''), score: $i.data('score'), checked: String($i.data('checked')) === 'true',
                   outcomeLabel: String($i.data('outcomeLabel') || '') };   /* 방문 결과 글자 (서버가 정함). 기록이 없으면 '' */
        }).get()
      };
      ORDER.push(id);
    });
    var ST_NAME = { todo: '조사 전', doing: '조사 중', done: '확인 완료' };
    var WEEK = ['일', '월', '화', '수', '목', '금', '토'];
    function ymd(d) { return d.getFullYear() + '-' + ('0' + (d.getMonth() + 1)).slice(-2) + '-' + ('0' + d.getDate()).slice(-2); }
    function listOf(ev) { return LISTS[String(ev.extendedProps.surveyId)] || { title: ev.title, itemCnt: 0, doneCnt: 0, status: 'todo', items: [] }; }
    function failMsg(xhr, def) { return (xhr && xhr.responseJSON && xhr.responseJSON.msg) || def; }

    var selDate = ymd(new Date());
    var armed = false;  /* 날짜 칸을 한 번 눌렀나 : 누른 칸만 파란 테두리 + 옅은 파랑 + 가운데 + (처음 들어왔을 땐 오늘 일정만 오른쪽에) */
    var pick = null;    /* + 를 눌러 체크 목록으로 바뀐 상태 : { date: 'yyyy-mm-dd', sel: {surveyId: true}, saving } . 평소 = null */
    var openDay = {};   /* 오른쪽 위 : 펼친 일정 (scheduleId) */
    var openAll = {};   /* 오른쪽 아래 : 펼친 리스트 (surveyId) */
    var page = { day: 1, all: 1 };   /* 오른쪽 위 · 아래 지금 페이지 */
    /* workcal.css .wc-pager 높이. 2026-11-30 : 아래(fillPaged 옆)에 있으면 달력이 처음 일정을 받아 오른쪽을 그릴 때 아직 undefined 라
       한 페이지 개수가 NaN → 지금 페이지도 NaN 으로 굳어 [1] 을 눌러야 목록이 나왔다. 그래서 맨 위로 올림 */
    var PAGER_H = 40;
    var NARROW = window.matchMedia('(max-width: 1100px)');   /* 좁은 화면 = 한 줄로 쌓고 페이지 없이 늘어남 (workcal.css 와 같은 기준) */
    function dayLabel(dateStr) { var d = new Date(dateStr + 'T00:00:00'); return (d.getMonth() + 1) + '월 ' + d.getDate() + '일 (' + WEEK[d.getDay()] + ')'; }
    function dayShort(dateStr) { var d = new Date(dateStr + 'T00:00:00'); return (d.getMonth() + 1) + '월 ' + d.getDate() + '일'; }
    /* 그 날짜에 이미 들어 있는 리스트 (surveyId → true). 미리보기 막대는 id 가 없어서 빠진다 */
    function scheduledOn(dateStr) {
      var m = {};
      calendar.getEvents().forEach(function (e) { if (e.id && ymd(e.start) === dateStr) m[String(e.extendedProps.surveyId)] = true; });
      return m;
    }

    /* ---------- 달력 ---------- */
    var calendar = new FullCalendar.Calendar(document.getElementById('wcCalendar'), {
      initialView: 'dayGridMonth',
      locale: 'ko',
      headerToolbar: false,                  /* 제목 · 이전/다음은 위 wc-head 에서 */
      height: NARROW.matches ? 'auto' : '100%',   /* 남은 높이를 주 줄 수로 나눠 채움 (좁은 화면은 내용만큼) */
      expandRows: true,
      fixedWeekCount: false,                 /* 그 달에 필요한 주만 */
      dayMaxEvents: true,                    /* 칸 높이에 들어가는 만큼만, 넘치면 "+N 더보기" */
      moreLinkContent: function (a) { return '+' + a.num + ' 더보기'; },
      dayCellContent: function (a) { return a.date.getDate(); },   /* "1일" 대신 "1" */
      editable: !RO,                         /* 일정을 끌어 다른 날로 (현황관리 계정(demo)은 보기만) */
      eventDurationEditable: false,
      events: {
        url: '${ctx}/api/field/schedule.do',
        method: 'GET',
        extraParams: { gu: '${pickedGu}' },   /* 현황관리 계정(demo)이 고른 구 (구청 계정은 빈 값) */
        failure: function () { Common.toast('달력 일정을 불러오지 못했습니다.'); }
      },
      /* 상태(조사 전 · 조사 중 · 확인 완료)별 색 + 오른쪽에 × (이 날짜에서 빼기) */
      eventDidMount: function (info) {
        info.el.classList.add('st-' + listOf(info.event).status);
        if (!info.event.id || RO) return;    /* 체크 미리보기 막대(.wc-preview) · 보기 전용에는 × 없음 */
        var x = document.createElement('span');
        x.className = 'fc-x'; x.title = '이 날짜에서 빼기'; x.textContent = '×';
        info.el.appendChild(x);
      },
      eventsSet: function () { renderSide(); countMonth(); },
      datesSet: function () { $('#wcTitle').text(calendar.view.title); countMonth(); markCells(); },
      /* 칸을 누르면 그 칸 고름(+ 가 뜸). 칸 가운데 + 는 아래 $('#wcCalendar').on('click', '.wc-plus') 가 받는다 */
      dateClick: function (info) {
        if ($(info.jsEvent.target).closest('.wc-plus').length) return;
        if (pick && pick.date === info.dateStr) return;   /* 체크 중인 그 날짜를 다시 누르면 그대로 */
        if (pick) clearPick();                            /* 다른 날짜를 누르면 체크 목록을 닫고 그 날짜를 고른다 */
        selDate = info.dateStr; armed = true; page.day = 1; renderSide();
      },
      /* × 를 누르면 빼기, 막대의 나머지를 누르면 그 날짜 · 그 리스트를 오른쪽에 펼침 */
      eventClick: function (info) {
        info.jsEvent.preventDefault();
        if (info.event.extendedProps.preview) return;     /* 체크 미리보기 막대 */
        if ($(info.jsEvent.target).closest('.fc-x').length) { removeEvent(info.event); return; }
        var d = ymd(info.event.start);
        if (pick && pick.date !== d) clearPick();
        if (d !== selDate) page.day = 1;
        selDate = d; armed = true; openDay[info.event.id] = true; renderSide();
      },
      dayCellClassNames: function (a) { return armed && ymd(a.date) === selDate ? (pick ? ['wc-sel', 'wc-pick'] : ['wc-sel']) : []; },
      eventDrop: function (info) {
        Common.api('POST', 'api/field/schedule/move.do', { scheduleId: info.event.id, date: ymd(info.event.start) }).done(function (res) {
          if (!res || !res.ok) { info.revert(); Common.toast((res && res.msg) || '일정을 옮기지 못했습니다.'); return; }
          if (pick && pick.date !== ymd(info.event.start)) clearPick();
          selDate = ymd(info.event.start); armed = true; page.day = 1; renderSide();
        }).fail(function (xhr) { info.revert(); Common.toast(failMsg(xhr, '일정을 옮기지 못했습니다.')); });
      }
    });
    calendar.render();
    $('#wcPrev').on('click', function () { calendar.prev(); });
    $('#wcNext').on('click', function () { calendar.next(); });
    $('#wcToday').on('click', function () { clearPick(); calendar.today(); selDate = ymd(new Date()); armed = false; page.day = 1; renderSide(); });

    /* 칸 가운데 + : 오른쪽 아래를 "11월 19일 (목)에 넣을 리스트" 체크 목록으로 바꾼다. 칸은 실선 테두리만 남는다 */
    $('#wcCalendar').on('click', '.wc-plus', function (e) {
      e.stopPropagation();
      pick = { date: selDate, sel: {}, saving: false };
      page.all = 1; renderSide();
    });

    /* ---------- 체크 목록 (날짜에 넣기) ---------- */
    /* 체크한 리스트를 달력 칸에 옅은 막대로 미리 보여 준다 (id 없는 임시 막대 → 저장 · 집계 · 오른쪽 위 목록에서 빠짐) */
    function syncPreview() {
      calendar.getEvents().forEach(function (e) { if (e.extendedProps.preview) e.remove(); });
      if (!pick) return;
      Object.keys(pick.sel).forEach(function (id) {
        calendar.addEvent({ title: (LISTS[id] || {}).title, start: pick.date, allDay: true, editable: false,
                            classNames: ['wc-preview'], extendedProps: { surveyId: id, preview: true } });
      });
    }
    function clearPick() { if (!pick) return; pick = null; page.all = 1; syncPreview(); }
    function cancelPick() { clearPick(); renderSide(); }
    $('#wcPickCancel').on('click', cancelPick);
    $(document).on('keydown.wcpick', function (e) {
      if (e.key === 'Escape' && pick && !pick.saving && !$('.dlg-bg').length) cancelPick();   /* 확인 창이 떠 있으면 Esc 는 확인 창 몫 */
    });
    $('#wcAll').on('change', '.wc-chk', function () {
      if (!pick) return;
      var id = String($(this).closest('.wc-card').data('id'));
      if (this.checked) pick.sel[id] = true; else delete pick.sel[id];
      syncPreview(); renderSide();
    });

    /* [11월 19일에 저장] : 체크한 리스트마다 add.do 를 차례로 부르고(달력에 하나 끌어다 놓던 것과 같은 저장), 끝나면 한 번만 다시 그림 */
    $('#wcPickSave').on('click', function () {
      if (!pick || pick.saving) return;
      var ids = Object.keys(pick.sel);
      if (!ids.length) return;
      var date = pick.date, done = 0, fails = [];
      pick.saving = true; renderFoot();
      (function next(i) {
        if (i >= ids.length) return finish();
        var title = (LISTS[ids[i]] || {}).title || '';
        Common.api('POST', 'api/field/schedule/add.do', { surveyId: ids[i], date: date }).done(function (res) {
          if (res && res.ok) done++; else fails.push('"' + title + '" ' + ((res && res.msg) || '일정을 넣지 못했습니다.'));
        }).fail(function (xhr) { fails.push('"' + title + '" ' + failMsg(xhr, '일정을 넣지 못했습니다.')); })
          .always(function () { next(i + 1); });
      })(0);
      function finish() {
        pick = null; page.all = 1; syncPreview();
        selDate = date; armed = true; page.day = 1;
        calendar.refetchEvents();             /* 서버 기준으로 다시 그림 (scheduleId 를 받으려고). 끝나면 eventsSet → renderSide */
        renderSide();
        if (!fails.length) Common.toast('리스트 ' + done + '개를 ' + dayLabel(date) + ' 에 넣었습니다.');
        else Common.toast((done ? done + '개 넣음 · ' : '') + fails.length + '개 실패 : ' + fails[0]);
      }
    });

    /* 일정 빼기 (리스트 자체는 남는다). 달력 × 와 오른쪽 위 [빼기] 가 같이 쓴다 */
    function removeEvent(ev) {
      if (!ev) return;
      var d = ev.start;
      Common.dialog({
        title: '이 날짜 일정에서 뺄까요?',
        html: Common.dlgTarget(ev.title, (d.getMonth() + 1) + '월 ' + d.getDate() + '일 (' + '일월화수목금토'.charAt(d.getDay()) + ') 일정',
          '리스트 자체는 지워지지 않습니다. 다른 날짜에 다시 넣을 수 있어요.'),
        okText: '일정에서 빼기'
      }).done(function (ok) { if (ok) dropEvent(ev); });
    }
    function dropEvent(ev) {
      Common.api('POST', 'api/field/schedule/delete.do', { scheduleId: ev.id }).done(function (res) {
        if (res && res.ok) { delete openDay[ev.id]; ev.remove(); renderSide(); countMonth(); }
        else Common.toast((res && res.msg) || '일정을 빼지 못했습니다.');
      }).fail(function (xhr) { Common.toast(failMsg(xhr, '일정을 빼지 못했습니다.')); });
    }

    /* 이번 달(보고 있는 달)에 들어 있는 리스트 수 */
    function countMonth() {
      var m = calendar.getDate().getMonth(), y = calendar.getDate().getFullYear();
      var n = calendar.getEvents().filter(function (e) { return e.id && e.start.getMonth() === m && e.start.getFullYear() === y; }).length;
      $('#wcCount').text(n);
    }

    /* ---------- 리스트 카드 하나 (머리 줄 + 접히는 건물 목록). 오른쪽 위 · 아래가 같이 쓴다 ---------- */
    function card(L, key, open, acts) {
      var $c = $('<div class="wc-card">').toggleClass('open', !!open).attr('data-id', L.id).attr('data-key', key);
      var $row = $('<div class="wc-row">');
      $row.append($('<i class="dot">').addClass('st-' + L.status));
      $row.append($('<div class="tx">').append($('<b>').text(L.title)).append($('<small>').text((RO && L.gu ? L.gu + ' · ' : '') + L.itemCnt + '개 건물 · ' + L.doneCnt + '개 완료')));
      var $right = $('<div class="rt">');
      if (acts) $right.append(acts);
      else $right.append($('<span class="st-badge">').addClass('st-' + L.status).text(ST_NAME[L.status]));
      $right.append($('<button type="button" class="wc-caret" title="건물 펼치기" aria-label="건물 펼치기">'));
      $row.append($right);
      $c.append($row);

      var $bld = $('<div class="wc-bld">');
      L.items.forEach(function (it) {
        $bld.append($('<div class="wc-b">')
          .append($('<div class="tx">').append($('<b>').text(it.title)).append($('<small>').text((it.addr ? it.addr + ' · ' : '') + (it.outcomeLabel || '조사 전'))))
          .append($('<div class="sc">').append($('<b>').text(it.score)).append($('<small>').text('취약도'))));
      });
      if (!L.items.length) $bld.append($('<div class="wc-empty">').text('담긴 건물이 없습니다.'));
      $c.append($bld);
      return $c;
    }
    /* 체크 목록의 카드 하나 : 줄 전체가 체크박스 label. 이미 그 날짜에 있는 리스트는 체크된 채 흐리게(다시 못 넣음) */
    function pickCard(L, already) {
      var $c = $('<div class="wc-card wc-pick-card">').toggleClass('wc-already', already).attr('data-id', L.id);
      var $row = $('<label class="wc-row">');
      $row.append($('<input type="checkbox" class="wc-chk">').prop('checked', already || !!pick.sel[L.id]).prop('disabled', already));
      $row.append($('<i class="dot">').addClass('st-' + L.status));
      $row.append($('<div class="tx">').append($('<b>').text(L.title))
        .append($('<small>').text(already ? '이미 이 날짜에 있음' : L.itemCnt + '개 건물 · ' + L.doneCnt + '개 완료')));
      $row.append($('<div class="rt">').append($('<span class="st-badge">').addClass('st-' + L.status).text(ST_NAME[L.status])));
      return $c.append($row);
    }

    /* ---------- 페이지 나누기 : 한 페이지 개수 = 칸 높이 ÷ 카드(접힌 머리 줄) 높이. 넘치면 아래에 ‹ 1 2 3 › ---------- */
    function fillPaged($body, $pager, cards, avail, key) {
      $body.empty(); $pager.empty().hide();
      if (!cards.length) return;
      var per = cards.length;
      if (isFinite(avail)) {
        $body.append(cards[0]);                                   /* 첫 카드로 높이를 잰다 */
        var h = (cards[0].find('.wc-row').outerHeight() || 48) + 1;   /* + 아래 줄 1px */
        cards[0].detach();
        per = Math.max(1, Math.floor(avail / h));
        if (cards.length > per) per = Math.max(1, Math.floor((avail - PAGER_H) / h));
      }
      if (!(per >= 1)) per = cards.length;                       /* 혹시 계산이 어긋나도 목록은 보이게 */
      var pages = Math.max(1, Math.ceil(cards.length / per));
      page[key] = Math.min(Math.max(1, page[key] || 1), pages);   /* NaN · 0 이면 1페이지 */
      cards.slice((page[key] - 1) * per, page[key] * per).forEach(function ($c) { $body.append($c); });
      if (pages > 1) $pager.append(pagerBtns(page[key], pages)).css('display', 'flex');
    }
    function pagerBtns(cur, pages) {
      var out = [$('<button type="button" class="wc-pg" aria-label="이전 페이지">').text('‹').attr('data-p', cur - 1).prop('disabled', cur <= 1)];
      var last = 0;
      for (var p = 1; p <= pages; p++) {
        if (pages > 7 && p !== 1 && p !== pages && Math.abs(p - cur) > 1) continue;   /* 많으면 ‹ 1 … 4 5 6 … 20 › */
        if (last && p - last > 1) out.push($('<span class="wc-pg-gap">').text('…'));
        out.push($('<button type="button" class="wc-pg">').text(p).attr('data-p', p).toggleClass('on', p === cur));
        last = p;
      }
      out.push($('<button type="button" class="wc-pg" aria-label="다음 페이지">').text('›').attr('data-p', cur + 1).prop('disabled', cur >= pages));
      return out;
    }
    $('#wcDayPager').on('click', 'button[data-p]', function () { page.day = Number($(this).data('p')); renderSide(); });
    $('#wcAllPager').on('click', 'button[data-p]', function () { page.all = Number($(this).data('p')); renderSide(); });

    /* ---------- 오른쪽 패널 ---------- */
    /* 고른 날짜 칸 : 누른 칸 = 파란 실선 테두리 + 칸 가득 옅은 파랑 + 가운데 동그란 + / 체크 목록 중 = 실선 테두리만 */
    function markCells() {
      var $cells = $('#wcCalendar .fc-daygrid-day');
      $cells.removeClass('wc-sel wc-pick').find('.wc-plus').remove();
      if (!armed) return;
      var $sel = $cells.filter('[data-date="' + selDate + '"]').addClass('wc-sel').toggleClass('wc-pick', !!pick);
      if (!pick && !RO) $sel.append(   /* 칸(td) 기준 가운데 : 날짜 틀(frame)은 내용 높이만큼이라 거기 붙이면 위쪽에 뜬다 */
        '<button type="button" class="wc-plus" title="이 날짜에 리스트 넣기" aria-label="이 날짜에 리스트 넣기">+</button>');
    }
    function renderFoot() {
      var n = pick ? Object.keys(pick.sel).length : 0;
      $('#wcPickN').text(n);
      $('#wcPickSave').text(pick ? (pick.saving ? '저장 중…' : dayShort(pick.date) + '에 저장') : '').prop('disabled', !pick || !n || pick.saving);
      $('#wcPickCancel').prop('disabled', !!(pick && pick.saving));
    }
    function renderSide() {
      markCells();
      var narrow = NARROW.matches;

      /* 위 : 고른 날짜의 일정. 오른쪽 칸 높이의 42% 까지 (workcal.css .wc-day max-height 와 같은 값) */
      var evs = calendar.getEvents().filter(function (e) { return e.id && ymd(e.start) === selDate; });
      $('#wcDay').text(dayLabel(selDate));
      $('#wcDaySub').text('방문 리스트 ' + evs.length + '개' + (evs.length && !RO ? ' · 달력의 막대를 끌어 다른 날짜로 옮길 수 있어요' : ''));
      var dayCards = evs.map(function (ev) {
        var L = listOf(ev);
        var $act = RO ? null : $('<div class="acts">')
          .append($('<a class="btn btn-line btn-sm">').attr('href', '${ctx}/fieldedit.do?listId=' + ev.extendedProps.surveyId).text('수정'))
          .append($('<button type="button" class="btn btn-line btn-sm wc-del">').attr('data-ev', ev.id).text('빼기'));
        return card($.extend({}, L, { id: String(ev.extendedProps.surveyId) }), ev.id, openDay[ev.id], $act);
      });
      var dayAvail = narrow ? Infinity : Math.floor($('#wcSideCol').height() * 0.42) - $('#wcDayBox .wc-side-head').outerHeight() - 2;
      fillPaged($('#wcLists'), $('#wcDayPager'), dayCards, dayAvail, 'day');
      if (!evs.length) $('#wcLists').append($('<div class="wc-empty">').text(RO ? '이 날짜에 구청이 잡은 방문 일정이 없습니다.'
        : '이 날짜에 넣은 리스트가 없습니다. 달력 칸을 누르고 가운데 + 를 눌러 "내 방문 리스트" 에서 골라 넣으세요.'));

      /* 아래 : 내 리스트 전부 (평소) / 그 날짜에 넣을 체크 목록 (+ 를 누른 뒤) */
      $('#wcAllBox').toggleClass('picking', !!pick);
      $('#wcAllCnt').text(ORDER.length);
      renderFoot();
      var cards;
      if (pick) {
        $('#wcPickTitle').text(dayLabel(pick.date) + '에 넣을 리스트');
        var already = scheduledOn(pick.date);
        cards = ORDER.map(function (id) { return pickCard(LISTS[id], !!already[id]); });
      } else {
        cards = ORDER.map(function (id) { return card(LISTS[id], id, openAll[id]); });
      }
      fillPaged($('#wcAll'), $('#wcAllPager'), cards, narrow ? Infinity : $('#wcAll').height(), 'all');
      if (!ORDER.length) $('#wcAll').append($('<div class="wc-empty">').text(RO ? '구청 계정이 만든 방문 리스트가 없습니다.' : '방문 리스트가 없습니다. 방문 리스트 화면에서 먼저 만들어 주세요.'));
    }

    /* 카드 머리를 누르면 건물 접기/펼치기 (버튼 · 링크는 제외, ⌄ 는 포함). 체크 목록일 때는 줄 = 체크박스라 펼치지 않는다 */
    $('#wcLists, #wcAll').on('click', '.wc-row', function (e) {
      if ($(this).closest('.wc-pick-card').length) return;
      if ($(e.target).closest('a, button:not(.wc-caret)').length) return;
      var $c = $(this).closest('.wc-card'), key = String($c.data('key'));
      var store = $(e.delegateTarget).is('#wcAll') ? openAll : openDay;
      store[key] = !store[key];
      $c.toggleClass('open', store[key]);
    });
    /* 오른쪽 위 [빼기] */
    $('#wcLists').on('click', '.wc-del', function () { removeEvent(calendar.getEventById(String($(this).data('ev')))); });

    /* 창 크기가 바뀌면 한 페이지 개수를 다시 계산 (달력 높이는 FullCalendar 가 알아서 맞춘다) */
    var resizeTimer = null;
    $(window).on('resize', function () {
      clearTimeout(resizeTimer);
      resizeTimer = setTimeout(function () {
        calendar.setOption('height', NARROW.matches ? 'auto' : '100%');
        renderSide();
      }, 120);
    });
    /* 2026-11-30 : 처음 그릴 때 오른쪽 칸 높이가 아직 0 이라 한 페이지 1개로 계산돼, [1] 을 눌러야 목록이 제대로 나오던 문제.
       오른쪽 칸 크기가 정해지거나 바뀌면 그때 다시 계산한다 (글꼴 · 달력 높이가 늦게 정해져도 맞춰짐) */
    var lastSideH = -1;
    function refitSide() {
      var h = Math.round($('#wcSideCol').height() || 0);
      if (h > 0 && h !== lastSideH) { lastSideH = h; renderSide(); }
    }
    if (window.ResizeObserver) new ResizeObserver(function () { requestAnimationFrame(refitSide); }).observe(document.getElementById('wcSideCol'));
    requestAnimationFrame(refitSide);
    $(window).on('load', refitSide);
    if (document.fonts && document.fonts.ready) document.fonts.ready.then(refitSide);
  });
</script>
</body>
</html>
