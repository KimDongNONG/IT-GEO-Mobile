/*
 * 추천받기 탭 (최종 시안 6안, 2026-11-26) : 현장 확인 리스트 만들기 화면(fieldedit.jsp)의 첫 번째 탭.
 *
 * 흐름
 *   기준일 · 방문 수 · 점수 기준 → [추천받기]
 *   → 서버(api/field/recommend.do)가 돌려준 추천을 오른쪽 표와 아래 지도에 표시     (여기까지 저장된 것은 없다)
 *   → [리스트 저장] → 확인 창 → [저장] → api/field/recommend/save.do → 목록 화면(fieldlist.do?open=)
 *
 * 지킬 것
 *   - 브라우저는 추천 서버(FastAPI)를 직접 부르지 않는다. 늘 우리 웹 서버를 거친다.
 *   - 방문 순서 · 우선순위 · 사유 · 직선거리는 서버가 준 값을 그대로 보여 준다. 여기서 다시 계산하지 않는다.
 *   - 이동시간 : 실제 경로(api/field/walk.do, TMAP)를 받으면 그 값. 못 받으면(키 없음 · 실패) 직선거리 추정값을 "약 N분 (직선 추정)" 으로 (2026-11-29 다예).
 *     추정 = 직선거리 × 1.3(도로 보정) ÷ 평균속도(도보 4 · 대중교통 15 · 자동차 20 km/h), 03-2 와 같은 식
 *   - 조건을 바꾸면 앞서 받은 추천은 저장할 수 없다. 다시 추천받아야 한다.
 *   - 지도는 보조 표시다. 지도가 없거나 그리다 오류가 나도 추천 · 저장은 그대로 된다.
 *   - 직접 고르기 탭(field-edit.js)과 지도 한 장을 나눠 쓴다. 고른 건물은 서로 섞이지 않는다.
 */
