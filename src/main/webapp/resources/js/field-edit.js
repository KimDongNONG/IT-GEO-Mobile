/*
 * 현장 확인 리스트 편집 (fieldedit.jsp)
 *  - 왼쪽 체크 / 지도 빈 원 클릭 → 담기, 오른쪽 "빼기" → 빼기, 끌어서 순서 바꾸기
 *  - [최적 동선으로 정렬] : FieldMap.optimizeRoute(출발점, 미확인 건물) — 확인 완료 건물은 앞에 그대로 둔다
 *  - 출발점 : 구청(선택, 기본 = 첫 건물의 구). 저장되지 않고 순서 계산·시간 표시에만 쓴다
 *  - 지도 : 출발 핀 + 번호 핀 + 점선, 나머지 보관함 건물은 빈 원
 *  - 경로 (TMAP) : 점선을 먼저 그리고, 0.8초 동안 더 바뀌지 않으면 api/field/walk.do 로 고른 이동수단(도보 · 대중교통 · 자동차) 경로를 받아 바꾼다
 *                      (담기 · 빼기 · 순서 바꾸기 때마다 바로 부르지 않게. 실패하면 점선 그대로)
 *    경로가 오면 오른쪽 목록의 구간별 분 · 소요시간 상자(고른 수단) · 머리글 거리도 TMAP 값으로 (render 가 직선 추정을 먼저 쓰고 덮어쓴다)
 *  - 새 리스트 화면에서는 추천받기 탭(field-recommend.js)이 같은 지도를 쓴다.
 *    추천받기 탭이 보이는 동안에는 여기서 지도에 그리지 않는다 (window.FieldEdit.setMapActive). 담기 · 빼기 · 저장 동작은 그대로다
 */
