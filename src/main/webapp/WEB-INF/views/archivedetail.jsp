<%@ page language="java" contentType="text/html; charset=UTF-8" pageEncoding="UTF-8"%>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<%@ taglib prefix="fn" uri="jakarta.tags.functions" %>
<%--
  05 건물 확인 이력 (= 보관함 상세). ArchiveController.detail → d(ArchiveDetailTO)
  2026-12-01 전면 개편 : 피그마 "웹 건물 확인 이력 · 타임라인 개편안" W05-N2 (사진 있음) · W05-N2-1 (사진 없음) · W05-N-1 (사진 크게 보기)
  읽는 순서 : 건물 · 취약도 → 지금 상태(배송조회형 단계 막대) → 확인 이력
   - 확인 이력 = 게시글형 타임라인 (d.timeline, 최근이 위). 현장 확인은 큰 카드(메모 → 사진 묶음 → 확인 결과), 부서 전달 · 분석 저장은 선 위 한 줄
   - 사진이 없으면 사진 칸을 통째로 빼고 "사진 없음" 한 줄만. 사진을 누르면 크게 보기 창 (archive-detail.js)
   - 오른쪽 = 건물 기준 정보만 : 사전 탐지 요인 결과 · 사진 전체 · 인수인계 메모
--%>
<c:set var="pageTitle" value="건물 확인 이력"/>
<c:set var="pageCss" value="pages"/>
<c:set var="pageCss2" value="archive-detail"/>
<c:set var="activeMenu" value="archive"/>
<c:set var="ctx" value="${pageContext.request.contextPath}"/>
<c:set var="b" value="${d.building}"/>
<c:set var="title" value="${fn:substringAfter(fn:replace(b.addr, '서울특별시 ', ''), '구 ')} ${empty b.bldNm ? b.useNm : b.bldNm}"/>
<c:set var="name" value="${not empty b.bldNm ? b.bldNm : not empty b.useNm ? b.useNm : title}"/>
<c:set var="me" value="${sessionScope.loginMember}"/>
<c:set var="lastChk" value="${d.lastCheckRecord}"/>
<c:set var="photoCnt" value="${d.photoCnt}"/>
<!DOCTYPE html>
<html lang="ko">
<%@ include file="/WEB-INF/views/include/head.jspf" %>
<body>
<%@ include file="/WEB-INF/views/include/header.jspf" %>
<%-- 2026-12-02 다예 : 시청 demo 에서 숨겼던 버튼(재확인 요청 · 결과 입력 · 부서로 넘기기 · 메모 · 담당자 변경)을 되살림. 모든 계정에 같은 버튼 --%>

