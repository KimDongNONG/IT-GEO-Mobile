/*
 * 05 건물 확인 이력 (archivedetail.jsp, 2026-12-01 전면 개편 : 피그마 W05-N2 게시글형 타임라인)
 *  - 확인 이력 [전체][면담][부재 · 거부][사진 있는 기록] 필터 (전체가 아니면 현장 확인 카드만, 한 줄 이벤트 · 연도 줄은 숨김)
 *  - 기록 카드 ⋯ 메뉴 (확인서 PDF · 부서로 넘기기) = 아래 .dd-toggle 드롭다운과 같은 방식
 *  - [현장 확인 결과 입력] 폼 펼치기 · 새로 발견 요인 줄 추가 · 점수 보정 슬라이더
 *  - [부서로 넘기기] 폼 (상단 버튼 · 기록 카드 버튼 → 그 기록에 연결) · 인수인계 메모 폼
 *  - [재확인 요청 ▾] = 현장확인 리스트에 담기 (fieldadditems.do)
 *  - 사진 크게 보기 (W05-N-1) : 카드 사진 = 그 기록의 사진, 오른쪽 [모두 크게 보기] · 사진 칸 = 건물 사진 전체. ← → · Esc
 */
$(function () {
  function pad(n) { return (n < 10 ? '0' : '') + n; }

  /* 확인 이력 필터 : [전체] [면담 = MET] [부재 · 거부 = ABSENT · REFUSED] [사진 있는 기록]. 기타(OTHER)는 전체에서만 */
  $('#tlFilter button').on('click', function () {
    if (this.disabled) return;
    $('#tlFilter button').removeClass('on'); $(this).addClass('on');
    var f = $(this).data('f'), shown = 0;
    $('#timeline .tl-event').toggle(f === 'all');
    $('#timeline .tl-visit').each(function () {
      var r = String($(this).data('result'));
      var ok = f === 'all' || (f === 'met' && r === 'MET') || (f === 'fail' && (r === 'ABSENT' || r === 'REFUSED')) || (f === 'photo' && Number($(this).data('photos')) > 0);
      $(this).toggle(ok); if (ok) shown++;
    });
    $('#tlNone').toggle(shown === 0 && $('#timeline .tl-visit').length > 0);
  });

  /* 폼 열고 닫기 */
  /* 본문은 #adPage 안에서만 스크롤한다 (pages.css .page-scroll : 헤더 고정) → 창이 아니라 #adPage 를 움직인다 */
  var $scroller = $('#adPage');
  function open(sel) {
    $(sel).slideDown(150);
    $scroller.animate({ scrollTop: $scroller.scrollTop() + $(sel).offset().top - $scroller.offset().top - 16 }, 200);
  }
  $(document).on('click', '[data-close]', function () { $($(this).data('close')).slideUp(120); });

  /* 방문 일시는 지금까지만 고를 수 있다 (15단계 D-12. 미래 시각 · 이상한 형식은 서버도 막는다) */
  (function () {
    var d = new Date();
    $('#visitedAt').attr('max', d.getFullYear() + '-' + pad(d.getMonth() + 1) + '-' + pad(d.getDate()) + 'T' + pad(d.getHours()) + ':' + pad(d.getMinutes()));
  })();

  /* 현장 확인 결과 입력 */
  $('#btnCheckForm').on('click', function () {
    var $f = $('#checkForm');
    if ($f.is(':visible')) { $f.slideUp(120); return; }
    if (!$('#visitedAt').val()) {
      var d = new Date();
      $('#visitedAt').val(d.getFullYear() + '-' + pad(d.getMonth() + 1) + '-' + pad(d.getDate()) + 'T' + pad(d.getHours()) + ':' + pad(d.getMinutes()));
    }
    open('#checkForm');
  });
  $('#btnAddMore').on('click', function () {
    $('<div class="added-row"><input class="field" name="added" placeholder="새로 발견한 요인" autocomplete="off"><button type="button" class="btn btn-line btn-sm rm-added">－</button></div>')
      .appendTo('#addedWrap').find('input').trigger('focus');
  });
  $(document).on('click', '.rm-added', function () { $(this).closest('.added-row').remove(); });
  var base = Number($('#adjTo').text()) || 0;
  $('#scoreAdj').on('input change', function () {
    var v = Number(this.value);
    $('#adjVal').text((v > 0 ? '+' : '') + v);
    $('#adjTo').text(base + v);
  });

  /* 부서로 넘기기 */
  $('#btnTransfer').on('click', function () { $('#transferRecord').val(''); open('#transferForm'); });
  $(document).on('click', '.to-transfer', function () { $('.dd').removeClass('open'); $('#transferRecord').val(String($(this).data('record'))); open('#transferForm'); });

  /* 인수인계 메모 : +추가 = 공용 메모, 담당자 변경 = 받는 담당자 고르기 */
  $('#btnMemo').on('click', function () { open('#memoForm'); $('#memoText').trigger('focus'); });
  $('#btnHandover').on('click', function () { open('#memoForm'); $('#memoTo').trigger('focus'); if (!$('#memoText').val()) $('#memoText').val('담당자 변경(인수인계). '); });
  $('#memoForm').on('submit', function () {
    var v = $.trim($('#memoText').val());
    if (!v) { Common.toast('메모 내용을 입력하세요.'); return false; }
    if (v.length > 500) { Common.toast('메모는 500자까지 입력할 수 있습니다.'); return false; }   // handover_memo.memo VARCHAR(500)
  });

  /* 재확인 요청 드롭다운 (보관함과 같은 방식) */
  $(document).on('click', '.dd-toggle', function (e) {
    e.stopPropagation();
    if (this.disabled) return;
    var $dd = $(this).closest('.dd');
    $('.dd').not($dd).removeClass('open');
    $dd.toggleClass('open');
    if ($dd.hasClass('open')) {
      var r = this.getBoundingClientRect(), $m = $dd.find('.dd-menu'), w = $m.outerWidth() || 280;
      $m.css({ position: 'fixed', top: r.bottom + 4, left: Math.max(8, Math.min(r.right - w, window.innerWidth - w - 8)), right: 'auto' });
    }
  });
  $(document).on('click', function () { $('.dd').removeClass('open'); });
  $(window).on('scroll resize', function () { $('.dd').removeClass('open'); });
  $scroller.on('scroll', function () { $('.dd').removeClass('open'); });          // 메뉴는 position: fixed → 본문이 움직이면 닫는다
  $(document).on('click', '.dd-menu', function (e) { e.stopPropagation(); });
  $(document).on('click', '.to-survey', function () {
    if (!$('#addItemsForm input[name=factorIds]').val()) { Common.toast('보관함에 없는 건물입니다.'); return; }
    $('#addListId').val($(this).data('id'));
    $('#addItemsForm').trigger('submit');
  });

  $(document).on('click', '.pdf-btn', function () { $('.dd').removeClass('open'); Common.toast('확인서 PDF 는 연동 예정입니다.'); });

  /* ===== 사진 크게 보기 (W05-N-1) : 왼쪽 큰 사진 + 사진 줄, 오른쪽 = 그 사진이 속한 기록 ===== */
  var $v = $('#phViewer'), list = [], cur = 0, lastFocus = null;
  function item(a) {
    var $a = $(a);
    return { src: $a.attr('href'), label: String($a.data('label') || ''), at: String($a.data('at') || ''), from: String($a.data('src') || ''), $rec: $a.closest('.tl-visit') };
  }
  function recPhotos($rec) { return $rec.find('.p-photos .ph').map(function () { return item(this); }).get(); }
  function allPhotos() { return $('#timeline .tl-visit .p-photos .ph').map(function () { return item(this); }).get(); }
  function scrollToEl($el) { $scroller.animate({ scrollTop: $scroller.scrollTop() + $el.offset().top - $scroller.offset().top - 80 }, 250); }

  function show(i) {
    cur = Math.max(0, Math.min(list.length - 1, i));
    var it = list[cur], $r = it.$rec;
    $('#vImg').show().attr({ src: it.src, alt: it.label || '현장 사진' });
    $('#vLabel').text(it.label || '현장 사진');
    $('#vCount').text((cur + 1) + ' / ' + list.length);
    $('#vOrig').attr('href', it.src);
    $('#vWhen').text($r.data('when') || '');
    $('#vBadge').empty().append($r.find('.p-head .badge').first().clone());
    $('#vHead').text($r.data('head') || '');
    var memo = $.trim($r.find('.p-memo .m-text').text()), voice = $r.find('details.p-voice').length > 0;
    $('#vMemo').text(memo).toggle(!!memo);
    $('#vVoice').toggle(voice);
    $('#vMemoWrap, #vMemoHr').toggle(!!memo || voice);
    $('#vThis').text('이 사진' + (it.label ? ' · ' + it.label : ''));
    $('#vAt').text([it.at.length >= 16 ? it.at.substring(5, 16) + ' 촬영' : '', it.from].filter(Boolean).join(' · '));
    var $chips = $r.find('.p-result .chk-row-v .chip, .p-result .add-row-v .chip').clone();
    $('#vChips').empty().append($chips);
    $('#vChkWrap').toggle($chips.length > 0);
    $('#vThumbs button').removeClass('on').eq(cur).addClass('on').each(function () { this.scrollIntoView({ block: 'nearest', inline: 'nearest' }); });
    $('#vPrev').prop('disabled', cur === 0);
    $('#vNext').prop('disabled', cur === list.length - 1);
  }
  $('#vImg').on('error', function () { $(this).hide(); });   /* 사진을 못 읽으면 바탕만 */
  function openViewer(items, start) {
    if (!items.length) return;
    list = items; lastFocus = document.activeElement;
    $('#vThumbs').empty().append(list.map(function (it, i) {
      return $('<button type="button"></button>').attr('aria-label', (i + 1) + '번째 사진' + (it.label ? ' · ' + it.label : '')).data('i', i)
        .append($('<img alt="" loading="lazy">').on('error', function () { $(this).hide(); }).attr('src', it.src));
    }));
    $v.prop('hidden', false);
    show(start || 0);
    $('#vClose').trigger('focus');
  }
  function closeViewer() {
    if ($v.prop('hidden')) return;
    $v.prop('hidden', true);
    $('#vImg').attr('src', '');
    if (lastFocus) $(lastFocus).trigger('focus');
  }

  /* 카드 사진 = 그 기록의 사진만, 오른쪽 사진 칸 · [모두 크게 보기] = 건물 사진 전체. Ctrl · Shift 클릭은 원래대로 새 탭 */
  $(document).on('click', '.p-photos .ph', function (e) {
    if (e.ctrlKey || e.metaKey || e.shiftKey) return;
    e.preventDefault();
    var $rec = $(this).closest('.tl-visit');
    openViewer(recPhotos($rec), $rec.find('.p-photos .ph').index(this));
  });
  $(document).on('click', '#allPhotos .ph', function (e) {
    if (e.ctrlKey || e.metaKey || e.shiftKey) return;
    e.preventDefault();
    var all = allPhotos(), href = $(this).attr('href'), at = 0;
    $.each(all, function (i, it) { if (it.src === href) { at = i; return false; } });
    openViewer(all, at);
  });
  $('#btnAllPhotos').on('click', function () { openViewer(allPhotos(), 0); });
  $('#vPrev').on('click', function () { show(cur - 1); });
  $('#vNext').on('click', function () { show(cur + 1); });
  $('#vThumbs').on('click', 'button', function () { show($(this).data('i')); });
  $('#vClose').on('click', closeViewer);
  $v.on('click', function (e) { if (e.target === this) closeViewer(); });
  $(document).on('keydown', function (e) {
    if ($v.prop('hidden')) return;
    if (e.key === 'Escape') closeViewer();
    else if (e.key === 'ArrowLeft') { e.preventDefault(); show(cur - 1); }
    else if (e.key === 'ArrowRight') { e.preventDefault(); show(cur + 1); }
  });
  /* [타임라인에서 보기] : 창을 닫고 그 기록으로 이동해 잠깐 강조. [녹취록 펼쳐 보기] : 그 기록의 녹취록을 펼친다 */
  function goRecord(openVoice) {
    var $r = list[cur] && list[cur].$rec;
    closeViewer();
    if (!$r || !$r.length) return;
    $('#tlFilter button[data-f="all"]').trigger('click');
    if (openVoice) $r.find('details.p-voice').prop('open', true);
    scrollToEl($r);
    var $p = $r.find('.ah-post').removeClass('flash-on');
    setTimeout(function () { $p.addClass('flash-on'); }, 10);
  }
  $('#vGoTl').on('click', function () { goRecord(false); });
  $('#vVoice').on('click', function () { goRecord(true); });
});
