package itgeo.report;

import java.util.List;

import itgeo.to.AiReportTO;

/**
 * AI 현장 확인보고서 → HTML. 화면 미리보기(fragment)와 PDF(document, XHTML)가 같은 내용 · 같은 순서로 그린다.
 * 모든 글자는 esc() 로 이스케이프한다 (LLM 응답 · 기록 내용에 태그가 들어 있어도 글자로 보인다).
 */
public final class ReportHtml {

	private ReportHtml() {}

	/** 미리보기 모달 안에 넣는 조각 (스타일은 pages.css 의 .rp-doc) */
	public static String fragment(AiReportTO rp) {
		StringBuilder h = new StringBuilder();
		h.append("<div class=\"rp-doc\">");
		body(h, rp);
		h.append("</div>");
		return h.toString();
	}

	/**
	 * PDF 용 XHTML 문서 (2026-12-02 한 장 브리핑형). 번호 붙은 칸 대신 : 머리 띠(건물 · 취약도 · 지금 상태) → 핵심 숫자 →
	 * 위치 지도(가운데 핀) + 주변 건물 → 한눈에 보기 → 경과 막대 → 현장 확인 내용 → 거주 가구 표 → 현장 사진 + 한 줄 → 종합 의견 · 후속 조치 → 붙임 표.
	 * openhtmltopdf 는 flex · grid 를 못 쓰므로 배치는 표로 한다. XHTML 이라 &amp;nbsp; 대신 &amp;#160;
	 */
	public static String document(AiReportTO rp, String fontFamily) {
		if (rp.getPlace() == null) return legacyDocument(rp, fontFamily);   // 예전 형식 초안 (세션에 남아 있던 것)
		String f = fontFamily;
		StringBuilder h = new StringBuilder();
		h.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
				.append("<html xmlns=\"http://www.w3.org/1999/xhtml\" lang=\"ko\"><head><meta charset=\"UTF-8\"/>")
				.append("<title>").append(esc(rp.getTitle())).append("</title><style>")
				.append("@page { size: A4; margin: 13mm 13mm 14mm 13mm; @bottom-left { content: '").append(esc(rp.getTitle()).replace("'", "")).append("'; font-family: '").append(f).append("'; font-size: 7pt; color: #9aa3ad; }")
				.append(" @bottom-right { content: counter(page) ' / ' counter(pages); font-family: '").append(f).append("'; font-size: 7pt; color: #9aa3ad; } }")
				.append("body { font-family: '").append(f).append("'; font-size: 9pt; line-height: 1.5; color: #1d232b; margin: 0; }")
				.append("table { border-collapse: collapse; width: 100%; }")
				.append("td, th { vertical-align: top; text-align: left; }")
				// 머리 띠
				.append(".hd { background: #1f2d3d; color: #fff; border-radius: 8pt; }")
				.append(".hd td { padding: 11pt 14pt; vertical-align: middle; }")
				.append(".kick { font-size: 7.5pt; color: #9cc4f0; letter-spacing: 1pt; margin: 0 0 2pt; }")
				.append(".nm { font-size: 16pt; font-weight: bold; margin: 0; line-height: 1.3; }")
				.append(".ad { font-size: 8.5pt; color: #c5ced8; margin: 2pt 0 0; }")
				.append(".sc { text-align: right; white-space: nowrap; }")
				.append(".sc-l { font-size: 7.5pt; color: #9cc4f0; }")
				.append(".sc-n { font-size: 22pt; font-weight: bold; line-height: 1.1; }")
				.append(".sc-a { font-size: 9pt; color: #c5ced8; }")
				.append(".st { display: inline-block; margin-top: 4pt; padding: 2pt 8pt; border-radius: 9pt; background: #448ede; color: #fff; font-size: 8pt; font-weight: bold; }")
				.append(".meta { font-size: 7.5pt; color: #6b7682; margin: 5pt 2pt 8pt; }")
				// 핵심 숫자
				.append(".chips td { width: 25%; padding: 0 3pt; } .chips td:first-child { padding-left: 0; } .chips td:last-child { padding-right: 0; }")
				.append(".chip { border: 0.8pt solid #dfe5ec; border-radius: 6pt; padding: 5pt 8pt; }")
				.append(".chips { table-layout: fixed; } .chip-l { font-size: 7pt; color: #6b7682; } .chip-v { font-size: 9.5pt; font-weight: bold; color: #1d232b; line-height: 1.35; }")
				// 칸 제목
				.append(".sec { font-size: 10pt; font-weight: bold; color: #1f2d3d; margin: 12pt 0 5pt; padding-left: 6pt; border-left: 3pt solid #448ede; line-height: 1.2; }")
				.append(".sec small { font-weight: normal; color: #8a94a0; font-size: 7.5pt; margin-left: 4pt; }")
				// 지도 + 주변
				.append(".lay { table-layout: fixed; }")
				.append(".map-img { width: 108mm; border-radius: 6pt; }")
				.append(".map-none { height: 60mm; border: 0.8pt dashed #c9d1da; border-radius: 6pt; color: #8a94a0; text-align: center; padding-top: 27mm; font-size: 8.5pt; }")
				.append(".nb td { padding: 3.5pt 0; border-bottom: 0.5pt solid #edf0f4; font-size: 8.5pt; }")
				.append(".nb .d { text-align: right; color: #448ede; font-weight: bold; white-space: nowrap; width: 12mm; }")
				.append(".nb .u { color: #8a94a0; font-size: 7.5pt; }")
				.append(".mix { font-size: 7.5pt; color: #6b7682; margin-top: 5pt; line-height: 1.45; }")
				// 한눈에 보기
				.append(".sum { background: #eef5fd; border-radius: 6pt; padding: 8pt 11pt; font-size: 9.5pt; line-height: 1.6; }")
				// 경과 막대
				.append(".stp td { text-align: center; padding: 0 2pt; vertical-align: top; }")
				.append(".dot { width: 9pt; height: 9pt; border-radius: 5pt; background: #448ede; margin: 0 auto 3pt; }")
				.append(".dot.last { background: #1f2d3d; }")
				.append(".bar { height: 1.4pt; background: #c9dcf3; margin: 4pt 0 -6pt; }")
				.append(".stp-d { font-size: 7pt; color: #8a94a0; } .stp-w { font-size: 8pt; font-weight: bold; } .stp-s { font-size: 7pt; color: #6b7682; }")
				// 확인 내용
				.append(".fd td { padding: 2.5pt 0; font-size: 9pt; } .fd .b { width: 10pt; color: #448ede; font-weight: bold; }")
				// 거주 가구
				.append(".hh-sum { font-size: 8.5pt; margin: 0 0 4pt; }")
				.append(".hh { table-layout: fixed; } .hh tr { page-break-inside: avoid; } .hh th { white-space: nowrap; background: #f3f6f9; font-size: 7.5pt; color: #5b6672; padding: 4pt 4pt; border-bottom: 0.8pt solid #dfe5ec; }")
				.append(".hh td { font-size: 8pt; padding: 4pt 4pt; border-bottom: 0.5pt solid #edf0f4; }")
				.append(".hh .r { text-align: center; font-weight: bold; color: #448ede; width: 7mm; }")
				.append(".keep { page-break-inside: avoid; }")
				.append(".hh-note { font-size: 7pt; color: #8a94a0; margin-top: 3pt; }")
				// 사진
				.append(".ph { table-layout: fixed; } .ph td { width: 33.33%; padding: 0 3pt 8pt; } .ph td:first-child { padding-left: 0; } .ph td:last-child { padding-right: 0; }")
				.append(".ph-box { border: 0.6pt solid #dfe5ec; border-radius: 6pt; page-break-inside: avoid; }")
				.append(".ph-img { width: 58mm; border-radius: 6pt 6pt 0 0; display: block; }")
				.append(".ph-cap { padding: 5pt 7pt 6pt; } .ph-n { font-size: 8.5pt; font-weight: bold; line-height: 1.4; } .ph-m { font-size: 7pt; color: #8a94a0; margin-top: 2pt; }")
				.append(".ph-warn { font-size: 7pt; color: #8a94a0; margin: -2pt 0 0; }")
				// 의견 · 조치
				.append(".op { border: 0.8pt solid #dfe5ec; border-radius: 6pt; padding: 9pt 11pt; page-break-inside: avoid; }")
				.append(".op-t { font-size: 9.5pt; line-height: 1.6; margin: 0 0 6pt; }")
				.append(".ac td { padding: 2.5pt 0; font-size: 9pt; } .ac .bx { width: 12pt; } .box { width: 7pt; height: 7pt; border: 0.9pt solid #448ede; border-radius: 1.5pt; margin-top: 2.5pt; }")
				.append(".foot { font-size: 7pt; color: #8a94a0; margin-top: 8pt; }")
				// 붙임
				.append(".ap { page-break-before: always; }")
				.append(".hist th { background: #f3f6f9; font-size: 7.5pt; color: #5b6672; padding: 4pt; border-bottom: 0.8pt solid #dfe5ec; }")
				.append(".hist td { font-size: 7.5pt; padding: 4pt; border-bottom: 0.5pt solid #edf0f4; }")
				.append(".hist td:first-child { white-space: nowrap; }")
				.append("</style></head><body>");

		// ===== 머리 띠 =====
		h.append("<table class=\"hd\"><tr><td>")
				.append("<p class=\"kick\">현장 확인 브리핑</p>")
				.append("<p class=\"nm\">").append(esc(rp.getPlace())).append("</p>")
				.append("<p class=\"ad\">").append(esc(rp.getAddr())).append(" · ").append(esc(rp.getUseText())).append("</p>")
				.append("</td><td class=\"sc\">")
				.append("<div class=\"sc-l\">취약도 (현장 보정 후)</div>")
				.append("<div class=\"sc-n\">").append(rp.getAdjustedScore()).append("<span class=\"sc-a\"> 점</span></div>")
				.append("<div class=\"sc-a\">저장 ").append(rp.getSavedScore()).append("점 · 보정 ").append(esc(rp.getAdjText())).append("</div>")
				.append(blank(rp.getStatusTitle()) ? "" : "<span class=\"st\">" + esc(rp.getStatusTitle()) + "</span>")
				.append("</td></tr></table>");
		h.append("<p class=\"meta\">조사 기간 ").append(esc(rp.getPeriodFrom())).append(" ~ ").append(esc(rp.getPeriodTo()))
				.append(" · 현장조사이력 ").append(rp.getRecordCnt()).append("건 · 작성 ").append(esc(rp.getCreatedAt()))
				.append(blank(rp.getWriter()) ? "" : " · " + esc(rp.getWriter())).append("</p>");

		// ===== 핵심 숫자 =====
		h.append("<table class=\"chips\"><tr>");
		for (String[] c : rp.getChips())
			h.append("<td><div class=\"chip\"><div class=\"chip-l\">").append(esc(c[0])).append("</div><div class=\"chip-v\">").append(esc(c[1])).append("</div></div></td>");
		h.append("</tr></table>");

		// ===== 위치 + 주변 건물 =====
		h.append("<p class=\"sec\">위치와 주변<small>가운데 핀 = 대상 건물 · 점선 원 = 반경 100m</small></p>");
		h.append("<table class=\"lay\"><tr><td style=\"width:111mm; padding-right:3mm;\">");
		if (blank(rp.getMapImg())) h.append("<div class=\"map-none\">지도를 불러오지 못했습니다</div>");
		else h.append("<img class=\"map-img\" src=\"").append(rp.getMapImg()).append("\" alt=\"위치 지도\"/>");
		h.append("</td><td>");
		if (rp.getNearby().isEmpty()) h.append("<p class=\"mix\">반경 100m 안에 다른 건물이 없습니다.</p>");
		else {
			h.append("<table class=\"nb\">");
			for (String[] n : rp.getNearby())
				h.append("<tr><td>").append(esc(n[0])).append("<br/><span class=\"u\">").append(esc(n[1])).append("</span></td><td class=\"d\">").append(esc(n[2])).append("</td></tr>");
			h.append("</table>");
		}
		h.append("<p class=\"mix\">").append(esc(rp.getNearbyMix())).append("</p>");
		h.append("</td></tr></table>");

		// ===== 한눈에 보기 =====
		if (!blank(rp.getSummary())) h.append("<p class=\"sec\">한눈에 보기<small>AI 정리</small></p><div class=\"sum\">").append(esc(rp.getSummary())).append("</div>");

		// ===== 경과 =====
		if (!rp.getSteps().isEmpty()) {
			h.append("<p class=\"sec\">지나온 경과</p><div class=\"bar\"></div><table class=\"stp\"><tr>");
			int n = rp.getSteps().size();
			for (int i = 0; i < n; i++) {
				String[] s = rp.getSteps().get(i);
				h.append("<td style=\"width:").append(String.format(java.util.Locale.ROOT, "%.2f", 100.0 / n)).append("%;\"><div class=\"dot").append(i == n - 1 ? " last" : "").append("\"></div>")
						.append("<div class=\"stp-d\">").append(esc(s[0])).append("</div><div class=\"stp-w\">").append(esc(s[1])).append("</div><div class=\"stp-s\">").append(esc(s[2])).append("</div></td>");
			}
			h.append("</tr></table>");
		}

		// ===== 현장 확인 내용 =====
		if (!rp.getFindings().isEmpty()) {
			h.append("<p class=\"sec\">현장에서 확인한 것<small>AI 정리</small></p><table class=\"fd\">");
			for (String s : rp.getFindings()) h.append("<tr><td class=\"b\">·</td><td>").append(esc(s)).append("</td></tr>");
			h.append("</table>");
		}

		// ===== 거주 가구 =====
		h.append("<div class=\"keep\"><p class=\"sec\">거주 가구<small>가점 순 우선 확인 가구</small></p>");
		h.append("<p class=\"hh-sum\">").append(esc(rp.getHhSummary())).append("</p>");
		if (!rp.getHouseholds().isEmpty()) {
			h.append("<table class=\"hh\"><thead><tr><th style=\"width:9mm\">순위</th><th style=\"width:13mm\">층</th><th style=\"width:25mm\">세대주</th><th style=\"width:22mm\">가구</th><th style=\"width:11mm\">가점</th><th>취약 유형</th><th>확인해 볼 제도</th><th style=\"width:20mm\">복지 연계</th></tr></thead><tbody>");
			for (String[] r : rp.getHouseholds()) {
				h.append("<tr><td class=\"r\">").append(esc(r[0])).append("</td>");
				for (int i = 1; i < r.length; i++) h.append("<td>").append(esc(r[i])).append("</td>");
				h.append("</tr>");
			}
			h.append("</tbody></table><p class=\"hh-note\">이름 · 생년월일은 화면과 같이 가린 값입니다. 상세 인적 사항과 동 · 호수는 행복e음에서 확인하세요. '확인해 볼 제도'는 판정이 아니라 물어볼 항목입니다.</p>");
		}
		h.append("</div>");

		// ===== 현장 사진 =====
		if (!rp.getPhotos().isEmpty()) {
			h.append("<p class=\"sec\">현장 사진<small>AI 판독 : 보이는 것만 적은 참고 의견 · 현장 재확인 필요</small></p><table class=\"ph\">");
			List<AiReportTO.Photo> ps = rp.getPhotos();
			for (int i = 0; i < ps.size(); i += 3) {
				h.append("<tr>");
				for (int j = i; j < i + 3; j++) {
					h.append("<td>");
					if (j < ps.size()) {
						AiReportTO.Photo p = ps.get(j);
						h.append("<div class=\"ph-box\"><img class=\"ph-img\" src=\"").append(p.getImg()).append("\" alt=\"사진 ").append(p.getNo()).append("\"/>")
								.append("<div class=\"ph-cap\"><div class=\"ph-n\">").append(esc(p.getNote())).append("</div>")
								.append("<div class=\"ph-m\">사진 #").append(p.getNo()).append(blank(p.getDate()) ? "" : " · " + esc(p.getDate()))
								.append(blank(p.getLabel()) ? "" : " · " + esc(p.getLabel())).append("</div></div></div>");
					}
					h.append("</td>");
				}
				h.append("</tr>");
			}
			h.append("</table>");
		}

		// ===== 종합 의견 · 후속 조치 =====
		if (!blank(rp.getOpinion()) || !rp.getActions().isEmpty()) {
			h.append("<p class=\"sec\">종합 의견과 후속 조치<small>AI 정리</small></p><div class=\"op\">");
			if (!blank(rp.getOpinion())) h.append("<p class=\"op-t\">").append(esc(rp.getOpinion())).append("</p>");
			if (!rp.getActions().isEmpty()) {
				h.append("<table class=\"ac\">");
				for (String a : rp.getActions()) h.append("<tr><td class=\"bx\"><div class=\"box\"></div></td><td>").append(esc(a)).append("</td></tr>");
				h.append("</table>");
			}
			h.append("</div>");
		}
		h.append("<p class=\"foot\">'AI 정리' 칸은 현장조사이력을 바탕으로 AI 가 쓴 초안입니다. 지도 · 주변 건물 · 거주 가구 · 경과는 시스템 기록 그대로입니다. 담당자가 사실관계를 확인한 뒤 사용해 주세요. 지도 © 브이월드</p>");

		// ===== 붙임 =====
		h.append("<div class=\"ap\"><p class=\"sec\">붙임. 사용한 현장조사이력<small>").append(rp.getRecordCnt()).append("건</small></p>");
		h.append("<table class=\"hist\"><thead><tr><th style=\"width:19%\">방문 일시</th><th style=\"width:14%\">담당자</th><th style=\"width:10%\">방문 결과</th><th style=\"width:19%\">현장 체크</th><th>관찰 메모</th></tr></thead><tbody>");
		for (String[] r : rp.getHistory()) {
			h.append("<tr>");
			for (String c : r) h.append("<td>").append(esc(c)).append("</td>");
			h.append("</tr>");
		}
		h.append("</tbody></table></div>");
		h.append("</body></html>");
		return h.toString();
	}