<%-- AI 보고서 스크립트가 읽는 값 (ai-report.js). data-from · data-to = 현장조사이력 중 가장 오래된 날 ~ 가장 최근 날 --%>
<c:set var="recCnt" value="${fn:length(d.records)}"/>
<div class="page-scroll ah-page" id="adPage" data-bld="${b.bldId}" data-place="<c:out value='${title}'/>" data-rec-cnt="${recCnt}"
     data-from="${d.reportFrom}" data-to="${d.reportTo}">

  <%-- ===== 건물 정보 ===== --%>
  <header class="ah-band ah-head">
    <div class="ah-wrap">
      <div class="ah-crumb"><a href="${ctx}/archive.do">보관함</a><span>›</span><c:out value="${name}"/></div>
      <div class="ah-info">
        <div class="ah-bld">
          <h1><c:out value="${name}"/></h1>
          <p class="ah-addr"><span><c:out value="${b.addr}"/></span><span><c:out value="${empty b.useNm ? '용도 미상' : b.useNm}"/></span><c:if test="${b.grndFlr != null}"><span>지상 ${b.grndFlr}층<c:if test="${b.ugrndFlr != null and b.ugrndFlr > 0}"> / 지하 ${b.ugrndFlr}층</c:if></span></c:if></p>
          <%-- 요약 : 값이 없는 칸은 쓰지 않는다 --%>
          <div class="ah-sum">
            <c:if test="${not empty d.lastUserNm}"><span>담당자<b><c:out value="${d.lastUserNm}"/> <c:out value="${d.lastRankNm}"/></b></span></c:if>
            <c:if test="${not empty d.lastCheckedAt}"><span>최근 확인<b><c:out value="${fn:length(d.lastCheckedAt) >= 16 ? fn:substring(d.lastCheckedAt, 5, 16) : d.lastCheckedAt}"/></b></span></c:if>
            <span>현장 확인<b>${d.checkCnt}회</b></span>
            <span>사진<b><c:choose><c:when test="${photoCnt > 0}">${photoCnt}장</c:when><c:otherwise>없음</c:otherwise></c:choose></b></span>
          </div>
        </div>
        <%-- 취약도 : 보정이 있으면 "82 → 84" + 현장 보정. 2026-11-30 다예 : "B 환산" · "기존" · "원점수" 뺌, 폭우 · 한파 저장분만 앞에 표시 --%>
        <div class="ah-score">
          <span class="lbl">취약도</span>
          <div class="sc"><c:if test="${d.scoreAdj != 0}"><s>${d.savedScore}</s><i>→</i></c:if><b>${d.adjustedScore}</b></div>
          <c:if test="${d.scoreAdj != 0}"><span class="adj">현장 보정 ${d.adjText}</span></c:if>
          <small><c:choose>
            <c:when test="${not empty d.factor}"><c:choose><c:when test="${d.factor.scoreModel == 'b' and d.factor.rainBasis}"><span title="폭우 시나리오 기준 점수로 저장 (기본 점수와 기준이 다릅니다)">폭우</span> · </c:when><c:when test="${d.factor.scoreModel == 'b' and d.factor.coldBasis}"><span title="기본 점수 + 한파 현장확인 표시로 저장">한파</span> · </c:when></c:choose>${fn:length(d.factor.evaluatedAt) >= 10 ? fn:substring(d.factor.evaluatedAt, 5, 10) : d.factor.evaluatedAt} "<c:out value="${d.factor.title}"/>" 저장</c:when>
            <c:otherwise>보관함에 없는 건물 · 지금 기준 점수</c:otherwise>
          </c:choose></small>
        </div>
      </div>
      <div class="ah-btns">
        <a class="ah-btn" href="${ctx}/map.do?bldId=${b.bldId}"><i class="ah-i ah-i-map" aria-hidden="true"></i>지도에서 보기</a>
        <div class="dd" id="recheckDd">
          <button type="button" class="ah-btn dd-toggle" ${empty d.factor ? 'disabled title="보관함에 없는 건물입니다"' : ''}>재확인 요청<i class="ah-i ah-i-down" aria-hidden="true"></i></button>
          <div class="dd-menu">
            <div class="dd-head">방문 리스트에 담기<b><c:out value="${title}"/></b></div>
            <c:forEach var="s" items="${surveys}">
              <button type="button" class="to-survey" data-id="${s.surveyId}"><c:out value="${s.title}"/>에 담기<small><c:out value="${s.firstAddr}"/> · ${s.itemCnt}건</small></button>
            </c:forEach>
            <button type="button" class="to-survey new" data-id="0">+ 새 방문 리스트 만들어 담기</button>
          </div>
        </div>
        <button type="button" class="ah-btn" id="btnTransfer">부서로 넘기기</button>
        <span class="gap"></span>
        <%-- AI 현장 확인보고서 (대시보드 보고서와 같은 흐름) : 형식 고르기 → 작성 중 알림 → 미리보기 창 → 다운로드 아이콘 = 서버 저장 (ai-report.js) --%>
        <div class="ai-report-wrap">
          <div class="rep-notice" id="rpNotice" role="status" hidden><i class="spin" aria-hidden="true"></i><span id="rpNoticeTxt"></span></div>
          <button type="button" class="ah-btn primary" id="btnAiReport"
            ${recCnt == 0 ? 'disabled title="현장조사이력이 있어야 보고서를 만들 수 있습니다"' : ''}><i class="ah-i ah-i-sparkle" aria-hidden="true"></i>AI 현장 확인보고서 생성</button>
        </div>
      </div>
    </div>
  </header>

  <%-- ===== 지금 상태 (배송조회형) : 분석 저장 → 현장 확인 → 부서 전달 → 회신 ===== --%>
  <section class="ah-band ah-status" aria-label="지금 상태">
    <div class="ah-wrap">
      <div class="ah-st-title"><span class="tag">지금 상태</span><b><c:out value="${d.statusTitle}"/></b><span class="sub"><c:out value="${d.statusSub}"/></span></div>
      <ol class="ah-steps">
        <c:set var="steps" value="${d.steps}"/>
        <c:forEach var="st" items="${steps}" varStatus="ss">
          <li class="${st.state}<c:if test="${not ss.last and steps[ss.index + 1].state == 'done'}"> to-done</c:if><c:if test="${not ss.last and steps[ss.index + 1].state == 'opt'}"> to-opt</c:if>">
            <i class="dot" aria-hidden="true"></i>
            <b><c:out value="${st.label}"/></b>
            <span><c:out value="${st.sub}"/></span>
          </li>
        </c:forEach>
      </ol>
    </div>
  </section>

  <div class="ah-wrap ah-body">
    <c:if test="${not empty msg}"><div class="flash"><c:out value="${msg}"/></div></c:if>

    <%-- 부서로 넘기기 폼 (버튼 누르면 펼침). 사람에 대한 판단은 해당 부서가 하고, 우리는 주소만 넘긴다 --%>
    <form class="card ad-form" id="transferForm" method="post" action="${ctx}/archivetransfer.do" style="display:none">
      <input type="hidden" name="bldId" value="${b.bldId}">
      <h3>부서로 넘기기</h3>
      <div class="f-row"><label>넘길 부서</label>
        <select class="field" name="deptNm"><c:forEach var="dp" items="${depts}"><option value="<c:out value='${dp}'/>"><c:out value="${dp}"/></option></c:forEach></select></div>
      <div class="f-row"><label>요청 종류</label>
        <select class="field" name="reqType"><c:forEach var="rt" items="${reqTypes}"><option value="<c:out value='${rt}'/>"><c:out value="${rt}"/></option></c:forEach></select></div>
      <div class="f-row"><label>연결할 현장 기록</label>
        <select class="field" name="recordId" id="transferRecord">
          <option value="">(기록 없이 주소만)</option>
          <c:forEach var="r" items="${d.records}"><option value="${r.recordId}"><c:out value="${r.visitedAt}"/> · <c:out value="${r.userNm}"/> · <c:out value="${fn:substring(r.content, 0, 30)}"/></option></c:forEach>
        </select></div>
      <div class="f-row"><span>넘기는 내용</span><div class="muted" style="padding-top:8px">주소 · 건물 정보 · 현장 기록만 넘깁니다. 거주자 개인정보는 넘기지 않습니다. 사람에 대한 판단은 해당 부서가 합니다.</div></div>
      <div class="f-foot"><button type="button" class="btn btn-line" data-close="#transferForm">취소</button><button type="submit" class="btn btn-primary">넘기기</button></div>
    </form>

    <div class="ah-grid">
      <%-- ===== 확인 이력 ===== --%>
      <section class="ah-hist" aria-labelledby="ahHistTitle">
        <div class="ah-hist-head">
          <h2 id="ahHistTitle">확인 이력</h2><span class="ord">최신순</span>
          <span class="gap"></span>
          <div class="ah-seg" id="tlFilter" role="group" aria-label="기록 거르기">
            <button type="button" data-f="all" class="on">전체</button>
            <button type="button" data-f="met">면담</button>
            <button type="button" data-f="fail">부재 · 거부</button>
            <button type="button" data-f="photo" ${photoCnt == 0 ? 'disabled title="사진이 있는 기록이 없습니다"' : ''}>사진 있는 기록</button>
          </div>
          <button type="button" class="ah-add" id="btnCheckForm">＋ 현장 확인 결과 입력</button>
        </div>

        <%-- 현장 체크 입력 폼 → POST archivecheck.do (visit_history + survey_record) --%>
        <form class="card ad-form" id="checkForm" method="post" action="${ctx}/archivecheck.do" style="display:none">
          <input type="hidden" name="bldId" value="${b.bldId}">
          <h3>현장 확인 결과 입력</h3>
          <c:if test="${empty d.planId}"><div class="ad-warn">이 건물은 아직 방문 리스트에 없습니다. 위 [재확인 요청]으로 리스트에 먼저 담아 주세요.</div></c:if>
          <div class="f-row"><label for="visitedAt">방문 일시</label><input type="datetime-local" class="field" name="visitedAt" id="visitedAt" style="width:240px"></div>
          <div class="f-row"><label>방문 결과</label>
            <select class="field" name="result" style="width:160px"><option value="MET">면담</option><option value="ABSENT">부재</option><option value="REFUSED">거부</option><option value="OTHER">기타</option></select></div>
          <div class="f-row"><span>사전 탐지 요인</span>
            <div class="chk-list">
              <c:set var="hitCnt" value="0"/>
              <c:forEach var="it" items="${d.scoreItems}">
                <c:if test="${it.hit}">
                  <c:set var="hitCnt" value="${hitCnt + 1}"/>
                  <div class="chk-row"><b><c:out value="${factorLabels[it.key]}"/></b>
                    <span class="radios">
                      <label><input type="radio" name="chk_${it.key}" value="Y"> 맞음</label>
                      <label><input type="radio" name="chk_${it.key}" value="N"> 아님</label>
                      <label><input type="radio" name="chk_${it.key}" value="?" checked> 판단 어려움</label>
                    </span></div>
                </c:if>
              </c:forEach>
              <c:if test="${hitCnt == 0}"><span class="muted">현재 기준으로 해당하는 요인이 없습니다.</span></c:if>
            </div></div>
          <div class="f-row"><span>새로 발견한 요인</span>
            <div id="addedWrap">
              <div class="added-row"><input class="field" name="added" placeholder="예) 반지하 창문 2곳" autocomplete="off"><button type="button" class="btn btn-line btn-sm" id="btnAddMore">＋</button></div>
            </div></div>
          <div class="f-row"><label for="content">관찰 메모</label><textarea class="field" name="content" id="content" rows="3" placeholder="예) 반지하 출입구가 도로보다 낮고 배수구가 막혀 있음."></textarea></div>
          <div class="f-row"><label for="scoreAdj">점수 보정</label>
            <div class="adj-wrap"><input type="range" name="scoreAdj" id="scoreAdj" min="-10" max="10" step="1" value="0"><b id="adjVal">0</b><span class="muted">저장 점수 ${d.savedScore} → <span id="adjTo">${d.savedScore}</span></span></div></div>
          <div class="f-foot"><button type="button" class="btn btn-line" data-close="#checkForm">취소</button><button type="submit" class="btn btn-primary" ${empty d.planId ? 'disabled' : ''}>저장</button></div>
        </form>

        <ol class="ah-tl" id="timeline">
          <c:forEach var="t" items="${d.timeline}">
            <c:choose>
              <%-- 지금 · 회신 대기 --%>
              <c:when test="${t.kind == 'WAIT'}">
                <li class="tl-row tl-wait tl-event">
                  <div class="when"><b class="now">지금</b></div>
                  <div class="rail"><i class="dot-wait" aria-hidden="true"></i></div>
                  <div class="body"><b class="wait-t"><c:out value="${t.transfer.deptNm}"/> 회신 대기 중</b><span class="wait-s">회신이 오면 이 자리에 표시돼요</span></div>
                </li>
              </c:when>
              <%-- 연도가 바뀌는 곳 --%>
              <c:when test="${t.kind == 'YEAR'}">
                <li class="tl-row tl-year tl-event"><div class="when"></div><div class="rail"><span class="year">${t.year}년</span></div><div class="body"></div></li>
              </c:when>
              <%-- 부서 전달 (한 줄) --%>
              <c:when test="${t.kind == 'SEND'}">
                <li class="tl-row tl-line tl-event">
                  <div class="when"><span class="d"><c:out value="${t.dayText}"/></span><span class="s"><c:out value="${t.time}"/></span></div>
                  <div class="rail"><i class="dot-sm" aria-hidden="true"></i></div>
                  <div class="body"><i class="ah-i ah-i-send" aria-hidden="true"></i><b><c:out value="${t.transfer.deptNm}"/>에 <c:out value="${t.transfer.reqType}"/>을 전달했어요</b><span class="chip tint"><c:out value="${t.transfer.deptNm}"/></span><span class="meta"><c:out value="${t.transfer.userNm}"/><c:if test="${t.withRecord}"> · 아래 현장 확인 기록 첨부</c:if><c:if test="${t.transfer.status == 'REPLIED'}"> · 회신 완료</c:if></span></div>
                </li>
              </c:when>
              <%-- 분석 저장 (한 줄) --%>
              <c:when test="${t.kind == 'SAVE'}">
                <li class="tl-row tl-line tl-event">
                  <div class="when"><span class="d"><c:out value="${t.dayText}"/></span><span class="s"><c:out value="${t.weekday}"/></span></div>
                  <div class="rail"><i class="dot-sm" aria-hidden="true"></i></div>
                  <div class="body"><i class="ah-i ah-i-save" aria-hidden="true"></i><b>분석 결과를 보관함에 저장했어요</b><span class="chip"><c:out value="${d.factor.title}"/></span><span class="meta">취약도 ${d.savedScore}</span></div>
                </li>
              </c:when>
              <%-- 현장 확인 (게시글 카드) : 머리 → 관찰 메모(+녹취록) → 사진 묶음 → 확인 결과. 빈 칸은 그리지 않는다 --%>
              <c:otherwise>
                <c:set var="r" value="${t.record}"/>
                <c:set var="np" value="${fn:length(r.photos)}"/>
                <li class="tl-row tl-visit" id="rec-${r.recordId}" data-result="${r.result}" data-photos="${np}"
                    data-when="<c:out value='${t.dotDate} (${t.weekdayShort}) ${t.time}'/>" data-head="<c:out value='현장 확인 ${t.visitNo}회째 · ${r.userNm} ${r.rankNm}'/>">
                  <div class="when"><span class="d"><c:out value="${t.dayText}"/></span><span class="s"><c:out value="${t.weekday}"/> <c:out value="${t.time}"/></span></div>
                  <div class="rail"><i class="dot-lg" aria-hidden="true"><i class="ah-i ah-i-visit"></i></i></div>
                  <div class="body">
                    <article class="ah-post">
                      <div class="p-head">
                        <span class="badge ${r.result == 'MET' ? 'met' : r.result == 'ABSENT' or r.result == 'REFUSED' ? 'fail' : ''}"><c:out value="${r.resultLabel}"/></span>
                        <b>현장 확인</b><span class="no">${t.visitNo}회째</span>
                        <span class="gap"></span>
                        <span class="who"><c:out value="${r.userNm}"/> <c:out value="${r.rankNm}"/></span>
                        <c:if test="${r.fromApp}"><span class="badge app">모바일 앱</span></c:if>
                        <div class="dd tl-more">
                          <button type="button" class="dd-toggle tl-more-btn" aria-label="이 기록 메뉴" title="확인서 PDF · 부서로 넘기기">⋯</button>
                          <div class="dd-menu">
                            <button type="button" class="pdf-btn">확인서 PDF</button>
                            <button type="button" class="to-transfer" data-record="${r.recordId}">부서로 넘기기</button>
                          </div>
                        </div>
                      </div>
                      <div class="p-memo">
                        <c:if test="${not empty r.content}"><p class="m-text"><c:out value="${r.content}"/></p></c:if>
                        <%-- [녹음 STT] 변환 대기 / 변환 중 / 변환 완료 / 변환 실패. 녹음이 없으면 줄을 그리지 않는다 --%>
                        <c:if test="${r.voiceState != 'NONE'}">
                          <c:choose>
                            <c:when test="${r.voiceState == 'DONE'}">
                              <details class="p-voice tl-tr">
                                <summary><i class="ah-i ah-i-mic" aria-hidden="true"></i><span class="vl">녹취록</span><span class="badge app">변환 완료</span><c:if test="${r.voiceTruncated}"><span class="badge warn">일부만 저장</span></c:if><span class="open">펼쳐 보기<i class="ah-i ah-i-down" aria-hidden="true"></i></span><span class="len">${fn:length(r.transcript)}자<c:if test="${not empty r.voiceLangText}"> · <c:out value="${r.voiceLangText}"/></c:if></span></summary>
                                <div class="tl-tr-note">AI 가 음성을 자동으로 받아 적은 내용입니다. 사람 이름 · 숫자 · 주소 · 지명이 틀릴 수 있으니 담당자가 내용을 확인한 뒤 활용해 주세요. (원본 음성은 보관하지 않습니다)<c:if test="${not empty r.transcriptModel}"> <span class="tl-tr-model">변환 모델 <c:out value="${r.transcriptModel}"/></span></c:if></div>
                                <c:if test="${r.voiceTruncated}"><div class="tl-tr-cut">녹취록이 너무 길어 앞부분만 저장되었습니다. 뒷부분 내용은 빠져 있습니다.</div></c:if>
                                <div class="tl-tr-body"><c:out value="${r.transcript}"/></div>
                              </details>
                            </c:when>
                            <c:otherwise>
                              <div class="p-voice"><i class="ah-i ah-i-mic" aria-hidden="true"></i><span class="vl">녹취록</span>
                                <c:choose>
                                  <c:when test="${r.voiceState == 'QUEUED'}"><span class="badge warn">변환 대기</span><span class="msg">녹음을 받아 변환 순서를 기다리는 중입니다. 잠시 뒤 새로고침해 주세요.</span></c:when>
                                  <c:when test="${r.voiceState == 'PROCESSING'}"><span class="badge warn">변환 중</span><span class="msg">녹음을 녹취록으로 바꾸는 중입니다. 잠시 뒤 새로고침해 주세요.</span></c:when>
                                  <c:otherwise><span class="badge fail">변환 실패</span><span class="msg"><c:out value="${r.voiceErrorText}"/> · 앱에 남은 녹음으로 다시 보낼 수 있습니다 (7일 보관)</span></c:otherwise>
                                </c:choose>
                              </div>
                            </c:otherwise>
                          </c:choose>
                        </c:if>
                        <c:if test="${np == 0}"><div class="p-nophoto"><i class="ah-i ah-i-image-off-sm" aria-hidden="true"></i>사진 없음</div></c:if>
                      </div>
                      <%-- 사진 묶음 : 1장 = 크게, 2장 = 반반, 3장 이상 = 대표 1 + 오른쪽 2 (4장째부터는 "+N장 더 보기") --%>
                      <c:if test="${np > 0}">
                        <div class="p-photos n${np > 3 ? 3 : np}">
                          <c:forEach var="p" items="${r.photos}" varStatus="ps">
                            <c:url var="photoUrl" value="/api/mobile/photo.do"><c:param name="photoId" value="${p.photoId}"/></c:url>
                            <a class="ph${ps.index >= 3 ? ' more-hidden' : ''}" href="${photoUrl}" target="_blank" rel="noopener" data-label="<c:out value='${p.label}'/>" data-at="<c:out value='${p.createdAt}'/>" data-src="${r.fromApp ? '모바일 앱' : '웹'}">
                              <img src="${photoUrl}" alt="<c:out value='${empty p.label ? "현장 사진" : p.label}'/>" loading="lazy" onerror="this.style.display='none'">
                              <c:if test="${not empty p.label and not (ps.index == 2 and np > 3)}"><span class="lab"><c:out value="${p.label}"/></span></c:if>
                              <c:if test="${ps.index == 2 and np > 3}"><span class="more">+${np - 3}장 더 보기</span></c:if>
                            </a>
                          </c:forEach>
                        </div>
                      </c:if>
                      <%-- 확인 결과 : 현장 체크 · 새로 발견 · 점수 보정 (+ 모바일 앱 기록의 거주자 상태 · 항목 점수 · 필요한 지원) --%>
                      <c:if test="${not empty r.checks or not empty r.added or (r.scoreAdj != null and r.scoreAdj != 0) or not empty r.residentStatus or not empty r.scores or not empty r.supports}">
                        <div class="p-result"><div class="rows">
                          <c:if test="${not empty r.checks}"><div class="row chk-row-v"><span class="k">현장 체크</span><span class="v">
                            <c:forEach var="ck" items="${r.checks}"><span class="chip ${ck.value == 'Y' ? 'yes' : ck.value == 'N' ? 'no' : 'unk'}" title="${ck.value == 'Y' ? '맞음' : ck.value == 'N' ? '아님' : '판단 어려움'}">${ck.value == 'Y' ? '✓ ' : ck.value == '?' ? '? ' : ''}<c:out value="${empty factorLabels[ck.key] ? ck.key : factorLabels[ck.key]}"/></span></c:forEach>
                          </span></div></c:if>
                          <c:if test="${not empty r.added}"><div class="row add-row-v"><span class="k">새로 발견</span><span class="v">
                            <c:forEach var="ad" items="${r.added}"><span class="chip add">+ <c:out value="${ad}"/></span></c:forEach>
                          </span></div></c:if>
                          <c:if test="${r.scoreAdj != null and r.scoreAdj != 0}"><div class="row"><span class="k">점수 보정</span><span class="v strong">${r.scoreAdj > 0 ? '+' : ''}${r.scoreAdj}<c:if test="${t.scoreBefore != null}"><span class="sep">·</span>취약도 ${t.scoreBefore} → ${t.scoreAfter}</c:if></span></div></c:if>
                          <c:if test="${not empty r.residentStatus}"><div class="row"><span class="k">거주자 상태</span><span class="v strong tl-res--${r.residentStatus}"><c:out value="${r.residentStatus}"/></span></div></c:if>
                          <c:if test="${not empty r.scores}"><div class="row"><span class="k">항목 점수</span><span class="v"><c:out value="${r.scoreText}"/> <span class="muted">(1 양호 ~ 5 위험)</span></span></div></c:if>
                          <c:if test="${not empty r.supports}"><div class="row"><span class="k">필요한 지원</span><span class="v"><c:forEach var="sp" items="${r.supports}" varStatus="sps"><c:out value="${sp}"/>${sps.last ? '' : ' · '}</c:forEach></span></div></c:if>
                        </div></div>
                      </c:if>
                    </article>
                  </div>
                </li>
              </c:otherwise>
            </c:choose>
          </c:forEach>
        </ol>
        <c:if test="${empty d.records}"><div class="card empty ah-empty">아직 현장 확인 기록이 없습니다. 위 [현장 확인 결과 입력]으로 첫 기록을 남기세요.</div></c:if>
        <p class="tl-none muted" id="tlNone" style="display:none">조건에 맞는 기록이 없습니다.</p>
      </section>

      <%-- ===== 오른쪽 : 건물 기준 정보 ===== --%>
      <aside class="ah-side">
        <%-- 사전 탐지 요인 결과 : 현장 체크가 있는 가장 최근 기록 기준 (맞음 / 아님 / 판단 어려움 / 체크 전) --%>
        <div class="ah-card">
          <%-- 예전 기록은 요인 키(지하층 · 침수 …)로 체크해서 지금 영역 키(거처 특성 …)와 안 맞을 수 있다 → 맞춰진 칸이 있을 때만 기준 날짜를 적는다 --%>
          <c:set var="chkHit" value="0"/>
          <c:forEach var="it" items="${d.scoreItems}"><c:if test="${it.hit and not empty lastChk and not empty lastChk.checks[it.key]}"><c:set var="chkHit" value="${chkHit + 1}"/></c:if></c:forEach>
          <div class="c-head"><h3>사전 탐지 요인</h3><c:if test="${chkHit > 0}"><small><c:out value="${fn:substring(lastChk.visitedAt, 5, 10)}"/> 현장 체크 기준</small></c:if></div>
          <c:set var="hitN" value="0"/>
          <c:forEach var="it" items="${d.scoreItems}"><c:if test="${it.hit}">
            <c:set var="hitN" value="${hitN + 1}"/>
            <c:set var="cv" value="${empty lastChk ? '' : lastChk.checks[it.key]}"/>
            <div class="f-item ${cv == 'N' ? 'is-no' : ''}"><span class="nm"><c:out value="${empty factorLabels[it.key] ? it.label : factorLabels[it.key]}"/></span>
              <c:choose>
                <c:when test="${cv == 'Y'}"><span class="pill yes"><i class="ah-i ah-i-check" aria-hidden="true"></i>맞음</span></c:when>
                <c:when test="${cv == 'N'}"><span class="pill">아님</span></c:when>
                <c:when test="${cv == '?'}"><span class="pill unk">판단 어려움</span></c:when>
                <c:otherwise><span class="pill">체크 전</span></c:otherwise>
              </c:choose>
            </div>
          </c:if></c:forEach>
          <c:if test="${hitN == 0}"><p class="c-none">현재 기준으로 해당하는 요인이 없습니다.</p></c:if>
          <c:if test="${not empty lastChk and not empty lastChk.added}">
            <div class="f-new"><span>현장에서 새로 발견</span>
              <div class="chips"><c:forEach var="ad" items="${lastChk.added}"><span class="chip add">+ <c:out value="${ad}"/></span></c:forEach></div>
            </div>
          </c:if>
        </div>

        <%-- 사진 전체 : 누르면 크게 보기 (모든 기록의 사진을 이어서). 없으면 안내 --%>
        <div class="ah-card">
          <div class="c-head"><h3>사진<c:if test="${photoCnt > 0}"> ${photoCnt}장</c:if></h3><c:if test="${photoCnt > 0}"><button type="button" class="c-link" id="btnAllPhotos">모두 크게 보기 ›</button></c:if></div>
          <c:choose>
            <c:when test="${photoCnt > 0}">
              <div class="ph-grid" id="allPhotos">
                <c:forEach var="r" items="${d.records}"><c:forEach var="p" items="${r.photos}">
                  <c:url var="photoUrl" value="/api/mobile/photo.do"><c:param name="photoId" value="${p.photoId}"/></c:url>
                  <a class="ph" href="${photoUrl}" target="_blank" rel="noopener" data-rec="rec-${r.recordId}" title="<c:out value='${empty p.label ? "현장 사진" : p.label}'/>"><img src="${photoUrl}" alt="<c:out value='${empty p.label ? "현장 사진" : p.label}'/>" loading="lazy" onerror="this.style.display='none'"></a>
                </c:forEach></c:forEach>
              </div>
            </c:when>
            <c:otherwise>
              <div class="ph-empty"><i class="ah-i ah-i-image-off" aria-hidden="true"></i><b>아직 사진이 없어요</b><span>모바일 앱으로 현장 확인을 저장하면 찍은 사진이 여기에 모여요.</span></div>
            </c:otherwise>
          </c:choose>
        </div>

        <div class="ah-card">
          <div class="c-head"><h3>인수인계 메모</h3><button type="button" class="c-link muted-link" id="btnMemo">+ 추가</button></div>
          <c:forEach var="m" items="${d.memos}">
            <div class="ah-memo"><b><c:out value="${m.fromNm}"/><c:if test="${not empty m.toNm}"> → <c:out value="${m.toNm}"/> <c:out value="${m.toRank}"/></c:if> · <c:out value="${m.createdAt}"/></b><p><c:out value="${m.memo}"/></p></div>
          </c:forEach>
          <c:if test="${empty d.memos}"><p class="c-none">인수인계 메모가 없습니다.</p></c:if>
          <form id="memoForm" method="post" action="${ctx}/archivememo.do" style="display:none">
            <input type="hidden" name="bldId" value="${b.bldId}">
            <select class="field" name="toUserId" id="memoTo" style="height:36px;margin-bottom:8px">
              <option value="">받는 담당자 (선택)</option>
              <c:forEach var="u" items="${users}"><c:if test="${u.userId != me.userId}"><option value="${u.userId}"><c:out value="${u.userNm}"/> <c:out value="${u.rankNm}"/> · <c:out value="${u.deptNm}"/></option></c:if></c:forEach>
            </select>
            <textarea class="field" name="memo" id="memoText" rows="3" maxlength="500" placeholder="예) 배수구 막힘은 주택과에 사진과 함께 전달했습니다. (500자까지)" style="height:auto;padding:8px 12px"></textarea>
            <div class="f-foot" style="margin-top:8px"><button type="button" class="btn btn-line btn-sm" data-close="#memoForm">취소</button><button type="submit" class="btn btn-primary btn-sm">저장</button></div>
          </form>
          <button type="button" class="ah-btn block" id="btnHandover">담당자 변경</button>
        </div>
      </aside>
    </div>
  </div>
