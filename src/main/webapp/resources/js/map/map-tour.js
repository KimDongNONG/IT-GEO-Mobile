/*
 * 지도 화면 사용법 안내 (2026-12-01) : 헤더 [?] 를 누르면 시작.
 * 화면 전체를 어둡게 덮고(레이어), 설명할 버튼 자리만 밝게 뚫어 테두리로 강조한다. 작은 버튼은 큰 동그라미, 넓은 영역은 둥근 네모.
 * 옆에 말풍선 = 단계 번호 · 제목 · 설명 · [이전] [다음]/[완료] · [×]. Esc = 나가기, ← → = 이전 · 다음.
 * 안내 중에는 뒤쪽 화면을 누를 수 없다 (덮개가 클릭을 막음). 안 보이는 대상(예 : 분석 전 건수 표시)은 그 단계를 건너뛴다.
 * 왼쪽 패널 단계는 패널을 잠깐 열고, 안내가 끝나면 원래 상태(열림 · 닫힘)로 되돌린다.
 */
var MapTour = (function () {
  'use strict';
  var C = window.MAP_CONFIG || {};

  /* 단계 : el = 비출 대상(선택자), shape = 'circle' | 'rect'(없으면 크기로 정함), left = 왼쪽 패널을 열어야 보이는 대상 */
  var STEPS = [
    { el: '#selGu, #dongDd, .map-top .search', title: '범위 고르기', text: '구 · 동을 고르거나 건물명 · 주소로 검색합니다. 구청 계정은 소속 구로 고정됩니다.' },
    { el: '#scenBar', title: '분석 기준 (시나리오)', text: '[기본] 은 가중치를 직접 정하는 분석, [폭우] · [한파] 는 정해진 기준으로 분석합니다. [폭염] 은 준비 중입니다.' },
    { el: '#toggleLeft', shape: 'circle', title: '조건 패널', text: '이 버튼으로 왼쪽 조건 패널을 열고 닫습니다.' },
    { el: '#panelLeft .layer-scroll', left: true, title: '조건별 검색', text: '조회 범위(우선확인 후보만 / 전체 분석 대상)를 고르고, 원하는 조건에 체크합니다. 고른 조건을 모두 만족하는 건물만 보입니다.' },
    { el: '#btnWeights', left: true, title: '가중치 조정', text: '거처 특성 · 건물 상태 · 지형·재해 · 생활시설 접근성 네 영역의 비율을 바꿉니다.' },
    { el: '#btnRun', left: true, title: '분석 실행', text: '조건 · 가중치를 바꾼 뒤에는 이 버튼을 눌러야 지도와 목록에 반영됩니다.' },
    { el: '#legend, .map-bottom .scope-seg, #riskOnly', title: '범례 · 조회 범위', text: '색이 뜻하는 점수 구간과 현장 확인 표시를 봅니다. 오른쪽 두 칸으로 우선확인 후보만 / 전체 분석 대상을 바로 바꿀 수 있습니다.' },
    { el: '#rpCount', title: '결과 목록', text: '분석 결과 건수입니다. 누르면 오른쪽에 목록이 열리고, 건물을 누르면 상세 정보와 [보관함에 저장] 버튼이 나옵니다.' },
    { el: '#mapType', title: '지도 유형', text: '일반 · 위성 지도를 바꾸고, 로드뷰를 켜면 지도에서 누른 곳의 거리 사진을 봅니다.' },
    { el: '#btnHelp', shape: 'circle', title: '다시 보기', text: '이 안내는 언제든 [?] 를 눌러 다시 볼 수 있습니다.' }
  ];
  var PAD = 8, GAP = 14;

  var $root = null, $hole, $pop, steps = [], idx = 0, leftWasClosed = false, openedLeft = false, lastFocus = null;

  function visible(sel) {
    var el = document.querySelector(sel);
    if (!el || el.hidden) return null;
    var r = el.getBoundingClientRect();
    return r.width > 0 && r.height > 0 ? el : null;
  }
  /* 대상 영역 : 선택자가 여러 개("a, b, c")면 보이는 것들을 모두 감싸는 네모 */
  function rectOf(sel) {
    var l = Infinity, t = Infinity, r = -Infinity, b = -Infinity;
    document.querySelectorAll(sel).forEach(function (el) {
      var x = el.getBoundingClientRect();
      if (!x.width || !x.height) return;
      l = Math.min(l, x.left); t = Math.min(t, x.top); r = Math.max(r, x.right); b = Math.max(b, x.bottom);
    });
    return l === Infinity ? null : { left: l, top: t, width: r - l, height: b - t };
  }

  function build() {
    $root = $('<div class="tour" role="dialog" aria-modal="true" aria-labelledby="tourTitle">'
      + '<div class="tour-block"></div>'
      + '<div class="tour-hole"></div>'
      + '<div class="tour-pop">'
      + '<button type="button" class="tour-x" aria-label="안내 닫기" title="닫기 (Esc)"><svg class="ico" viewBox="0 0 24 24" aria-hidden="true"><path d="M6 6l12 12M18 6 6 18"/></svg></button>'
      + '<span class="tour-step"></span><b class="tour-title" id="tourTitle"></b><p class="tour-text"></p>'
      + '<div class="tour-btns"><span class="tour-dots"></span><button type="button" class="btn btn-line btn-sm tour-prev">이전</button><button type="button" class="btn btn-primary btn-sm tour-next">다음</button></div>'
      + '</div></div>').appendTo('body');
    $hole = $root.find('.tour-hole');
    $pop = $root.find('.tour-pop');
    $root.on('click', '.tour-x', end)
      .on('click', '.tour-prev', function () { go(idx - 1); })
      .on('click', '.tour-next', function () { if (idx >= steps.length - 1) end(); else go(idx + 1); });
  }

  function setLeft(open) {
    var $l = $('.map-layout');
    if (open === !$l.hasClass('left-closed')) return false;
    $l.toggleClass('left-closed', !open);
    $('#toggleLeft').attr('aria-expanded', String(open));
    return true;
  }

  function go(i) {
    if (i < 0 || i >= steps.length) return;
    idx = i;
    var s = steps[i];
    var moved = setLeft(!!s.left || !leftWasClosed);          // 패널 단계면 열고, 아니면 처음 상태로 (처음부터 열려 있었으면 계속 열림)
    if (s.left && moved) openedLeft = true;
    $pop.find('.tour-step').text((i + 1) + ' / ' + steps.length);
    $pop.find('.tour-title').text(s.title);
    $pop.find('.tour-text').text(s.text);
    $pop.find('.tour-prev').prop('disabled', i === 0);
    $pop.find('.tour-next').text(i === steps.length - 1 ? '완료' : '다음');
    $pop.find('.tour-dots').html(steps.map(function (_, k) { return '<i class="' + (k === i ? 'on' : '') + '"></i>'; }).join(''));
    if (moved) { $pop.css('opacity', 0); setTimeout(place, 300); setTimeout(place, 700); }   // 패널이 미끄러져 들어오는 .26s 뒤에 자리 잡기 (느린 PC 대비 한 번 더)
    else place();
    $pop.find('.tour-next').trigger('focus');
  }

  function place() {
    if (!$root) return;
    var s = steps[idx], r = rectOf(s.el);
    if (!r) return;
    var vw = window.innerWidth, vh = window.innerHeight;
    var circle = s.shape ? s.shape === 'circle' : (r.width <= 120 && r.height <= 60);
    var box;
    if (circle) {
      var d = Math.max(r.width, r.height) + PAD * 3;
      box = { left: r.left + r.width / 2 - d / 2, top: r.top + r.height / 2 - d / 2, width: d, height: d, radius: '50%' };
    } else {
      box = { left: r.left - PAD, top: r.top - PAD, width: r.width + PAD * 2, height: r.height + PAD * 2, radius: '10px' };
    }
    $hole.css({ left: box.left, top: box.top, width: box.width, height: box.height, borderRadius: box.radius });

    /* 말풍선 자리 : 아래 → 위 → 오른쪽 → 왼쪽 중 들어가는 곳. 화면 밖으로 나가지 않게 자른다 */
    var pw = $pop.outerWidth(), ph = $pop.outerHeight(), x, y;
    var b = { l: box.left, t: box.top, r: box.left + box.width, btm: box.top + box.height };
    if (b.btm + GAP + ph <= vh - 8)      { y = b.btm + GAP; x = b.l + box.width / 2 - pw / 2; }
    else if (b.t - GAP - ph >= 8)        { y = b.t - GAP - ph; x = b.l + box.width / 2 - pw / 2; }
    else if (b.r + GAP + pw <= vw - 8)   { x = b.r + GAP; y = b.t + box.height / 2 - ph / 2; }
    else                                 { x = b.l - GAP - pw; y = b.t + box.height / 2 - ph / 2; }
    x = Math.max(8, Math.min(vw - pw - 8, x));
    y = Math.max(8, Math.min(vh - ph - 8, y));
    $pop.css({ left: x, top: y, opacity: 1 });
  }

  function start() {
    if ($root) return;
    lastFocus = document.activeElement;
    leftWasClosed = $('.map-layout').hasClass('left-closed');
    openedLeft = false;
    /* 지금 화면에 없는 대상은 건너뛴다 (왼쪽 패널 안 대상은 패널을 열면 보이므로 그대로 둔다) */
    steps = STEPS.filter(function (s) { return s.left ? document.querySelector(s.el) : visible(s.el); });
    if (!steps.length) return;
    $('#weightPop').removeClass('open');
    build();
    $(document).on('keydown.tour', function (e) {
      if (e.key === 'Escape') { e.preventDefault(); end(); }
      else if (e.key === 'ArrowRight') { e.preventDefault(); $pop.find('.tour-next').trigger('click'); }
      else if (e.key === 'ArrowLeft') { e.preventDefault(); go(idx - 1); }
    });
    $(window).on('resize.tour', place);
    requestAnimationFrame(function () { $root.addClass('on'); go(0); });
  }

  function end() {
    if (!$root) return;
    $(document).off('keydown.tour');
    $(window).off('resize.tour');
    setLeft(!leftWasClosed);                                // 왼쪽 패널은 시작 전 상태로
    var $r = $root; $root = null;
    $r.removeClass('on');
    setTimeout(function () { $r.remove(); }, 200);
    if (lastFocus && lastFocus.focus) lastFocus.focus();
  }

  $(document).on('click', '#btnHelp', function (e) { e.preventDefault(); start(); });

  return { start: start, end: end };
})();