$(function () {
  var D = window.FE_DATA, esc = Common.esc, FM = window.FieldMap;
  var items = D.items.slice();            // [{factorId, bldId, title, lat, lng, score, checked, sggCd}]
  var byFactor = {};
  D.pick.forEach(function (p) { byFactor[p.factorId] = p; });
  var mode = ($('#modeSeg button.on').data('mode')) || 'walk';   // 저장된 이동수단 (survey_list.move_mode)
  $('#rtBox .rt[data-mode=' + mode + ']').addClass('on');

  /* 출발점 (구청) */
  var $start = $('#startSel');
  var firstGu = D.gu || (items[0] && items[0].sggCd) || (D.pick[0] && D.pick[0].sggCd) || '11530';
  $start.val(FM.GU_OFFICE[firstGu] ? firstGu : '11530');
  if (D.lockGu) $start.prop('disabled', true).attr('title', '소속 구청으로 고정됩니다');   // 구청 계정
  function start() { var g = FM.GU_OFFICE[$start.val()] || FM.GU_OFFICE['11530']; return { lat: g.lat, lng: g.lng, name: g.name }; }

  /* ---------- 지도 ---------- */
  var hasMap = !!(window.naver && naver.maps && naver.maps.Map);
  var map = null, line = null, marks = [], pop = null, walkTimer = null, walkSeq = 0;
  var $walkInfo = $('<div class="map-float tc walk-info"></div>').hide().appendTo('.fe-map');
  if (hasMap) {
    var c = items[0] || D.pick[0] || start();
    map = new naver.maps.Map('map', { center: new naver.maps.LatLng(c.lat, c.lng), zoom: 15, zoomControl: false, mapDataControl: false, scaleControl: false });
  }
  /* 확대 · 축소 : 네이버 기본 컨트롤 대신 메인 지도와 같은 +/− 버튼 (fieldedit.jsp .map-ctrl, 모양 = common.css) */
  $('#zoomIn').on('click', function () { if (map) map.setZoom(map.getZoom() + 1, true); });
  $('#zoomOut').on('click', function () { if (map) map.setZoom(map.getZoom() - 1, true); });
  var live = function () { return !!(map && window.naver && naver.maps); };
  /* 직접 고르기 탭이 보일 때만 지도에 그린다 (처음 탭이 추천받기면 false 로 시작) */
  var mapActive = $('#fePage').attr('data-tab') !== 'rec';
  var prevFail = window.navermap_authFailure;
  window.navermap_authFailure = function () { map = null; if (prevFail) prevFail(); };

  function has(factorId) { return items.some(function (it) { return it.factorId === factorId; }); }

  function render() {
    var s = start(), prev = s, total = 0;
    var html = items.map(function (it, i) {
      var leg = FM.haversineKm(prev, it); total += leg; prev = it;
      var min = FM.minutes(leg, mode);
      return '<div class="fe-item" data-factor="' + it.factorId + '" draggable="true">'
        + '<span class="drag" title="끌어서 순서 바꾸기">⋮⋮</span>'
        + '<span class="num' + (it.checked ? ' done' : '') + '">' + (it.checked ? '✓' : (i + 1)) + '</span>'
        + '<span>' + esc(it.title) + ' <span class="muted">' + it.score + '점</span></span>'
        + '<span class="leg" data-from="' + (i === 0 ? esc(s.name) + '에서 ' : '이전 지점에서 ') + '">' + (i === 0 ? esc(s.name) + '에서 ' : '이전 지점에서 ') + min + '분 (' + leg.toFixed(1) + 'km)</span>'
        + (it.checked ? '<span class="muted" style="font-size:12px">확인 완료</span>' : '<button type="button" class="rm">빼기 ×</button>') + '</div>';
    }).join('');
    $('#feItems').html(html || '<div class="empty">왼쪽에서 건물을 체크하거나 지도의 빈 원을 눌러 담으세요.</div>');
    $('#orderIds').html(items.map(function (it) { return '<input type="hidden" name="factorIds" value="' + it.factorId + '">'; }).join(''));
    $('#mineCnt').text(items.length);
    $('#routeCap').text(s.name + ' 출발 · ' + items.length + '곳 · 직선 ' + total.toFixed(1) + 'km × 1.3');
    $('#tWalk').text(FM.minutes(total, 'walk'));
    $('#tCar').text(FM.minutes(total, 'car'));
    $('#tTransit').text(FM.minutes(total, 'transit'));
    $('#btnOptimize').prop('disabled', items.filter(function (it) { return !it.checked; }).length < 2);
    $('.pick-chk').each(function () { this.checked = has(Number(this.value)); });
    drawMap();
  }

  /* 이 화면이 지도에 올린 것(핀 · 선 · 담기 말풍선 · 경로 안내)을 모두 치운다 */
  function clearMap() {
    marks.forEach(function (m) { m.setMap(null); }); marks = [];
    if (line) { line.setMap(null); line = null; }
    if (pop) { pop.remove(); pop = null; }
    clearTimeout(walkTimer);
    walkSeq++;                               // 늦게 오는 경로 응답은 버린다
    $walkInfo.hide();
  }

  function drawMap() {
    if (!live()) return;
    clearMap();
    if (!mapActive) return;
    var s = start(), onlyMine = $('#onlyMine').is(':checked');
    marks.push(new naver.maps.Marker({ position: new naver.maps.LatLng(s.lat, s.lng), map: map, zIndex: 90, title: '출발 · ' + s.name,
      icon: { content: '<div class="mk-inv start-pin">출발</div>', anchor: new naver.maps.Point(16, 16) } }));
    if (!onlyMine) D.pick.forEach(function (p) {
      if (has(p.factorId)) return;
      var mk = new naver.maps.Marker({ position: new naver.maps.LatLng(p.lat, p.lng), map: map, zIndex: 10, title: p.title + ' · ' + p.score + '점',
        icon: { content: '<div class="mk-inv hollow-pin"></div>', anchor: new naver.maps.Point(9, 9) } });
      naver.maps.Event.addListener(mk, 'click', function () { showPop(p); });
      marks.push(mk);
    });
    items.forEach(function (it, i) {
      marks.push(new naver.maps.Marker({ position: new naver.maps.LatLng(it.lat, it.lng), map: map, zIndex: 100 + i, title: it.title,
        icon: { content: '<div class="mk-inv num-pin' + (it.checked ? ' done' : '') + '">' + (it.checked ? '✓' : (i + 1)) + '</div>', anchor: new naver.maps.Point(14, 14) } }));
    });
    if (items.length) {
      var path = [new naver.maps.LatLng(s.lat, s.lng)].concat(items.map(function (it) { return new naver.maps.LatLng(it.lat, it.lng); }));
      line = new naver.maps.Polyline({ map: map, path: path, strokeColor: '#4a8fe0', strokeWeight: 3, strokeStyle: 'shortdash', strokeOpacity: 0.9, zIndex: 50 });
    }
    loadWalk(s);
  }

  /* 도보 경로 (TMAP) : 마지막 변경 0.8초 뒤 한 번. 늦게 온 응답(그 사이 또 바뀜)은 버린다 */
  function loadWalk(s) {
    clearTimeout(walkTimer);
    var my = ++walkSeq;
    $walkInfo.hide();
    if (!items.length) return;
    var points = [s].concat(items.map(function (it) { return { lat: it.lat, lng: it.lng }; }));
    walkTimer = setTimeout(function () {
      $walkInfo.text('경로 찾는 중…').show();
      FM.walkPath(points, mode).done(function (r) {
        if (my !== walkSeq || !live()) return;
        if (line) line.setMap(null);
        line = FM.drawWalk(map, r, 4);
        $walkInfo.html(FM.walkText(r)).show();
        applyRoute(s, r);
      }).fail(function (msg) {
        if (my !== walkSeq) return;
        if (msg) $walkInfo.text(msg + ' (직선으로 표시)').show(); else $walkInfo.hide();
      });
    }, 800);
  }

  /* TMAP 응답으로 목록 · 소요시간 상자 숫자 교체. legs[i] = 출발→1, 1→2 … = items[i] 줄 */
  function applyRoute(s, r) {
    $('#feItems .fe-item').each(function (i) {
      var leg = (r.legs || [])[i]; if (!leg) return;
      var $l = $(this).find('.leg');
      $l.text($l.data('from') + Math.max(1, Math.round(leg.time / 60)) + '분 (' + (leg.distance / 1000).toFixed(1) + 'km' + (leg.straight ? ' · 직선' : '') + ')');
    });
    var min = Math.max(1, Math.round(r.totalTime / 60));
    $({ walk: '#tWalk', transit: '#tTransit', car: '#tCar' }[r.mode] || '#tWalk').text(min);
    $('#routeCap').text(s.name + ' 출발 · ' + items.length + '곳 · TMAP ' + ({ walk: '도보', transit: '대중교통', car: '자동차' }[r.mode] || '도보') + ' ' + (r.totalDistance / 1000).toFixed(1) + 'km');
  }

  /* 빈 원 → 담기 말풍선 */
  function showPop(p) {
    if (pop) pop.remove();
    var pt = map.getProjection().fromCoordToOffset(new naver.maps.LatLng(p.lat, p.lng));
    pop = $('<div class="map-pop"><b>' + esc(p.title) + '</b><span class="muted">' + esc(p.factor || '요인 없음') + ' · ' + p.score + '점 · ' + (p.surveyId ? '다른 리스트에 있음' : '리스트에 없음') + '</span><br>'
      + '<button type="button" class="btn btn-primary btn-sm add">+ 이 리스트에 담기</button> <button type="button" class="btn btn-line btn-sm close">닫기</button></div>')
      .css({ left: pt.x + 14, top: pt.y - 20 }).appendTo('.fe-map');
    pop.find('.add').on('click', function () { add(p.factorId); if (pop) { pop.remove(); pop = null; } });   /* add() 가 다시 그리면서 말풍선을 이미 지웠을 수 있다 (2026-12-02 QA X-15) */
    pop.find('.close').on('click', function () { pop.remove(); pop = null; });
  }

  function add(factorId) {
    if (has(factorId)) return;
    var p = byFactor[factorId]; if (!p) return;
    /* 한 리스트 = 한 구. 서버(FieldService.oneGu)도 같은 검사를 한다 */
    var gu = D.gu || (items[0] && items[0].sggCd);
    if (gu && p.sggCd && p.sggCd !== gu) {
      Common.toast('방문 리스트에는 한 구 안의 건물만 담을 수 있어요. 이 리스트는 ' + (FM.GU_OFFICE[gu] ? FM.GU_OFFICE[gu].name.replace('청', '') : gu) + ' 리스트입니다.');
      $('.pick-chk[value="' + factorId + '"]').prop('checked', false);
      return;
    }
    items.push({ factorId: p.factorId, bldId: p.bldId, title: p.title, lat: p.lat, lng: p.lng, score: p.score, checked: false, sggCd: p.sggCd });
    render();
  }
  function remove(factorId) {
    items = items.filter(function (it) { return it.factorId !== factorId; });
    render();
  }

  /* 최적 동선 : 확인 완료 건물은 앞에 그대로, 나머지를 마지막 확인 지점(없으면 출발점)에서 최적화 */
  function optimize() {
    var fixed = items.filter(function (it) { return it.checked; });
    var rest = items.filter(function (it) { return !it.checked; });
    var from = fixed.length ? fixed[fixed.length - 1] : start();
    var before = FM.pathKm(start(), items);
    items = fixed.concat(FM.optimizeRoute(from, rest));
    var after = FM.pathKm(start(), items);
    render();
    Common.toast('최적 동선으로 정렬했습니다. ' + before.toFixed(1) + 'km → ' + after.toFixed(1) + 'km (직선거리)');
  }

  /* 끌어서 순서 바꾸기 (HTML5 drag & drop) */
  var dragId = null;
  $('#feItems').on('dragstart', '.fe-item', function (e) { dragId = Number($(this).data('factor')); $(this).addClass('dragging'); e.originalEvent.dataTransfer.effectAllowed = 'move'; })
    .on('dragend', '.fe-item', function () { $(this).removeClass('dragging'); $('.fe-item').removeClass('over'); })
    .on('dragover', '.fe-item', function (e) { e.preventDefault(); $('.fe-item').removeClass('over'); $(this).addClass('over'); })
    .on('drop', '.fe-item', function (e) {
      e.preventDefault();
      var toId = Number($(this).data('factor'));
      if (dragId == null || dragId === toId) return;
      var from = items.findIndex(function (it) { return it.factorId === dragId; });
      var to = items.findIndex(function (it) { return it.factorId === toId; });
      var moved = items.splice(from, 1)[0];
      items.splice(to, 0, moved);
      dragId = null;
      render();
    });

  $('#pickList').on('change', '.pick-chk', function () { if (this.checked) add(Number(this.value)); else remove(Number(this.value)); });
  $('#feItems').on('click', '.rm', function () { remove(Number($(this).closest('.fe-item').data('factor'))); });
  $('#modeSeg button').on('click', function () {
    $('#modeSeg button').removeClass('on'); $(this).addClass('on');
    $('#rtBox .rt').removeClass('on').filter('[data-mode=' + $(this).data('mode') + ']').addClass('on');
    mode = $(this).data('mode');
    $('#moveMode').val(mode.toUpperCase());      // 저장 시 survey_list.move_mode
    render();
  });
  $('#btnOptimize').on('click', optimize);
  $start.on('change', render);
  $('#onlyMine').on('change', drawMap);
  if (live()) naver.maps.Event.addListener(map, 'dragstart', function () { if (pop) { pop.remove(); pop = null; } });

  /* 이름은 비워도 된다 : 서버가 "새 리스트N" 으로 붙인다 (FieldService.nextAutoTitle) */
  $('#editForm').on('submit', function () {
    saving = true;
  });

  /* [‹ 목록으로] : 저장 안 한 변경(이름 · 건물 · 순서 · 이동수단)이 있으면 한 번 묻는다 */
  var saving = false;
  function snapshot() { return [$.trim($('#title').val()), mode, items.map(function (it) { return it.factorId; }).join(',')].join('|'); }
  var saved = snapshot();
  var savedIds = items.map(function (it) { return it.factorId; });
  $('#btnBackList').on('click', function (e) {
    if (snapshot() === saved) return;
    e.preventDefault();
    var href = this.href, now = items.map(function (it) { return it.factorId; });
    var addN = now.filter(function (id) { return savedIds.indexOf(id) < 0; }).length;
    var rmN = savedIds.filter(function (id) { return now.indexOf(id) < 0; }).length;
    var sub = [addN ? '건물 ' + addN + '개 추가' : '', rmN ? (addN ? '' : '건물 ') + rmN + '개 뺌' : ''].filter(Boolean).join(' · ');
    Common.dialog({
      title: '저장하지 않은 변경 내용이 있어요',
      html: Common.dlgTarget($.trim($('#title').val()) || '새 리스트', (sub || '이름 · 순서 · 이동수단 변경') + ' (저장 전)',
        '지금 목록으로 가면 이 변경 내용은 사라집니다.'),
      cancelText: '계속 편집', okText: '저장 안 하고 나가기'
    }).done(function (ok) { if (ok) { leaving = true; location.href = href; } });
  });
  $(window).on('beforeunload', function () { if (!saving && snapshot() !== saved && !leaving) return '저장하지 않은 변경 내용이 있습니다.'; });
  var leaving = false;
  $('#btnBackList').on('click', function (e) { if (!e.isDefaultPrevented()) leaving = true; });

  /* 추천받기 탭(field-recommend.js)과 지도 한 장을 나눠 쓰기 위한 창구 */
  window.FieldEdit = {
    getMap: function () { return live() ? map : null; },
    /* 직접 고르기 탭이 보이면 true : 고른 건물을 다시 그린다. false : 그려 둔 것을 치우고 손을 뗀다 */
    setMapActive: function (on) {
      mapActive = !!on;
      if (!live()) return;
      if (mapActive) drawMap(); else clearMap();
    },
    /* 추천 저장 뒤 목록으로 넘어갈 때 : 직접 고르기 쪽에 저장 안 한 선택이 있어도 다시 묻지 않는다 */
    allowLeave: function () { leaving = true; }
  };

  render();
});
