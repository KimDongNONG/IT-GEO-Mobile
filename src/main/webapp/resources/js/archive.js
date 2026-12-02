/*
 * 보관함 (archive.jsp) : 정렬 · 선택 · 저장 드롭다운 · 행 클릭 → 05 건물 확인 이력 (archivedetail.do)
 */
$(function () {
  var ctx = Common.ctx;

  /* 정렬 · 구 바꾸면 바로 조회 */
  $('#sortSeg button').on('click', function () { $('#sortField').val($(this).data('sort')); $('#filterForm').trigger('submit'); });
  $('#selGu').on('change', function () { $('#selDong').val(''); $('#selAdm').val(''); $('#filterForm').trigger('submit'); });
  $('#selDong').on('change', function () { $('#selAdm').val(''); $('#filterForm').trigger('submit'); });
  $('#selAdm').on('change', function () { $('#filterForm').trigger('submit'); });
  $('#selScen').on('change', function () { $('#filterForm').trigger('submit'); });

  /* 검색창 [×] : 글자가 있을 때만 보이고, 누르면 지운다. 이미 검색한 상태였으면 전체 목록으로 다시 조회 */
  var searched = $.trim($('#archiveQ').val()) !== '';
  $('#archiveQ').on('input', function () { $('#archiveQClear').prop('hidden', this.value === ''); });
  $('#archiveQClear').on('click', function () {
    $('#archiveQ').val('').trigger('focus');
    $(this).prop('hidden', true);
    if (searched) $('#filterForm').trigger('submit');
  });

  /* [상세 필터] 펼치기 · 접기 (펼침 상태는 fopen 으로 같이 보낸다) */
  $('#btnFilter').on('click', function () {
    var open = !$('#filterDetail').is(':visible');
    $('#filterDetail').toggle(open);
    $(this).toggleClass('on', open);
    $('#fopen').val(open);
  });

  /* 선택 */
  function refreshSel() {
    var n = $('.rowChk:checked').length;
    $('#selCount').text(n ? n + '건 선택됨' : '');
    $('#bulkDd, #btnDelete').toggle(n > 0);
    $('.rowChk').each(function () { $(this).closest('tr').toggleClass('sel', this.checked); });
  }
  $('#chkAll').on('change', function () { $('.rowChk').prop('checked', this.checked); refreshSel(); });
  $(document).on('change', '.rowChk', refreshSel);

  /* 드롭다운 */
  $(document).on('click', '.dd-toggle', function (e) {
    e.stopPropagation();
    var $dd = $(this).closest('.dd');
    $('.dd').not($dd).removeClass('open');
    $dd.toggleClass('open');
    /* 표(overflow:hidden) 밖으로 나오도록 버튼 아래에 fixed 로 띄운다 */
    if ($dd.hasClass('open')) {
      var r = this.getBoundingClientRect(), $m = $dd.find('.dd-menu'), w = $m.outerWidth() || 280;
      $m.css({ position: 'fixed', top: r.bottom + 4, left: Math.max(8, Math.min(r.right - w, window.innerWidth - w - 8)), right: 'auto' });
    }
  });
  $(document).on('click', function () { $('.dd').removeClass('open'); });
  $(window).on('scroll resize', function () { $('.dd').removeClass('open'); });
  $(document).on('click', '.dd-menu', function (e) { e.stopPropagation(); });

  /* 현장확인 리스트에 저장 */
  $(document).on('click', '.to-survey', function () {
    var ids = $(this).data('factor') ? [$(this).data('factor')] : $('.rowChk:checked').map(function () { return this.value; }).get();
    if (!ids.length) { Common.toast('선택한 건물이 없습니다.'); return; }
    $('#addListId').val($(this).data('id'));
    $('#addIds').html(ids.map(function (id) { return '<input type="hidden" name="factorIds" value="' + id + '">'; }).join(''));
    $('#addItemsForm').trigger('submit');
  });

  /* 보관함에서 빼기 : 선택한 행 전체 [보관함에서 빼기] 또는 행마다 [저장 ▾] 메뉴 맨 아래 */
  function deleteRows(ids) {
    if (!ids.length) return;
    var first = $.trim($('#archiveTbl tr[data-factor="' + ids[0] + '"] .name').first().text()) || '선택한 건물';
    Common.dialog({
      title: '보관함에서 뺄까요?',
      html: Common.dlgTarget(ids.length > 1 ? first + ' 외 ' + (ids.length - 1) + '건' : first, '선택한 건물 ' + ids.length + '건',
        '방문 리스트에 담긴 건물은 빠지지 않고 남습니다.'),
      okText: ids.length + '건 빼기'
    }).done(function (ok) {
      if (!ok) return;
      $('#delIds').html(ids.map(function (id) { return '<input type="hidden" name="factorIds" value="' + id + '">'; }).join(''));
      $('#deleteForm').trigger('submit');
    });
  }
  $('#btnDelete').on('click', function () { deleteRows($('.rowChk:checked').map(function () { return this.value; }).get()); });
  $(document).on('click', '.row-del', function () { deleteRows([String($(this).data('factor'))]); });

  /* 행 클릭 → 05 건물 확인 이력 */
  $('#archiveTbl tbody').on('click', 'tr[data-id]', function (e) {
    if ($(e.target).closest('input, label, button, .dd, a').length) return;   // 체크 칸(label) 클릭은 선택만
    location.href = Common.url('archivedetail.do?bldId=' + encodeURIComponent(String($(this).data('id'))));
  });

  /* 한 페이지 줄 수 = 화면 높이에 맞춤 (2026-11-29, revision112721 2-10) : 표와 페이지 번호가 스크롤 없이 한 화면에.
     표 윗줄 위치 · 한 줄 높이로 들어갈 줄 수(5~30)를 구해 size 로 보낸다. 서버(ArchiveService)도 5~30 으로 자른다.
     지금 받은 size 와 다르면 그 size 로 1페이지를 다시 받는다 (처음 들어올 때 · 창 크기가 달라졌을 때 한 번). 탭 · 페이지 링크는 filterQs 로 size 를 이어 받는다 */
  /* 2026-12-01 : 줄 수가 정해질 때까지 표 · 페이지 번호를 숨겨 둔다(archive.jsp 가 html 에 arc-fitting). 다시 받지 않을 때만 보인다 */
  function showTable() { document.documentElement.classList.remove('arc-fitting'); }
  setTimeout(showTable, 1500);                                           // 혹시 다시 받기가 늦거나 막혀도 표가 계속 숨지 않게
  (function fitRows() {
    var $t = $('#archiveTbl'), $rows = $t.find('tbody tr[data-id]');
    if (!$rows.length) { showTable(); return; }
    var MIN = 5, MAX = 30, PAGER = 32 + 16;                              // 페이지 번호 줄(높이 + 위 여백)
    var BOTTOM = (parseFloat($('.arc-page').css('padding-bottom')) || 20) + 4;   // 페이지 아래 여백 (+ 테두리 여유)
    /* 2026-12-01 : 첫 줄 높이를 재지 않고 고정값(pages.css #archiveTbl tr height 와 같은 값)으로 계산.
       줄마다 59 · 60px 로 달라 페이지마다 줄 수가 바뀌고 → 1페이지로 다시 받아 페이지 번호가 안 넘어가던 문제 */
    var ROW_H = 60;
    var top = $t.find('tbody')[0].getBoundingClientRect().top + window.scrollY;
    var n = Math.max(MIN, Math.min(MAX, Math.floor((window.innerHeight - top - PAGER - BOTTOM) / ROW_H)));
    $('<input type="hidden" name="size">').val(n).appendTo('#filterForm');   // 필터 · 정렬로 다시 조회해도 같은 줄 수
    /* 이 줄 수를 쿠키에 적어 둔다 → 다음에 size 없이 들어와도(상단 탭 · 저장 뒤) 서버가 처음부터 이 줄 수로 그린다 (ArchiveController.sizeCookie) */
    try { document.cookie = 'itgeoArcSize=' + n + '; path=' + (ctx || '/') + '; max-age=31536000; SameSite=Lax'; } catch (e) {}
    var cur = Number($t.data('size')) || 0, total = Number($t.data('total')) || 0, page = Number($t.data('page')) || 1;
    if (n === cur || (total <= cur && total <= n)) { showTable(); return; }   // 이미 맞음 · 한 페이지에 다 들어감
    var u = new URL(location.href);
    u.searchParams.set('size', n);
    /* 창 높이가 바뀌어 줄 수만 달라졌으면 보던 첫 줄이 들어 있는 페이지로 (1페이지로 돌아가지 않게) */
    var keep = Math.floor((page - 1) * cur / n) + 1;
    if (keep > 1) u.searchParams.set('page', keep); else u.searchParams.delete('page');
    location.replace(u.toString());
  })();
});