</div>

<%-- 사진 크게 보기 (W05-N-1) : 왼쪽 = 큰 사진 + 사진 줄, 오른쪽 = 그 사진이 속한 기록. archive-detail.js 가 채운다 --%>
<div class="ah-viewer" id="phViewer" role="dialog" aria-modal="true" aria-label="사진 크게 보기" hidden>
  <div class="v-box">
    <div class="v-stage">
      <div class="v-top"><b id="vLabel"></b><span id="vCount"></span><span class="gap"></span><a id="vOrig" href="#" target="_blank" rel="noopener"><i class="ah-i ah-i-ext" aria-hidden="true"></i>원본 보기</a></div>
      <div class="v-photo">
        <img id="vImg" alt="">
        <button type="button" class="v-nav prev" id="vPrev" aria-label="이전 사진"><i class="ah-i ah-i-left" aria-hidden="true"></i></button>
        <button type="button" class="v-nav next" id="vNext" aria-label="다음 사진"><i class="ah-i ah-i-right" aria-hidden="true"></i></button>
      </div>
      <div class="v-strip"><div class="thumbs" id="vThumbs"></div><span class="gap"></span><span class="hint">← → 키로 넘겨 보기</span></div>
    </div>
    <div class="v-side">
      <div class="v-head"><b id="vWhen"></b><span class="gap"></span><button type="button" class="v-x" id="vClose" aria-label="닫기"><i class="ah-i ah-i-x" aria-hidden="true"></i></button></div>
      <div class="v-visit"><span id="vBadge"></span><span id="vHead"></span></div>
      <hr>
      <div id="vMemoWrap"><span class="k">관찰 메모</span><p id="vMemo"></p><button type="button" class="v-voice" id="vVoice"><i class="ah-i ah-i-mic" aria-hidden="true"></i>녹취록 펼쳐 보기</button></div>
      <hr id="vMemoHr">
      <span class="k" id="vThis"></span>
      <p class="v-at" id="vAt"></p>
      <div id="vChkWrap"><span class="k">현장 체크</span><div class="v-chips" id="vChips"></div></div>
      <span class="gap-v"></span>
      <div class="v-btns"><button type="button" class="ah-btn" id="vGoTl">타임라인에서 보기</button><button type="button" class="ah-btn pdf-btn">확인서 PDF</button></div>
    </div>
  </div>
</div>

<%-- 재확인 요청 = 현장확인 리스트에 담기 (POST fieldadditems.do) --%>
<form id="addItemsForm" method="post" action="${ctx}/fieldadditems.do" style="display:none">
  <input type="hidden" name="listId" id="addListId"><input type="hidden" name="factorIds" value="${empty d.factor ? '' : d.factor.factorId}">
</form>

<script src="${ctx}/resources/js/common.js"></script>
<script src="${ctx}/resources/js/archive-detail.js"></script>
<script src="${ctx}/resources/js/ai-report.js"></script>
</body>
</html>