	private static boolean blank(String s) {
		return s == null || s.isBlank();
	}

	/** 예전 형식 PDF (번호 칸 6개). 형식을 바꾸기 전에 만든 세션 초안용 */
	static String legacyDocument(AiReportTO rp, String fontFamily) {
		StringBuilder h = new StringBuilder();
		h.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
				.append("<html xmlns=\"http://www.w3.org/1999/xhtml\" lang=\"ko\"><head><meta charset=\"UTF-8\"/>")
				.append("<title>").append(esc(rp.getTitle())).append("</title><style>")
				.append("@page { size: A4; margin: 18mm 16mm 18mm 16mm; @bottom-center { content: counter(page) ' / ' counter(pages); font-family: '").append(fontFamily).append("'; font-size: 8pt; color: #888; } }")
				.append("body { font-family: '").append(fontFamily).append("'; font-size: 10pt; line-height: 1.6; color: #111; }")
				.append(".rp-title { text-align: center; font-size: 18pt; font-weight: bold; margin: 0 0 4pt; }")
				.append(".rp-sub { text-align: center; font-size: 9pt; color: #555; margin: 0 0 14pt; }")
				.append("table { width: 100%; border-collapse: collapse; margin: 0 0 12pt; }")
				.append("th, td { border: 0.6pt solid #999; padding: 4pt 6pt; vertical-align: top; text-align: left; font-size: 9pt; }")
				.append("th { background: #eef1f5; font-weight: bold; }")
				.append(".rp-facts th { width: 24%; }")
				.append("h2 { font-size: 12pt; margin: 14pt 0 6pt; padding-bottom: 3pt; border-bottom: 1pt solid #333; }")
				.append("p { margin: 0 0 4pt; }")
				.append(".rp-hist th:nth-child(1) { width: 20%; } .rp-hist th:nth-child(2) { width: 15%; } .rp-hist th:nth-child(3) { width: 11%; } .rp-hist th:nth-child(4) { width: 18%; }")
				.append(".rp-hist td:nth-child(1) { white-space: nowrap; }")
				.append(".rp-foot { margin-top: 16pt; font-size: 8.5pt; color: #666; }")
				.append("</style></head><body>");
		body(h, rp);
		h.append("</body></html>");
		return h.toString();
	}