window.FieldRecommend = (function () {
  var FM = window.FieldMap;
  var WEEKDAYS = ['일', '월', '화', '수', '목', '금', '토'];
  var SCENARIO_SHORT = { base: '기본', rain: '폭우', cold: '한파' };
  var FLASH_KEY = 'itgeo.fieldlist.saved';      // 저장 뒤 목록 화면에 띄울 안내 (fieldlist.jsp 가 읽고 지운다)

  /* 추천 사유 표시 : 추천 서버의 선정 단계(pickStep C1 ~ C5)를 짧은 말로 옮긴 것. 문장은 서버가 준 reason 을 쓴다 */
  var WHY_BY_STEP = {
    C1: { key: 'anchor', label: '기준 건물' },
    C2: { key: 'near',   label: '기준 건물 근처' },
    C3: { key: 'same',   label: '같은 구역' },
    C4: { key: 'near',   label: '근처 · 다른 구역' },
    C5: { key: 'fill',   label: '가까운 순 보충' }
  };
  var WHY_ICON = {
    anchor: '<svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="8"></circle><circle cx="12" cy="12" r="2.5" fill="currentColor"></circle></svg>',
    near:   '<svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="8" stroke-dasharray="3 3"></circle><circle cx="12" cy="12" r="1.5" fill="currentColor"></circle></svg>',
    same:   '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 4l8 8-8 8-8-8z"></path></svg>',
    fill:   '<svg viewBox="0 0 24 24" aria-hidden="true"><path d="M5 12h14M12 5v14"></path></svg>'
  };
  var STATUS_ICON = {
    none:    '<svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="8"></circle></svg>',
    visited: '<svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="8"></circle><path d="M12 4a8 8 0 0 1 0 16z" fill="currentColor"></path></svg>'
  };
  var CALENDAR_ICON = '<svg class="ico" viewBox="0 0 24 24" aria-hidden="true"><rect x="3.5" y="5" width="17" height="15" rx="1"></rect><path d="M3.5 10h17M8 3v4M16 3v4"></path></svg>';

  var data = null;             // fieldedit.jsp 의 FE_DATA (보관함 건물 좌표)
  var result = null;           // 마지막으로 받은 추천 (저장할 때 token 과 건물 목록을 쓴다)
  var stale = false;           // 추천을 받은 뒤 조건이 바뀌었는가
  var saving = false;          // 저장 요청을 보내는 중인가 (두 번 보내지 않게)
  var routeSeq = 0;            // 늦게 온 경로 응답을 버리기 위한 번호
  var mapObjects = [];         // 지도에 그린 것 (다시 그리기 전에 지운다)
  var pinsByBld = {};          // 추천 건물 번호 핀 : bldId → { marker, order }
  var selectedBld = null;      // 표와 지도에서 지금 강조한 건물

  function esc(text) { return Common.esc(text); }

  // =====================================================================
  // 날짜 · 조건
  // =====================================================================

  function todayText() {
    var now = new Date();
    var month = now.getMonth() + 1, day = now.getDate();
    return now.getFullYear() + '-' + (month < 10 ? '0' : '') + month + '-' + (day < 10 ? '0' : '') + day;
  }

  /* '2026-12-01' → Date. 형식이 아니면 null */
  function parseDate(text) {
    var m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(text || '');
    return m ? new Date(Number(m[1]), Number(m[2]) - 1, Number(m[3])) : null;
  }

  /* '2026-12-01' → '12월 1일 (화)' */
  function dateLabel(text) {
    var date = parseDate(text);
    if (!date) return text || '';
    return (date.getMonth() + 1) + '월 ' + date.getDate() + '일 (' + WEEKDAYS[date.getDay()] + ')';
  }

  function showWeekday() {
    var date = parseDate($('#recDate').val());
    $('#recDow').text(date ? WEEKDAYS[date.getDay()] + '요일' : '');
  }

  /* 지금 화면에서 고른 조건 */
  function conditions() {
    var chosen = {
      targetDate: $('#recDate').val(),
      visitCount: Number($('#recCount').val()),
      scenario: String($('#recScenario .on').data('scenario'))
    };
    if ($('#recGu').length) chosen.sggCd = String($('#recGu').val());
    return chosen;
  }

  /* 지금 조건이 그 추천을 받을 때의 조건과 같은가 */
  function sameAsResult(chosen, r) {
    return chosen.targetDate === r.targetDate
      && chosen.visitCount === r.visitCountAsked
      && chosen.scenario === r.scenario
      && (chosen.sggCd === undefined || chosen.sggCd === r.sggCd);
  }

  /* 구청 계정 = 소속 구, 시청 계정 = 고른 구 */
  function currentGu() {
    if ($('#recGu').length) return String($('#recGu').val());
    return data.lockGu || data.gu || '11530';
  }

  function officeOf(gu) { return FM.GU_OFFICE[gu] || FM.GU_OFFICE['11530']; }

  /* 그 구의 내 보관함 건물. 같은 건물을 여러 기준으로 저장했어도 한 번만 */
  function archiveBuildings(gu) {
    var seen = {}, list = [];
    for (var i = 0; i < data.pick.length; i++) {
      var building = data.pick[i];
      if (building.sggCd && building.sggCd !== gu) continue;
      if (seen[building.bldId]) continue;
      seen[building.bldId] = true;
      list.push(building);
    }
    return list;
  }

  // =====================================================================
  // 조건 입력
  // =====================================================================

  function setVisitCount(count) {
    $('#recCount').val(count);
    var onButton = false;
    $('#recCountSeg button').each(function () {
      var on = Number($(this).data('count')) === count;
      $(this).toggleClass('on', on).attr('aria-pressed', on);
      if (on) onButton = true;
    });
    /* 버튼에 없는 수(1 · 2 · 7 ~ 10)는 [기타] 칸이 그 수를 보여 준다 */
    $('#recCountMore').val(onButton ? '' : String(count)).toggleClass('on', !onButton);
  }

  function setScenario(scenario) {
    $('#recScenario button').each(function () {
      var on = $(this).data('scenario') === scenario;
      $(this).toggleClass('on', on).attr('aria-pressed', on);
    });
  }

  /* 조건이 바뀔 때마다 : 추천 전이면 빈 표와 지도를 맞추고, 추천 뒤면 저장을 막는다 */
  function conditionsChanged() {
    showWeekday();
    closeConfirm();
    if (!result) {
      renderBefore();
      drawSafely();
      return;
    }
    setStale(!sameAsResult(conditions(), result));
  }

  function setStale(isStale) {
    stale = isStale;
    $('#recBox').toggleClass('stale', stale);
    $('#recRun').toggleClass('btn-primary', stale).toggleClass('btn-line', !stale);
    renderSaveRow();
  }

  // =====================================================================
  // 추천받기
  // =====================================================================

  function requestRecommendation() {
    var chosen = conditions();
    closeConfirm();
    routeSeq++;                                   // 앞 추천의 경로 응답은 버린다
    $('#recRun').prop('disabled', true).text('추천 계산 중…');

    Common.api('POST', 'api/field/recommend.do', chosen).done(function (response) {
      result = response;
      stale = !sameAsResult(conditions(), response);    // 계산하는 동안 조건을 또 바꿨을 수 있다
      selectedBld = null;
      renderResult();
      drawSafely();
      requestWalkRoute(response);
    }).fail(function (xhr) {
      /* 추천 서버가 꺼져 있거나 늦을 때 : 안내만 보여 준다. 직접 고르기 탭은 그대로 쓸 수 있다 */
      result = null;
      stale = false;
      selectedBld = null;
      var message = (xhr.responseJSON && xhr.responseJSON.msg) || '추천을 받지 못했습니다.';
      renderBefore('<div class="rec-empty" id="recError" role="alert">' + esc(message)
        + '<small>[보관함에서 직접 고르기] 탭에서는 그대로 리스트를 만들 수 있습니다.</small></div>');
      drawSafely();
    }).always(function () {
      $('#recRun').prop('disabled', false).text(result ? '다시 추천받기' : '추천받기');
    });
  }

  // =====================================================================
  // 화면 그리기 : 추천 전
  // =====================================================================

  var TABLE_HEAD = '<thead><tr><th>순서</th><th>건물 · 이동</th><th>추천 사유</th><th>우선순위</th><th>내 방문 상태</th><th class="r">점수</th></tr></thead>';

  /* 추천 전 (또는 추천을 받지 못했을 때) 오른쪽 : 빈 줄 + 안내 한 줄. message 를 주면 그 안내를 대신 보여 준다 */
  function renderBefore(messageHtml) {
    var count = Number($('#recCount').val()) || 5;
    var rows = '';
    for (var i = 1; i <= count; i++) {
      rows += '<tr class="ghost"><td><span class="num">' + i + '</span></td><td><i></i></td><td><i class="s"></i></td><td></td><td></td><td></td></tr>';
    }
    var message = messageHtml
      || '<div class="rec-hint" id="recHint">[추천받기]를 누르면 방문할 ' + count + '곳이<br>방문 순서대로 여기에 나옵니다.</div>';

    $('#recResult').html('<div class="rec-tablewrap rec-before"><table class="rec-table" aria-hidden="true">' + TABLE_HEAD
      + '<tbody>' + rows + '</tbody></table><div class="msg">' + message + '</div></div>');
    $('#recTitle').text('추천 결과');
    $('#recDraft').prop('hidden', true);
    $('#recHeadNote').text('추천 전');
    $('#recBox').removeClass('stale');
    $('#recRun').addClass('btn-primary').removeClass('btn-line');

    $('#recAfter').prop('hidden', true);
    $('#recScope, #recLeadSub').prop('hidden', false);
    $('#recArchiveCnt').text(archiveBuildings(currentGu()).length);
    $('#recTabCnt, .rec-tab-cnt').text('');
    renderSaveRow();
  }

  // =====================================================================
  // 화면 그리기 : 추천 뒤
  // =====================================================================

  /* 리스트 이름 : 서버(RecommendService.nextTitle)가 붙이는 이름과 같은 꼴. 같은 이름이 있으면 서버가 뒤에 번호를 붙인다 */
  function listTitle(r) { return '추천 방문 ' + r.targetDate + ' (' + r.scenarioLabel + ')'; }

  function renderResult() {
    var r = result;
    $('#recTitle').text(listTitle(r));
    $('#recDraft').prop('hidden', false);
    $('#recHeadNote').text(r.picks.length ? '번호 = 방문 순서 · 우선순위 = 후보 ' + r.candidateCount + '동 안의 순위' : '');
    $('#recBox').toggleClass('stale', stale);
    $('#recRun').toggleClass('btn-primary', stale).toggleClass('btn-line', !stale);
    $('#recTabCnt, .rec-tab-cnt').text(r.picks.length || '');

    $('#recResult').html(r.picks.length ? tableHtml(r) : emptyHtml(r));
    renderCounts(r);
    renderExcluded(r);
    renderNotes(r);
    $('#recScope, #recLeadSub').prop('hidden', true);
    $('#recAfter').prop('hidden', false);
    renderSaveRow();
  }

  function emptyHtml(r) {
    var why = r.notes.length ? r.notes[r.notes.length - 1] : '';
    return '<div class="rec-empty" id="recEmpty">추천할 건물이 없습니다.' + (why ? '<small>' + esc(why) + '</small>' : '') + '</div>';
  }

  function tableHtml(r) {
    var rows = '';
    for (var i = 0; i < r.picks.length; i++) rows += rowHtml(r.picks[i], r.startName, i === 0);
    return '<div class="rec-tablewrap"><table class="rec-table">' + TABLE_HEAD + '<tbody>' + rows + '</tbody></table></div>';
  }

  /* "서울특별시 구로구 개봉동 271-10" + "단독주택" → "개봉동 271-10 단독주택" */
  function buildingName(pick) { return Common.shortAddr(pick.addr) + ' ' + pick.title; }

  /* 추천 건물 한 줄 : 방문 순서 · 건물과 앞 지점에서의 거리 · 추천 사유 · 우선순위 · 내 방문 상태 · 저장 점수 */
  function rowHtml(pick, startName, isFirst) {
    var from = (isFirst ? startName : '이전 지점') + '에서 ';
    return '<tr class="rec-item" data-bld="' + esc(pick.bldId) + '" tabindex="0">'
      + '<td class="c-num"><span class="num">' + pick.visitOrder + '</span></td>'
      + '<td class="c-bld">'
      +   '<a href="' + Common.url('archivedetail.do?bldId=' + encodeURIComponent(pick.bldId)) + '" target="_blank" rel="noopener" title="건물 확인 이력 (새 창)">' + esc(buildingName(pick)) + '</a>'
      +   '<small class="addr" title="' + esc(pick.addr) + '">' + esc(pick.addr) + '</small>'
      +   '<small class="leg" data-from="' + esc(from) + '">' + esc(from) + '직선 ' + Number(pick.legKm).toFixed(1) + 'km</small>'
      + '</td>'
      + '<td class="c-why">' + whyHtml(pick) + '</td>'
      + '<td class="c-rank">' + pick.priorityRank + '위</td>'
      + '<td class="c-st">' + statusHtml(pick) + '</td>'
      + '<td class="c-sc" data-basis="' + esc(pick.scoreBasis || '') + '" title="' + esc((pick.scoreBasis || '') + ' 저장 점수') + '">' + pick.score + '</td>'
      + '</tr>';
  }

  function whyHtml(pick) {
    var step = String(pick.pickStep || '').slice(0, 2);
    var why = WHY_BY_STEP[step] || { key: 'fill', label: '추천' };
    var full = pick.reason + (pick.reasonDetail ? ' (' + pick.reasonDetail + ')' : '');
    return '<span class="rec-why ' + why.key + '" title="' + esc(full) + '">' + WHY_ICON[why.key] + esc(why.label) + '</span>';
  }

  /* 내 방문 상태 : 서버가 준 글자 그대로. 부재 이력이 있으면 횟수를 붙인다. 색만으로 구분하지 않게 모양(○ ◐)도 다르다 */
  function statusHtml(pick) {
    var visited = pick.outcome !== 'NONE';
    var label = pick.outcomeLabel;
    if (pick.absentCount > 0) label += (label.indexOf('부재') < 0 ? ' · 부재 ' : ' · ') + pick.absentCount + '회';
    var title = pick.lastVisitedAt ? '마지막 방문 ' + pick.lastVisitedAt : '방문 기록 없음';
    return '<span class="rec-st' + (visited ? ' visited' : '') + '" title="' + esc(title) + '">'
      + (visited ? STATUS_ICON.visited : STATUS_ICON.none) + esc(label) + '</span>';
  }

  /* 왼쪽 : 보관함 → 추천 가능 → 이번 추천 */
  function renderCounts(r) {
    var basis = SCENARIO_SHORT[r.scenario] || r.scenarioLabel;
    $('#recSummary').html(
      '<span>' + esc(basis) + ' 기준 보관함<b>' + r.archivedCount + '<small>동</small></b></span><i aria-hidden="true">›</i>'
      + '<span>추천 가능<b>' + r.candidateCount + '<small>동</small></b></span><i aria-hidden="true">›</i>'
      + '<span class="on">이번 추천<b>' + r.picks.length + '<small>곳</small></b></span>');
  }

  /* 왼쪽 : 추천에서 뺀 건물 (이유별 수) + 따로 확인할 건물 (방문 거부 · 조사 보류) */
  function renderExcluded(r) {
    var total = 0, shortParts = [], lines = '';
    for (var label in r.excludedCounts) {
      var count = r.excludedCounts[label];
      total += count;
      shortParts.push(esc(label.replace(/\s*\(.*\)\s*$/, '')) + ' ' + count);
      lines += '<li>' + esc(label) + ' : ' + count + '동</li>';
    }
    $('#recExcluded').prop('hidden', total === 0).prop('open', false);
    $('#recExcludedCap').html('<b>추천에서 뺀 건물 ' + total + '동</b> · ' + shortParts.join(' · '));

    var review = '';
    for (var i = 0; i < r.reviewNeeded.length; i++) {
      var item = r.reviewNeeded[i];
      review += '<li>' + esc(Common.shortAddr(item.addr)) + ' ' + esc(item.title) + ' · ' + esc(item.outcomeLabel)
        + (item.lastVisitedAt ? ' (' + esc(item.lastVisitedAt) + ' 방문)' : '') + '</li>';
    }
    $('#recExcludedBody').html('<ul>' + lines + '</ul>'
      + (review ? '<h4 id="recReview">따로 확인이 필요한 건물 ' + r.reviewNeeded.length + '동</h4><ul>' + review + '</ul>' : ''));
  }

  /* 왼쪽 : 추천 근거 (건물별 사유 원문 · 참고 사항 · 계산 방식 · 구역 중심 보기) */
  function renderNotes(r) {
    var reasons = '';
    for (var i = 0; i < r.picks.length; i++) {
      var pick = r.picks[i];
      reasons += '<li><b>' + pick.visitOrder + '. ' + esc(buildingName(pick)) + '</b>' + esc(pick.reason)
        + (pick.reasonDetail ? '<small>' + esc(pick.reasonDetail) + '</small>' : '') + '</li>';
    }
    var notes = '';
    for (var n = 0; n < r.notes.length; n++) notes += '<li>' + esc(r.notes[n]) + '</li>';
    if (r.picks.length) {
      notes += '<li>' + esc(r.startName) + ' 출발, 방문 순서대로 이은 직선거리 합 ' + Number(r.straightKmTotal).toFixed(1)
        + 'km. 직선거리이며 실제 도로 경로나 이동시간이 아닙니다.</li>';
    }
    if (r.algorithmName) notes += '<li>계산 방식 : ' + esc(r.algorithmName) + ' (' + esc(r.kmeansLibrary) + ')</li>';

    $('#recNotes').prop('open', false);
    $('#recNotesBody').html(
      (reasons ? '<ol class="rec-reasons">' + reasons + '</ol>' : '')
      + '<ul>' + notes + '</ul>'
      + (r.clusters.length ? '<label class="chk rec-cluster-chk"><input type="checkbox" id="recShowClusters"> 구역(군집) 중심을 지도에 표시</label>' : ''));
  }

  // =====================================================================
  // 저장 줄 · 확인 창 · 저장
  // =====================================================================

  function canSave() { return !!(result && result.picks.length && !stale && !saving); }

  function renderSaveRow() {
    var info;
    if (!result) {
      info = '<span class="rec-state">추천받은 뒤 저장할 수 있습니다.</span>';
    } else if (stale) {
      info = '<span class="rec-state warn" id="recStale">조건이 바뀌었습니다. [다시 추천받기]를 눌러야 저장할 수 있습니다.</span>';
    } else if (!result.picks.length) {
      info = '<span class="rec-state">저장할 추천 건물이 없습니다.</span>';
    } else {
      info = '<span><b>' + result.picks.length + '곳</b>방문</span>'
        + '<span><b>' + Number(result.straightKmTotal).toFixed(1) + 'km</b>직선 거리</span>'
        + '<span id="recWalkSum" title="직선거리 × 1.3 ÷ 도보 4km/h 로 추정한 값. 실제 경로(TMAP)를 받으면 바뀝니다"><b>약 ' + estMin(result.straightKmTotal, 'walk') + '분</b>도보 이동 (직선 추정)</span>'
        + '<span>' + CALENDAR_ICON + '<b>' + esc(dateLabel(result.targetDate).replace(/\s*\(.\)$/, '')) + '</b>일정 등록</span>';
    }
    $('#recSaveInfo').html(info);
    $('#recSave').prop('disabled', !canSave());
    if (!canSave()) closeConfirm();
  }

  function openConfirm() {
    if (!canSave()) return;
    var r = result;
    $('#recConfirmTitle').text('이 ' + r.picks.length + '곳을 저장할까요?');
    $('#recConfirmList').html(
      '<li>방문 리스트 「' + esc(listTitle(r)) + '」가 만들어지고, ' + esc(dateLabel(r.targetDate)) + ' 업무 캘린더에 들어갑니다.</li>'
      + '<li>저장한 뒤에도 리스트의 [편집]에서 고칠 수 있습니다.</li>');
    $('#recConfirmError').prop('hidden', true).text('');
    $('#recConfirm').prop('hidden', false);
    $('#recSave').attr('aria-expanded', 'true');
    $('#recConfirmOk').trigger('focus');
  }

  function closeConfirm() {
    if ($('#recConfirm').prop('hidden')) return;
    $('#recConfirm').prop('hidden', true);
    $('#recSave').attr('aria-expanded', 'false');
  }

  /* 확인 창의 [저장] 을 눌렀을 때만 온다 */
  function saveRecommendation() {
    if (!canSave()) return;
    var bldIds = [];
    for (var i = 0; i < result.picks.length; i++) bldIds.push(result.picks[i].bldId);

    /* 연달아 눌러도 요청이 한 번만 가게 바로 잠근다 (서버도 같은 추천을 두 번 저장하지 않는다) */
    saving = true;
    $('#recConfirmOk').prop('disabled', true).text('저장 중…');
    $('#recConfirmCancel, #recSave, #recRun').prop('disabled', true);
    $('#recConfirmError').prop('hidden', true);

    var saved = result;
    Common.api('POST', 'api/field/recommend/save.do', { token: saved.token, bldIds: bldIds }).done(function (response) {
      if (!response || !response.ok) {
        saveFailed('저장하지 못했습니다. 다시 시도해 주세요.');
        return;
      }
      goToSavedList(response, saved);
    }).fail(function (xhr) {
      saveFailed((xhr.responseJSON && xhr.responseJSON.msg) || '저장하지 못했습니다. 다시 시도해 주세요.');
    });
  }

  function saveFailed(message) {
    saving = false;
    $('#recConfirmOk').prop('disabled', false).text('저장');
    $('#recConfirmCancel, #recRun').prop('disabled', false);
    $('#recConfirmError').text(message).prop('hidden', false);
    $('#recSave').prop('disabled', !canSave());
  }

  /* 저장 성공 : 목록 화면으로 가서 그 리스트를 펼친다. 안내 문구는 목록 화면이 실제 리스트 이름으로 만든다 */
  function goToSavedList(response, saved) {
    try {
      sessionStorage.setItem(FLASH_KEY, JSON.stringify({
        surveyId: response.surveyId, already: !!response.already, dateLabel: dateLabel(saved.targetDate)
      }));
    } catch (error) { /* 저장소를 못 쓰면 안내 없이 넘어간다 */ }
    if (window.FieldEdit) window.FieldEdit.allowLeave();
    location.href = Common.url('fieldlist.do?open=' + encodeURIComponent(response.surveyId));
  }

  // =====================================================================
  // 이동시간 (실제 경로를 받았을 때만)
  // =====================================================================

  /* 직선거리 추정 이동시간(분) : 직선 km × 1.3(도로 보정) ÷ 평균속도. 03-2 (field-map.js) 와 같은 숫자 */
  var EST_KMH = { walk: 4, transit: 15, car: 20 }, ROAD_FACTOR = 1.3;
  function estMin(km, mode) { return Math.max(1, Math.round(Number(km || 0) * ROAD_FACTOR / EST_KMH[mode] * 60)); }

  /* 경로를 받기 전 · 못 받았을 때 : 세 칸 모두 "약 N" + "직선거리 기준 추정", 표의 구간마다 "도보 약 N분 (직선 추정)" */
  function resetWalkTimes(r) {
    if (!r || !r.picks || !r.picks.length) {
      $('#recWalk, #recTransit, #recCar').text('-');
      $('#recRtCap').text('경로 계산 전');
      return;
    }
    $('#recWalk').text('약 ' + estMin(r.straightKmTotal, 'walk'));
    $('#recTransit').text('약 ' + estMin(r.straightKmTotal, 'transit'));
    $('#recCar').text('약 ' + estMin(r.straightKmTotal, 'car'));
    $('#recRtCap').text('직선거리 기준 추정 (도로 경로 아님)');
    $('#recResult .rec-item').each(function (index) {
      var pick = r.picks[index]; if (!pick) return;
      var $leg = $(this).find('.leg');
      $leg.text($leg.data('from') + '직선 ' + Number(pick.legKm).toFixed(1) + 'km · 도보 약 ' + estMin(pick.legKm, 'walk') + '분 (직선 추정)');
    });
  }

  /* 추천 순서대로 도보 경로를 요청한다. 키가 없거나 실패하면 직선 추정값 그대로 둔다 */
  function requestWalkRoute(r) {
    resetWalkTimes(r);
    if (!r.picks.length) return;
    var mine = ++routeSeq;
    var points = [{ lat: r.startLat, lng: r.startLng }];
    for (var i = 0; i < r.picks.length; i++) points.push({ lat: r.picks[i].lat, lng: r.picks[i].lng });

    FM.walkPath(points, 'walk').done(function (route) {
      if (mine !== routeSeq || result !== r) return;
      applyWalkRoute(route);
    });
  }

  /* legs[i] = 출발 → 1, 1 → 2 … = 표의 i 번째 줄 */
  function applyWalkRoute(route) {
    var total = Math.max(1, Math.round(route.totalTime / 60));
    $('#recWalk').text(total);
    $('#recRtCap').text('도보 = TMAP 경로 · 대중교통 · 자동차 = 직선 추정');
    $('#recWalkSum').html('<b>' + total + '분</b>도보 이동').attr('title', 'TMAP 도보 경로 기준');
    $('#recResult .rec-item').each(function (index) {
      var leg = (route.legs || [])[index];
      if (!leg) return;
      var $leg = $(this).find('.leg');
      $leg.text($leg.data('from') + '도보 ' + Math.max(1, Math.round(leg.time / 60)) + '분 ('
        + (leg.distance / 1000).toFixed(1) + 'km' + (leg.straight ? ' · 직선' : '') + ')');
    });
  }

  // =====================================================================
  // 지도 (fieldedit.jsp 아래쪽 지도를 직접 고르기 탭과 같이 쓴다)
  // =====================================================================

  function getMap() { return window.FieldEdit ? window.FieldEdit.getMap() : null; }

  function isActiveTab() { return $('#fePage').attr('data-tab') === 'rec'; }

  function clearMapObjects() {
    for (var i = 0; i < mapObjects.length; i++) mapObjects[i].setMap(null);
    mapObjects = [];
    pinsByBld = {};
  }

  function clearMapSafely() {
    try {
      clearMapObjects();
    } catch (error) {
      mapObjects = [];
      pinsByBld = {};
    }
  }

  /* 지도가 준비되지 않았거나 그리다가 오류가 나도 추천 표 · 저장 · [추천받기] 버튼은 그대로 써야 한다.
     (예 : 네이버 지도에 등록되지 않은 주소에서는 지도 스크립트가 반쯤만 준비돼 핀을 올릴 때 오류가 난다) */
  function drawSafely() {
    $('#recMapNote').remove();
    renderLegend();
    if (!isActiveTab()) return;
    try {
      draw();
    } catch (error) {
      clearMapSafely();          // 그리다 만 표시를 치운다
      if (window.console) console.warn('추천 화면을 지도에 표시하지 못했습니다.', error);
      if (result && result.picks.length) {
        $('#recResult').append('<div class="rec-map-note" id="recMapNote">지도에는 표시하지 못했습니다. 추천 목록과 저장은 그대로 쓸 수 있습니다.</div>');
      }
    }
  }

  function hasPicks() { return !!(result && result.picks.length); }

  function renderLegend() {
    var office = hasPicks() ? result.startName : officeOf(currentGu()).name;
    var html;
    if (hasPicks()) {
      html = '<span><i class="lg-dot fill"></i>추천 ' + result.picks.length + '곳 · 번호 = 방문 순서</span>'
        + '<span><i class="lg-dot"></i>추천되지 않은 보관함 건물</span>'
        + '<span><i class="lg-line"></i>순서대로 이은 직선 (도로 경로 아님)</span>';
    } else {
      html = '<span><i class="lg-dot"></i>보관함 건물</span><span><i class="lg-dot fill"></i>출발 ' + esc(office) + '</span>';
    }
    $('#recLegend').html(html);
    $('#recOnlyBox, #recRtBox').prop('hidden', !hasPicks());
    $('#recOnlyCnt').text(hasPicks() ? result.picks.length : 0);
  }

  function addMarker(map, lat, lng, zIndex, title, html, anchorPx) {
    var marker = new naver.maps.Marker({
      position: new naver.maps.LatLng(lat, lng), map: map, zIndex: zIndex, title: title,
      icon: { content: html, anchor: new naver.maps.Point(anchorPx, anchorPx) }
    });
    mapObjects.push(marker);
    return marker;
  }

  function pinHtml(order, selected) {
    return '<div class="mk-inv num-pin rec-pin' + (selected ? ' sel' : '') + '">' + order + '</div>';
  }

  function draw() {
    var map = getMap();
    clearMapObjects();
    if (!map) return;

    var gu = hasPicks() ? result.sggCd : currentGu();
    var office = hasPicks() ? { name: result.startName, lat: result.startLat, lng: result.startLng } : officeOf(gu);
    var bounds = [new naver.maps.LatLng(office.lat, office.lng)];
    addMarker(map, office.lat, office.lng, 90, '출발 · ' + office.name, '<div class="mk-inv start-pin">출발</div>', 16);

    /* 추천되지 않은 보관함 건물 = 빈 원. 추천 전에는 보관함 건물 전부 */
    var picked = {};
    if (hasPicks()) for (var i = 0; i < result.picks.length; i++) picked[result.picks[i].bldId] = true;
    var onlyList = hasPicks() && $('#recOnly').is(':checked');
    var others = onlyList ? [] : archiveBuildings(gu);
    for (var k = 0; k < others.length; k++) {
      var building = others[k];
      if (picked[building.bldId]) continue;
      addMarker(map, building.lat, building.lng, 10, building.title + ' · ' + building.score + '점', '<div class="mk-inv hollow-pin rec-hollow"></div>', 8);
      if (!hasPicks()) bounds.push(new naver.maps.LatLng(building.lat, building.lng));
    }

    if (hasPicks()) drawPicks(map, bounds);
    fitTo(map, bounds);
  }

  /* 추천 건물 : 방문 순서 번호 핀 + 순서대로 이은 직선(점선). 도로 경로가 아니다 */
  function drawPicks(map, bounds) {
    var r = result;
    var path = [bounds[0]];
    for (var i = 0; i < r.picks.length; i++) {
      (function (pick) {
        var marker = addMarker(map, pick.lat, pick.lng, 100 + pick.visitOrder, pick.visitOrder + '. ' + buildingName(pick),
          pinHtml(pick.visitOrder, pick.bldId === selectedBld), 14);
        pinsByBld[pick.bldId] = { marker: marker, order: pick.visitOrder };
        naver.maps.Event.addListener(marker, 'click', function () { select(pick.bldId, 'map'); });
        var position = new naver.maps.LatLng(pick.lat, pick.lng);
        path.push(position);
        bounds.push(position);
      })(r.picks[i]);
    }
    mapObjects.push(new naver.maps.Polyline({ map: map, path: path, strokeColor: '#4a8fe0', strokeWeight: 3,
      strokeStyle: 'shortdot', strokeOpacity: 0.9, zIndex: 50 }));

    /* 구역(군집) 중심은 [추천 근거 자세히] 에서 켰을 때만. 이번에 추천된 건물이 있는 구역만 보여 준다 */
    if (!$('#recShowClusters').is(':checked')) return;
    for (var c = 0; c < r.clusters.length; c++) {
      var cluster = r.clusters[c];
      if (cluster.pickedCount === 0) continue;
      addMarker(map, cluster.centerLat, cluster.centerLng, 80, '구역 ' + cluster.clusterId,
        '<div class="rec-cluster">구역 ' + cluster.clusterId + ' 중심 · 후보 ' + cluster.size + '곳</div>', 0);
    }
  }

  function fitTo(map, positions) {
    if (positions.length < 2) {
      map.setCenter(positions[0]);
      return;
    }
    var box = new naver.maps.LatLngBounds(positions[0], positions[0]);
    for (var i = 0; i < positions.length; i++) box.extend(positions[i]);
    map.fitBounds(box, { top: 60, right: 60, bottom: 70, left: 40 });
  }

  /* 표의 줄과 지도의 번호 핀을 같이 강조한다. from = 'row' 면 지도를 그 건물로 옮기고, 'map' 이면 표를 그 줄로 옮긴다 */
  function select(bldId, from) {
    selectedBld = bldId;
    var $rows = $('#recResult .rec-item').removeClass('sel').attr('aria-selected', 'false');
    var $row = $rows.filter(function () { return $(this).data('bld') === bldId; }).addClass('sel').attr('aria-selected', 'true');
    if (from === 'map' && $row.length) $row[0].scrollIntoView({ block: 'nearest' });

    try {
      for (var id in pinsByBld) {
        var pin = pinsByBld[id];
        pin.marker.setIcon({ content: pinHtml(pin.order, id === bldId), anchor: new naver.maps.Point(14, 14) });
        pin.marker.setZIndex(id === bldId ? 200 : 100 + pin.order);
      }
      var map = getMap();
      if (from === 'row' && map && pinsByBld[bldId]) map.panTo(pinsByBld[bldId].marker.getPosition());
    } catch (error) {
      if (window.console) console.warn('지도에서 건물을 강조하지 못했습니다.', error);
    }
  }

  // =====================================================================
  // 탭 (추천받기 | 보관함에서 직접 고르기)
  // =====================================================================

  function showTab(tab) {
    if ($('#fePage').attr('data-tab') === tab) return;
    closeConfirm();
    $('#fePage').attr('data-tab', tab);
    if (tab === 'rec') {
      if (window.FieldEdit) window.FieldEdit.setMapActive(false);   // 직접 고른 건물 표시를 지도에서 치운다
      drawSafely();
    } else {
      clearMapSafely();                                             // 추천 표시를 지도에서 치운다
      if (window.FieldEdit) window.FieldEdit.setMapActive(true);
    }
    $('.only-' + tab + ' .fe-tabs button.active').trigger('focus');
  }

  // =====================================================================
  // 시작
  // =====================================================================

  function init() {
    data = window.FE_DATA;
    if (!$('#recPane').length || !data) return;

    $('#recDate').val(todayText());
    showWeekday();

    $('.fe-tabs').on('click', 'button[data-tab]', function () { showTab($(this).data('tab')); });

    $('#recDate').on('change', conditionsChanged);
    $('#recGu').on('change', conditionsChanged);
    $('#recCountSeg').on('click', 'button', function () {
      setVisitCount(Number($(this).data('count')));
      conditionsChanged();
    });
    $('#recCountMore').on('change', function () {
      setVisitCount(Number($(this).val()) || 5);
      conditionsChanged();
    });
    $('#recScenario').on('click', 'button', function () {
      setScenario($(this).data('scenario'));
      conditionsChanged();
    });
    $('#recForm').on('submit', function (event) {
      event.preventDefault();
      requestRecommendation();
    });

    $('#recSave').on('click', function () {
      if ($('#recConfirm').prop('hidden')) openConfirm(); else closeConfirm();
    });
    $('#recConfirmCancel').on('click', function () {
      if (saving) return;
      closeConfirm();
      $('#recSave').trigger('focus');
    });
    $('#recConfirmOk').on('click', saveRecommendation);
    $(document).on('keydown', function (event) {
      if (event.key === 'Escape' && !saving && !$('#recConfirm').prop('hidden')) {
        closeConfirm();
        $('#recSave').trigger('focus');
      }
    });

    /* 표의 줄을 누르면 지도의 그 번호 핀을 강조한다 (건물 이름 링크는 새 창으로 열리므로 제외) */
    $('#recResult').on('click', '.rec-item', function (event) {
      if ($(event.target).closest('a').length) return;
      select($(this).data('bld'), 'row');
    }).on('keydown', '.rec-item', function (event) {
      if (event.target !== this || (event.key !== 'Enter' && event.key !== ' ')) return;
      event.preventDefault();
      select($(this).data('bld'), 'row');
    });

    $('#recOnly').on('change', drawSafely);
    $('#recNotesBody').on('change', '#recShowClusters', drawSafely);

    renderBefore();
    drawSafely();
  }

  $(init);

  return { init: init };
})();
