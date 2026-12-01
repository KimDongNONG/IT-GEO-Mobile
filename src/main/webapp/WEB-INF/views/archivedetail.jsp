<%@ page language="java" contentType="text/html; charset=UTF-8" pageEncoding="UTF-8"%>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<%@ taglib prefix="fn" uri="jakarta.tags.functions" %>
<%--
  05 건물 확인 이력 (= 보관함 상세, 피그마 05 그대로). ArchiveController.detail → d(ArchiveDetailTO)
  (2026-11-29 1안 "같은 틀, 덜어내기" 반영)
  상단 : 건물 이름 · 주소 / 점수 한 줄(환산 → 보정, 회색 산식 · 저장 정보) / 정보 한 줄(담당자 · 최근 확인 · 확인 횟수 · 이관) · [지도에서 보기][재확인 요청][부서로 넘기기]
  가운데 : [현장 확인 결과 입력] 폼 + 사전 탐지 요인 칩(최근 현장 체크 기준, 한 번만)
          + 확인 이력 타임라인 (survey_record 최신순 = 최근이 위, 이 칸만 스크롤. [전체][면담][부재 · 거부] 필터는 JS, 카드 ⋯ 메뉴 = 확인서 PDF · 부서로 넘기기)
  오른쪽 : [AI 현장 확인보고서 생성] (맨 위) · 진행 상황 · 인수인계 메모
--%>
<c:set var="pageTitle" value="건물 확인 이력"/>
<c:set var="pageCss" value="pages"/>
<c:set var="activeMenu" value="archive"/>
<c:set var="ctx" value="${pageContext.request.contextPath}"/>
<c:set var="b" value="${d.building}"/>
<c:set var="title" value="${fn:substringAfter(fn:replace(b.addr, '서울특별시 ', ''), '구 ')} ${empty b.bldNm ? b.useNm : b.bldNm}"/>
<c:set var="me" value="${sessionScope.loginMember}"/>
<!DOCTYPE html>
<html lang="ko">
<%@ include file="/WEB-INF/views/include/head.jspf" %>
<body>
<%@ include file="/WEB-INF/views/include/header.jspf" %>