	private static void body(StringBuilder h, AiReportTO rp) {
		h.append("<h1 class=\"rp-title\">현장 확인보고서</h1>");
		h.append("<p class=\"rp-sub\">").append(esc(rp.getTitle())).append(" · 작성 ").append(esc(rp.getCreatedAt()))
				.append(rp.getWriter() == null || rp.getWriter().isBlank() ? "" : " · " + esc(rp.getWriter())).append("</p>");

		h.append("<table class=\"rp-facts\"><tbody>");
		for (String[] f : rp.getFacts()) h.append("<tr><th>").append(esc(f[0])).append("</th><td>").append(esc(f[1])).append("</td></tr>");
		h.append("</tbody></table>");

		for (AiReportTO.Section s : rp.getSections()) {
			h.append("<h2>").append(esc(s.getHeading())).append("</h2>");
			for (String line : (s.getBody() == null ? "" : s.getBody()).split("\\r?\\n")) {
				if (line.isBlank()) continue;
				h.append("<p>").append(esc(line.trim())).append("</p>");
			}
		}

		h.append("<h2>붙임. 사용한 현장조사이력 (").append(rp.getRecordCnt()).append("건)</h2>");
		h.append("<table class=\"rp-hist\"><thead><tr><th>방문 일시</th><th>담당자</th><th>방문 결과</th><th>현장 체크</th><th>관찰 메모</th></tr></thead><tbody>");
		for (String[] r : rp.getHistory()) {
			h.append("<tr>");
			for (String c : r) h.append("<td>").append(esc(c)).append("</td>");
			h.append("</tr>");
		}
		h.append("</tbody></table>");
		h.append("<p class=\"rp-foot\">이 보고서의 본문(1 ~ " + rp.getSections().size() + ")은 현장조사이력을 바탕으로 AI 가 정리한 초안입니다. 담당자가 사실관계를 확인한 뒤 사용해 주세요.</p>");
	}

	/** HTML · XML 이스케이프 (XHTML 에 못 쓰는 제어문자도 뺀다) */
	public static String esc(String s) {
		if (s == null) return "";
		StringBuilder sb = new StringBuilder(s.length() + 16);
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			switch (c) {
				case '&': sb.append("&amp;"); break;
				case '<': sb.append("&lt;"); break;
				case '>': sb.append("&gt;"); break;
				case '"': sb.append("&quot;"); break;
				case '\'': sb.append("&#39;"); break;
				default:
					if (c < 0x20 && c != '\n' && c != '\t' && c != '\r') break;   // XML 1.0 에서 못 쓰는 글자
					sb.append(c);
			}
		}
		return sb.toString();
	}
}