<%-- AI 보고서 스크립트가 읽는 값 (ai-report.js) --%>
<c:set var="recCnt" value="${fn:length(d.records)}"/>
<%-- data-from · data-to = AI 보고서 기간 (현장조사이력 중 가장 오래된 날 ~ 가장 최근 날) --%>
<div class="page page-scroll ad-page" id="adPage" data-bld="${b.bldId}" data-place="<c:out value='${title}'/>" data-rec-cnt="${recCnt}"
     data-from="${d.reportFrom}" data-to="${d.reportTo}">
  <div class="crumb"><a href="${ctx}/archive.do">보관함</a> › <c:out value="${title}"/></div>
  <c:if test="${not empty msg}"><div class="flash"><c:out value="${msg}"/></div></c:if>

  <%-- ===== 상단 ===== --%>
  <div class="card ad-head">
    <div class="ad-head-top">
      <div>
        <%-- 1안(2026-11-29) : 제목은 이름만. 점수 · 산식 · 저장 정보는 아래 한 줄로, 진행 상태는 오른쪽 "진행 상황"으로 --%>
        <h1><c:out value="${title}"/></h1>
        <div class="sub"><c:out value="${b.addr}"/> · <c:out value="${empty b.useNm ? '용도 미상' : b.useNm}"/>
          <c:if test="${b.grndFlr != null}"> · 지상 ${b.grndFlr}층</c:if><c:if test="${b.ugrndFlr != null and b.ugrndFlr > 0}"> / 지하 ${b.ugrndFlr}층</c:if>
        </div>
        <%-- "취약도 82 → 84  현장 보정 +2" + 회색 "11-12 "보관함 이름"에 저장". 2026-11-30 다예 : "B 환산" · "기존" · "원점수" 뺌, "B 폭우" → "폭우" · 한파 저장분은 "한파"  --%>
        <div class="ad-score-line">
          <b>취약도 ${d.savedScore}<c:if test="${d.scoreAdj != 0}"> → ${d.adjustedScore}</c:if></b>
          <c:if test="${d.scoreAdj != 0}"><span class="ad-adj">현장 보정 ${d.adjText}</span></c:if>
          <small class="muted"><c:if test="${not empty d.factor}"><c:choose><c:when test="${d.factor.scoreModel == 'b' and d.factor.rainBasis}"><span title="폭우 시나리오 기준 점수로 저장 (기본 점수와 기준이 다릅니다)">폭우</span> · </c:when><c:when test="${d.factor.scoreModel == 'b' and d.factor.coldBasis}"><span title="기본 점수 + 한파 현장확인 표시로 저장">한파</span> · </c:when></c:choose>${fn:length(d.factor.evaluatedAt) >= 10 ? fn:substring(d.factor.evaluatedAt, 5, 10) : d.factor.evaluatedAt} "<c:out value="${d.factor.title}"/>"에 저장</c:if><c:if test="${empty d.factor}">보관함에 없는 건물 · 지금 기준 점수</c:if></small>
        </div>
        <%-- 정보 한 줄 : 값이 없는 칸은 쓰지 않는다 --%>
        <div class="ad-meta">
          <c:if test="${not empty d.lastUserNm}"><span>담당자 <b><c:out value="${d.lastUserNm}"/> <c:out value="${d.lastRankNm}"/></b></span></c:if>
          <c:if test="${not empty d.lastCheckedAt}"><span>최근 확인 <b><c:out value="${fn:length(d.lastCheckedAt) >= 16 ? fn:substring(d.lastCheckedAt, 5, 16) : d.lastCheckedAt}"/></b></span></c:if>
          <span>확인 <b>${d.checkCnt}회</b></span>
          <c:if test="${not empty d.transfers}"><span>이관 <b><c:out value="${d.transfers[0].deptNm}"/></b> (${d.transfers[0].status == 'REPLIED' ? '회신 완료' : '회신 대기'})</span></c:if>
        </div>
      </div>
      <div class="right">
        <a class="btn btn-line" href="${ctx}/map.do?bldId=${b.bldId}">지도에서 보기</a>
        <div class="dd" id="recheckDd">
          <button type="button" class="btn btn-line dd-toggle" ${empty d.factor ? 'disabled title="보관함에 없는 건물입니다"' : ''}>재확인 요청 ▾</button>
          <div class="dd-menu">
            <div class="dd-head">방문 리스트에 담기<b><c:out value="${title}"/></b></div>
            <c:forEach var="s" items="${surveys}">
              <button type="button" class="to-survey" data-id="${s.surveyId}"><c:out value="${s.title}"/>에 담기<small><c:out value="${s.firstAddr}"/> · ${s.itemCnt}건</small></button>
            </c:forEach>
            <button type="button" class="to-survey new" data-id="0">+ 새 방문 리스트 만들어 담기</button>
          </div>
        </div>
        <button type="button" class="btn btn-primary" id="btnTransfer">부서로 넘기기</button>
      </div>
    </div>
  </div>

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
    <div class="f-row"><span>넘기는 내용</span><div class="muted" style="padding-top:8px">주소 · 건물 정보 · 현장 기록만 넘깁니다. 거주자 개인정보는 넘기지 않습니다.</div></div>
    <div class="f-foot"><button type="button" class="btn btn-line" data-close="#transferForm">취소</button><button type="submit" class="btn btn-primary">넘기기</button></div>
  </form>

  <div class="ad-grid">
    <%-- ===== 가운데 : 타임라인 ===== --%>
    <section>
      <div class="ad-sec-head">
        <h2>확인 이력 타임라인</h2>
        <button type="button" class="btn btn-primary btn-sm ad-add" id="btnCheckForm">＋ 현장 확인 결과 입력</button>
        <div class="seg" id="tlFilter">
          <button type="button" data-f="all" class="on">전체</button>
          <button type="button" data-f="met">면담</button>
          <button type="button" data-f="fail">부재 · 거부</button>
        </div>
      </div>

      <%-- 사전 탐지 요인 : 카드마다 반복하지 않고 여기 한 번만. 칩 상태 = 현장 체크가 있는 가장 최근 기록 기준 (맞음 ✓ 초록 / 아님 취소선 / 판단 어려움 주황 점선) --%>
      <c:remove var="lastChk"/>
      <c:forEach var="r" items="${d.records}"><c:if test="${empty lastChk and not empty r.checks}"><c:set var="lastChk" value="${r}"/></c:if></c:forEach>
      <c:if test="${not empty d.detectedText}">
        <div class="ad-factors">
          <span class="lbl">사전 탐지 요인</span>
          <c:set var="chkHit" value="0"/>
          <c:forEach var="it" items="${d.scoreItems}"><c:if test="${it.hit}">
            <c:set var="cv" value="${empty lastChk ? '' : lastChk.checks[it.key]}"/>
            <c:if test="${not empty cv}"><c:set var="chkHit" value="${chkHit + 1}"/></c:if>
            <span class="fchip ${cv == 'Y' ? 'yes' : cv == 'N' ? 'no' : cv == '?' ? 'unk' : ''}" title="${cv == 'Y' ? '현장 체크 : 맞음' : cv == 'N' ? '현장 체크 : 아님' : cv == '?' ? '현장 체크 : 판단 어려움' : '현장 체크 전'}">${cv == 'Y' ? '✓ ' : ''}<c:out value="${empty factorLabels[it.key] ? it.label : factorLabels[it.key]}"/></span>
          </c:if></c:forEach>
          <%-- 예전 기록은 요인 키(지하층 · 침수 …)로 체크해서 지금 영역 키(거처 특성 …)와 안 맞을 수 있다 → 맞춰진 칩이 있을 때만 기준 날짜를 적는다 --%>
          <c:if test="${chkHit > 0}"><small class="muted">최근 현장 체크 <c:out value="${fn:substring(lastChk.visitedAt, 5, 10)}"/> 기준</small></c:if>
        </div>
      </c:if>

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

      <%-- 기록이 쌓여도 페이지는 늘어나지 않고 이 칸만 스크롤 (높이는 archive-detail.js 가 화면에 맞춤) --%>
      <div class="tl-scroll" id="tlScroll">
      <div class="timeline" id="timeline">
        <c:forEach var="r" items="${d.records}" varStatus="s">
          <%-- 기록 카드 (1안) : 왼쪽 = 날짜 · 연도·시각 · 방문 결과 칩 / 오른쪽 = 담당자 · 모바일 앱 → 관찰 메모 → 사진 → 현장 체크 칩 → (있을 때만) 이관. 빈 항목은 그리지 않는다 --%>
          <div class="tl-item" data-result="${r.result}">
            <i class="tl-dot ${s.first ? 'on' : ''}"></i>
            <div class="card tl-card">
              <div class="tl-when">
                <b><c:out value="${fn:substring(r.visitedAt, 5, 10)}"/></b>
                <small><c:out value="${fn:substring(r.visitedAt, 0, 4)}"/> · <c:out value="${fn:substring(r.visitedAt, 11, 16)}"/></small>
                <span class="rchip ${r.result == 'MET' ? 'met' : ''}"><c:out value="${r.resultLabel}"/></span>
              </div>
              <div class="tl-main">
              <div class="tl-head"><span class="muted"><c:if test="${s.first}">최근 확인 · </c:if>담당자 <c:out value="${r.userNm}"/> <c:out value="${r.rankNm}"/></span><c:if test="${r.fromApp}"><span class="tl-src">모바일 앱</span></c:if>
                <div class="dd tl-more">
                  <button type="button" class="dd-toggle tl-more-btn" aria-label="이 기록 메뉴" title="확인서 PDF · 부서로 넘기기">⋯</button>
                  <div class="dd-menu">
                    <button type="button" class="pdf-btn">확인서 PDF</button>
                    <button type="button" class="to-transfer" data-record="${r.recordId}">부서로 넘기기</button>
                  </div>
                </div>
              </div>
              <c:if test="${not empty r.content}"><p class="tl-memo"><c:out value="${r.content}"/></p></c:if>
              <c:if test="${not empty r.photos}">
                <div class="tl-photos">
                  <c:forEach var="p" items="${r.photos}">
                    <c:url var="photoUrl" value="/api/mobile/photo.do"><c:param name="photoId" value="${p.photoId}"/></c:url>
                    <a href="${photoUrl}" target="_blank" rel="noopener" title="<c:out value='${empty p.label ? "현장 사진" : p.label}'/>"><img src="${photoUrl}" alt="<c:out value='${empty p.label ? "현장 사진" : p.label}'/>" loading="lazy"></a>
                  </c:forEach>
                </div>
              </c:if>
              <c:if test="${not empty r.checks or not empty r.added}">
                <div class="tl-checks">
                  <c:forEach var="ck" items="${r.checks}">
                    <span class="fchip ${ck.value == 'Y' ? 'yes' : ck.value == 'N' ? 'no' : 'unk'}" title="${ck.value == 'Y' ? '맞음' : ck.value == 'N' ? '아님' : '판단 어려움'}">${ck.value == 'Y' ? '✓ ' : ''}<c:out value="${empty factorLabels[ck.key] ? ck.key : factorLabels[ck.key]}"/></span>
                  </c:forEach>
                  <c:forEach var="ad" items="${r.added}"><span class="fchip add" title="새로 발견한 요인">+ <c:out value="${ad}"/></span></c:forEach>
                </div>
              </c:if>
              <c:if test="${not empty r.residentStatus or not empty r.scores or not empty r.supports or r.voiceState != 'NONE' or (r.scoreAdj != null and r.scoreAdj != 0)}">
              <dl>
                <c:if test="${not empty r.residentStatus}"><dt>거주자 상태</dt><dd><b class="tl-res tl-res--${r.residentStatus}"><c:out value="${r.residentStatus}"/></b></dd></c:if>
                <c:if test="${not empty r.scores}"><dt>항목 점수</dt><dd><c:out value="${r.scoreText}"/> <span class="muted">(1 양호 ~ 5 위험)</span></dd></c:if>
                <c:if test="${not empty r.supports}"><dt>필요한 지원</dt><dd><c:forEach var="sp" items="${r.supports}" varStatus="ss"><c:out value="${sp}"/>${ss.last ? '' : ' · '}</c:forEach></dd></c:if>
                <%-- [녹음 STT] 변환 대기 / 변환 중 / 변환 완료 / 변환 실패 (DB 상태 그대로). 녹음이 없으면 줄을 그리지 않는다 (1안 : 빈 항목 안 그림) --%>
                <c:if test="${r.voiceState != 'NONE'}"><dt>녹취록</dt><dd>
                  <c:choose>
                    <c:when test="${r.voiceState == 'DONE'}"><details class="tl-tr"><summary><span class="tl-stt tl-stt--done">변환 완료</span><c:if test="${r.voiceTruncated}"> <span class="tl-stt tl-stt--fail">일부만 저장</span></c:if> 녹취록 보기 (${fn:length(r.transcript)}자<c:if test="${not empty r.voiceLangText}"> · <c:out value="${r.voiceLangText}"/></c:if>)</summary><div class="tl-tr-note">AI 가 음성을 자동으로 받아 적은 내용입니다. 사람 이름 · 숫자 · 주소 · 지명이 틀릴 수 있으니 담당자가 내용을 확인한 뒤 활용해 주세요. (원본 음성은 보관하지 않습니다)<c:if test="${not empty r.transcriptModel}"> <span class="tl-tr-model">변환 모델 <c:out value="${r.transcriptModel}"/></span></c:if></div><c:if test="${r.voiceTruncated}"><div class="tl-tr-cut">녹취록이 너무 길어 앞부분만 저장되었습니다. 뒷부분 내용은 빠져 있습니다.</div></c:if><div class="tl-tr-body"><c:out value="${r.transcript}"/></div></details></c:when>
                    <c:when test="${r.voiceState == 'QUEUED'}"><span class="tl-stt tl-stt--wait">변환 대기</span> <span class="tl-stt-msg">녹음을 받아 변환 순서를 기다리는 중입니다. 잠시 뒤 새로고침해 주세요.</span></c:when>
                    <c:when test="${r.voiceState == 'PROCESSING'}"><span class="tl-stt tl-stt--wait">변환 중</span> <span class="tl-stt-msg">녹음을 녹취록으로 바꾸는 중입니다. 잠시 뒤 새로고침해 주세요.</span></c:when>
                    <c:when test="${r.voiceState == 'FAILED'}"><span class="tl-stt tl-stt--fail">변환 실패</span> <span class="tl-stt-msg"><c:out value="${r.voiceErrorText}"/> · 앱에 남은 녹음으로 다시 보낼 수 있습니다 (7일 보관)</span></c:when>
                  </c:choose>
                </dd></c:if>
                <c:if test="${r.scoreAdj != null and r.scoreAdj != 0}"><dt>점수 보정</dt><dd>${r.scoreAdj > 0 ? '+' : ''}${r.scoreAdj}</dd></c:if>
              </dl>
              </c:if>
              <c:if test="${not empty r.transferDept}"><div class="tl-transfer">이관 · <b><c:out value="${r.transferDept}"/> <c:out value="${r.transferReq}"/></b> (<c:out value="${r.transferAt}"/> ${r.transferStatus == 'REPLIED' ? '회신' : '전달'})</div></c:if>
              </div>
            </div>
          </div>
        </c:forEach>
        <c:if test="${empty d.records}"><div class="card empty">아직 현장 확인 기록이 없습니다. 위 [현장 확인 결과 입력]으로 첫 기록을 남기세요.</div></c:if>
        <p class="tl-none muted" id="tlNone" style="display:none">조건에 맞는 기록이 없습니다.</p>
      </div>
      </div>
    </section>

    <%-- ===== 오른쪽 ===== --%>
    <aside>
      <%-- AI 현장 확인보고서 (대시보드 보고서와 같은 흐름) : 형식 고르기 → 작성 중 알림 → 미리보기 창 → 다운로드 아이콘 = 서버 저장 (ai-report.js). 1안 : 오른쪽 맨 위 --%>
      <div class="ai-report-wrap">
        <div class="rep-notice" id="rpNotice" role="status" hidden><i class="spin" aria-hidden="true"></i><span id="rpNoticeTxt"></span></div>
        <button type="button" class="btn btn-primary btn-block ai-report-btn" id="btnAiReport"
          ${recCnt == 0 ? 'disabled title="현장조사이력이 있어야 보고서를 만들 수 있습니다"' : ''}>AI 현장 확인보고서 생성</button>
      </div>

      <div class="card">
        <h3>진행 상황</h3>
        <ul class="steps">
          <li class="${d.checkDone ? 'done' : ''}"><b>현장 확인 완료</b><span><c:choose><c:when test="${d.checkDone}"><c:out value="${d.lastCheckedAt}"/></c:when><c:when test="${not empty d.outcomeLabel}"><c:out value="${d.outcomeLabel}"/> (<c:out value="${d.lastCheckedAt}"/>)</c:when><c:otherwise>아직 확인 전</c:otherwise></c:choose></span></li>
          <c:forEach var="t" items="${d.transfers}">
            <li class="done"><b><c:out value="${t.deptNm}"/> <c:out value="${t.reqType}"/></b><span><c:out value="${t.createdAt}"/> 전달 · <c:out value="${t.userNm}"/></span></li>
            <li class="${t.status == 'REPLIED' ? 'done' : ''}"><b>${t.status == 'REPLIED' ? '회신 완료' : '회신 대기'}</b></li>
          </c:forEach>
          <c:if test="${empty d.transfers}"><li><b>부서 이관 전</b><span>[부서로 넘기기]로 주소만 넘길 수 있어요</span></li></c:if>
        </ul>
        <p class="ad-note">사람에 대한 판단은 해당 부서가 합니다. 우리는 주소만 넘깁니다.</p>
      </div>
      <%-- "분석 반영" 카드는 위 점수 줄(환산 → 보정)과 겹쳐서 뺐다 (1안) --%>

      <div class="card">
        <div class="card-head"><h3>인수인계 메모</h3><button type="button" class="link-muted" id="btnMemo">+ 추가</button></div>
        <c:forEach var="m" items="${d.memos}">
          <div class="memo"><b><c:out value="${m.fromNm}"/><c:if test="${not empty m.toNm}"> → <c:out value="${m.toNm}"/> <c:out value="${m.toRank}"/></c:if> · <c:out value="${m.createdAt}"/></b><p><c:out value="${m.memo}"/></p></div>
        </c:forEach>
        <c:if test="${empty d.memos}"><p class="muted" style="font-size:13px;margin-bottom:10px">인수인계 메모가 없습니다.</p></c:if>
        <form id="memoForm" method="post" action="${ctx}/archivememo.do" style="display:none">
          <input type="hidden" name="bldId" value="${b.bldId}">
          <select class="field" name="toUserId" id="memoTo" style="height:36px;margin-bottom:8px">
            <option value="">받는 담당자 (선택)</option>
            <c:forEach var="u" items="${users}"><c:if test="${u.userId != me.userId}"><option value="${u.userId}"><c:out value="${u.userNm}"/> <c:out value="${u.rankNm}"/> · <c:out value="${u.deptNm}"/></option></c:if></c:forEach>
          </select>
          <textarea class="field" name="memo" id="memoText" rows="3" maxlength="500" placeholder="예) 배수구 막힘은 주택과에 사진과 함께 전달했습니다. (500자까지)" style="height:auto;padding:8px 12px"></textarea>
          <div class="f-foot" style="margin-top:8px"><button type="button" class="btn btn-line btn-sm" data-close="#memoForm">취소</button><button type="submit" class="btn btn-primary btn-sm">저장</button></div>
        </form>
        <button type="button" class="btn btn-line btn-block" id="btnHandover">담당자 변경</button>
      </div>
    </aside>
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
