package itgeo.service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import itgeo.dao.AiReportDAO;
import itgeo.report.HwpxReportWriter;
import itgeo.report.PdfReportWriter;
import itgeo.report.ReportMap;
import itgeo.to.NearbyTO;
import itgeo.to.ResidentCountTO;
import itgeo.to.ResidentTO;
import itgeo.to.TimelineTO;
import itgeo.to.AiReportTO;
import itgeo.to.AnalysisCriteriaTO;
import itgeo.to.ArchiveDetailTO;
import itgeo.to.BuildingTO;
import itgeo.to.MemberTO;
import itgeo.to.MemoTO;
import itgeo.to.PhotoTO;
import itgeo.to.RecordTO;
import itgeo.to.TransferTO;

/**
 * AI 현장 확인보고서 (05 건물 확인 이력 → [AI 현장 확인보고서 생성]).
 *  1) generate : 그 시설의 현장조사이력 전부(+ 모바일 앱 기록의 항목 점수 · 거주자 상태 · 필요한 지원 · 녹취록, 이관 · 인수인계)를 LLM 에 주고 본문을 받아 초안을 만든다
 *  2) save     : 초안을 고른 포맷(PDF · HWPX)으로 그려 app.report.dir/<건물ID>/ 에 저장하고 ai_report 에 남긴다
 * 보고서명 = 사용한 현장조사이력의 가장 오래된 날짜 ~ 가장 최근 날짜 + " AI 보고서" (예: 2025.10.14~2026.11.22 AI 보고서)
 */
@Service
public class AiReportService {

	public static final List<String> FORMATS = List.of("PDF", "HWPX");

	/**
	 * 본문 칸 제목 (HWPX · 미리보기 조각에서 쓰는 순서). 2026-12-02 : AI 는 짧은 조각(JSON)만 쓰고, PDF 는 한 장 브리핑형으로 그린다.
	 * AI JSON 키 : summary · progress · findings[] · photoNotes[{no, note}] · living · opinion · actions[]
	 */
	static final String[] HEADINGS = {
			"1. 한눈에 보기", "2. 현장조사 경과", "3. 현장 확인 내용", "4. 현장 사진 판독", "5. 거주 환경 및 지원 필요 사항", "6. 종합 의견 및 후속 조치" };

	/** 보고서 표에 넣는 우선 확인 가구 수 (가점 순) */
	static final int HH_MAX = 5;

	private static final ObjectMapper JSON = new ObjectMapper();
	private static final DateTimeFormatter DOT = DateTimeFormatter.ofPattern("yyyy.MM.dd");

	@Autowired
	ArchiveService archiveService;

	@Autowired
	LlmService llmService;

	@Autowired
	AiReportDAO dao;

	@Autowired
	MobileService mobileService;

	/** 사진 판독 : 보고서 한 번에 보내는 사진 수 · 한 기록에서 고르는 수 · 파일 크기 상한 (앱은 1280px · JPEG 70% 로 줄여 보냄) */
	static final int PHOTO_MAX = 8, PHOTO_PER_RECORD = 4, PHOTO_MAX_BYTES = 4 * 1024 * 1024;

	/** LLM 에 보내는 사진 1장 : 번호(프롬프트의 "사진 #n") · 어느 기록인지(recs 순서) · 라벨 · data URL · 파일 · 방문 일시 */
	static class PhotoRef {
		int no; int recIdx; long recordId; String label; String dataUrl; Path file; String date;
	}

	@Autowired
	MapService mapService;

	@Autowired
	ResidentService residentService;

	@Autowired
	ReportMap reportMap;

	@Autowired
	PdfReportWriter pdfWriter;

	@Autowired
	HwpxReportWriter hwpxWriter;

	@Value("${app.report.dir:}")
	String reportDir;

	/** 보고서 초안 만들기 (LLM 호출). 건물이 없으면 IllegalArgumentException, 현장조사이력이 없으면 IllegalStateException */
	public AiReportTO generate(MemberTO member, String bldId, String format) {
		String fmt = format == null ? "" : format.trim().toUpperCase();
		if (!FORMATS.contains(fmt)) throw new IllegalArgumentException("보고서 포맷을 골라 주세요. (PDF · 한글)");
		ArchiveDetailTO d = archiveService.getArchiveDetail(bldId, member.getUserId(), member.isGuUser() ? member.getSggCd() : null);
		if (d == null) throw new IllegalArgumentException("건물을 찾을 수 없습니다.");
		if (d.getRecords().isEmpty()) throw new IllegalStateException("현장조사이력이 없어 보고서를 만들 수 없습니다.");

		// 오래된 기록부터 (경과 순서). 화면 타임라인은 최근이 위
		List<RecordTO> recs = new ArrayList<>(d.getRecords());
		recs.sort(Comparator.comparing(RecordTO::getVisitedAt, Comparator.nullsLast(Comparator.naturalOrder())).thenComparing(RecordTO::getRecordId));
		int appCnt = 0;      // 모바일 앱에서 저장한 기록 수 (survey_record_detail 이 있는 기록)
		int sttWait = 0, sttFail = 0, sttCut = 0;   // [녹음 STT] 녹취록 대기 · 변환 중 / 실패 / 앞부분만 저장 기록 수
		for (RecordTO r : recs) {
			if (r.isFromApp()) appCnt++;
			if (r.isVoiceBusy()) sttWait++;
			if ("FAILED".equals(r.getVoiceState())) sttFail++;
			if (r.isVoiceTruncated()) sttCut++;
		}
		// 대기 · 변환 중인 녹취록이 있으면 빠진 채로 보고서가 나가지 않게 막는다 (30분 녹음도 보통 2분 안에 끝남)
		if (sttWait > 0) throw new IllegalStateException("녹취록 변환 중인 기록이 " + sttWait + "건 있습니다. 변환이 끝난 뒤 다시 생성해 주세요.");

		// 보고서 기간 = 사용한 현장조사이력 중 가장 오래된 날 ~ 가장 최근 날
		LocalDate from = LocalDate.parse(recs.get(0).getVisitedAt().substring(0, 10));
		LocalDate to = LocalDate.parse(recs.get(recs.size() - 1).getVisitedAt().substring(0, 10));

		AiReportTO rp = new AiReportTO();
		rp.setDraftId(UUID.randomUUID().toString());
		rp.setBldId(bldId);
		rp.setFormat(fmt);
		rp.setTitle(title(from, to));
		rp.setPeriodFrom(from.toString());
		rp.setPeriodTo(to.toString());
		rp.setRecordCnt(recs.size());
		rp.setCreatedAt(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")));
		rp.setWriter(join(" ", member.getUserNm(), member.getRankNm()) + (blank(member.getDeptNm()) ? "" : " · " + member.getDeptNm()));

		BuildingTO b = d.getBuilding();
		String place = placeName(b);
		rp.getFacts().add(new String[] { "대상 시설", place });
		rp.getFacts().add(new String[] { "주소", nvl(b.getAddr()) });
		rp.getFacts().add(new String[] { "용도 · 규모", nvl(b.getUseNm(), "용도 미상") + floors(b) });
		rp.getFacts().add(new String[] { "취약도", d.getSavedScore() + "점 → 현장 확인 보정 " + d.getAdjustedScore() + "점 (" + d.getAdjText() + ")" + scoreSource(d) });
		rp.getFacts().add(new String[] { "사전 탐지 요인", blank(d.getDetectedText()) ? "없음" : d.getDetectedText() });
		rp.getFacts().add(new String[] { "조사 기간", from.format(DOT) + " ~ " + to.format(DOT) + " (현장조사이력 " + recs.size() + "건)" });
		rp.getFacts().add(new String[] { "모바일 앱 연동", (appCnt == 0 ? "앱에서 저장한 기록 없음" : "현장조사이력 중 모바일 앱 기록 " + appCnt + "건")
				+ (sttFail > 0 ? " (녹취록 변환 실패 " + sttFail + "건 : 보고서에 녹취 내용 미반영)" : "")
				+ (sttCut > 0 ? " (녹취록이 너무 길어 앞부분만 저장된 기록 " + sttCut + "건)" : "") });
		rp.getFacts().add(new String[] { "부서 이관", blank(d.getTransferDept()) ? "없음" : d.getTransferDept() });

		// 붙임 표 : 현장조사이력 날짜순. 앱 기록은 방문 결과 뒤에 (앱), 메모 뒤에 항목 점수 · 사진 · 녹취록 유무
		for (RecordTO r : recs) {
			StringBuilder memo = new StringBuilder(nvl(r.getContent()));
			if (r.isFromApp()) {
				if (!r.getScores().isEmpty()) memo.append(memo.length() > 0 ? " / " : "").append("항목 점수 ").append(r.getScoreText());
				if (!r.getPhotos().isEmpty()) memo.append(memo.length() > 0 ? " / " : "").append("사진 ").append(r.getPhotos().size()).append("장");
			}
			if (!blank(r.getTranscript())) memo.append(memo.length() > 0 ? " / " : "").append("녹취록 있음");
			else if ("FAILED".equals(r.getVoiceState())) memo.append(memo.length() > 0 ? " / " : "").append("녹취록 변환 실패");
			rp.getHistory().add(new String[] {
					r.getVisitedAt(),
					join(" ", r.getUserNm(), r.getRankNm()),
					r.getResultLabel() + (r.isFromApp() ? " (앱)" : ""),
					blank(r.getCheckText()) ? "-" : r.getCheckText(),
					memo.length() == 0 ? "-" : memo.toString() });
		}

		// 사진 판독 (2026-11-30) : 최근 기록부터 기록당 4장 · 모두 8장까지. 파일을 못 읽은 사진은 건너뜀
		int photoAll = 0;
		for (RecordTO r : recs) photoAll += r.getPhotos().size();
		List<PhotoRef> photos = pickPhotos(recs);
		rp.getFacts().add(new String[] { "현장 사진 판독", photoAll == 0 ? "사진 없음"
				: "사진 " + photos.size() + "장 AI 판독" + (photos.size() < photoAll ? " (전체 " + photoAll + "장 중 최근 사진)" : "") + " · 보이는 것만 적은 참고 의견으로 현장 재확인 필요" });

		// ===== 한 장 브리핑형 (2026-12-02) : 그림 · 숫자는 DB 에서 바로, AI 는 짧은 문장만 =====
		rp.setPlace(place);
		rp.setAddr(nvl(b.getAddr()));
		rp.setUseText(nvl(b.getUseNm(), "용도 미상") + floors(b));
		rp.setSavedScore(d.getSavedScore());
		rp.setAdjustedScore(d.getAdjustedScore());
		rp.setAdjText(d.getAdjText());
		rp.setStatusTitle(d.getStatusTitle());
		rp.getChips().add(new String[] { "현장 확인", recs.size() + "회" });
		rp.getChips().add(new String[] { "현장 사진", photoAll + "장" });
		rp.getChips().add(new String[] { "부서 이관", blank(d.getTransferDept()) ? "없음" : d.getTransferDept() });
		rp.getChips().add(new String[] { "사전 탐지 요인", blank(d.getDetectedText()) ? "없음" : d.getDetectedText() });
		rp.setMapImg(reportMap.image(b.getLng(), b.getLat()));
		fillNearby(rp, mapService.getNearbyList(bldId, b.getLng(), b.getLat(), ReportMap.RADIUS_M));
		fillSteps(rp, d);
		fillHouseholds(rp, d.getResidents(), residentService.getResidentList(bldId));

		List<String> images = new ArrayList<>();
		for (PhotoRef p : photos) images.add(p.dataUrl);
		String answer = llmService.chat(systemPrompt(), userPrompt(d, place, recs, photos, photoAll), images);
		apply(rp, answer, photos, photoAll);
		return rp;
	}

	/** 주변 건물 : 이름(없으면 지번)이 같은 동은 가장 가까운 하나만, 6개까지. 용도 구성은 반경 안 전체 */
	static void fillNearby(AiReportTO rp, List<NearbyTO> list) {
		java.util.Set<String> seen = new java.util.HashSet<>();
		Map<String, Integer> mix = new java.util.LinkedHashMap<>();
		for (NearbyTO n : list) {
			String use = useGroup(n.getUseNm());
			if (use != null) mix.merge(use, 1, Integer::sum);
			String name = blank(n.getBldNm()) ? shortAddr(n.getAddr()) : n.getBldNm().trim();
			if (blank(name) || rp.getNearby().size() >= 6 || !seen.add(name.replaceAll("\\s*\\d+동$", ""))) continue;
			rp.getNearby().add(new String[] { name, nvl(n.getUseNm(), "용도 미상"), n.getDist() + "m" });
		}
		StringBuilder sb = new StringBuilder();
		mix.entrySet().stream().sorted((a, c) -> c.getValue() - a.getValue()).limit(4)
				.forEach(e -> sb.append(sb.length() > 0 ? " · " : "").append(e.getKey()).append(' ').append(e.getValue()));
		rp.setNearbyMix(list.isEmpty() ? "반경 " + ReportMap.RADIUS_M + "m 안에 다른 건물 없음" : "반경 " + ReportMap.RADIUS_M + "m 안 " + list.size() + "동 : " + sb);
	}

	/** 용도 묶기 : 제1종 · 제2종 근린생활시설 → 근린생활시설. 없으면 null (세지 않음) */
	static String useGroup(String use) {
		if (blank(use)) return null;
		return use.contains("근린생활") ? "근린생활시설" : use.trim();
	}

	/**
	 * 경과 막대 : 분석 저장 · 현장 확인 · 부서 전달을 오래된 순으로. 같은 날 현장 확인 여러 번은 한 칸("현장 확인 3회").
	 * 7칸이 넘으면 첫 칸 + 최근 6칸. 날짜는 MM.dd, 마지막 칸과 연도가 다르면 yy.MM.dd
	 */
	static void fillSteps(AiReportTO rp, ArchiveDetailTO d) {
		List<TimelineTO> items = new ArrayList<>();
		for (TimelineTO t : d.getTimeline())
			if (TimelineTO.SAVE.equals(t.getKind()) || TimelineTO.VISIT.equals(t.getKind()) || TimelineTO.SEND.equals(t.getKind())) items.add(t);
		Map<String, Integer> order = Map.of(TimelineTO.SAVE, 0, TimelineTO.VISIT, 1, TimelineTO.SEND, 2);
		items.sort(Comparator.comparing((TimelineTO t) -> nvl(t.getAt()))
				.thenComparing(t -> order.get(t.getKind()))
				.thenComparingInt(TimelineTO::getVisitNo));

		// 같은 날 · 같은 종류끼리 묶기
		List<List<TimelineTO>> groups = new ArrayList<>();
		for (TimelineTO t : items) {
			List<TimelineTO> last = groups.isEmpty() ? null : groups.get(groups.size() - 1);
			if (last != null && TimelineTO.VISIT.equals(t.getKind()) && TimelineTO.VISIT.equals(last.get(0).getKind())
					&& nvl(t.getAt()).length() >= 10 && nvl(last.get(0).getAt()).startsWith(t.getAt().substring(0, 10))) last.add(t);
			else groups.add(new ArrayList<>(List.of(t)));
		}
		if (groups.size() > 7) {
			List<List<TimelineTO>> keep = new ArrayList<>();
			keep.add(groups.get(0));
			keep.addAll(groups.subList(groups.size() - 6, groups.size()));
			groups = keep;
		}
		int lastYear = groups.isEmpty() ? 0 : groups.get(groups.size() - 1).get(0).getYearOf();
		for (List<TimelineTO> g : groups) {
			TimelineTO t = g.get(0);
			String what, sub;
			switch (t.getKind()) {
				case TimelineTO.SAVE: what = "분석 저장"; sub = "보관함"; break;
				case TimelineTO.SEND: what = nvl(t.getTransfer().getDeptNm(), "부서") + " 전달"; sub = nvl(t.getTransfer().getReqType()); break;
				default:
					if (g.size() == 1) {
						what = t.getVisitNo() + "회차 " + t.getRecord().getResultLabel();
						sub = join(" ", t.getRecord().getUserNm(), t.getRecord().getRankNm());
					} else {
						what = "현장 확인 " + g.size() + "회";
						sub = t.getVisitNo() + " ~ " + g.get(g.size() - 1).getVisitNo() + "회차";
					}
			}
			String day = t.getYearOf() > 0 && t.getYearOf() != lastYear ? String.valueOf(t.getYearOf()).substring(2) + "." + t.getDotDate() : t.getDotDate();
			rp.getSteps().add(new String[] { day, what, sub });
		}
	}

	/** 거주 가구 : 요약 한 줄 + 가점 순 상위 HH_MAX 가구 (가점 0 은 뺌). 이름 · 생년월일은 화면과 같이 가린 값만 (ResidentService 가 가림), 동 · 호수는 넣지 않는다 */
	static void fillHouseholds(AiReportTO rp, ResidentCountTO c, List<ResidentTO> list) {
		if (c == null || c.getHhCnt() == 0) {
			rp.setHhSummary("거주 가구 정보 없음");
			return;
		}
		String s = c.getHhCnt() + "가구 · " + c.getMbrCnt() + "명 · 취약 가구 " + c.getVulnHh();
		rp.setHhSummary(blank(c.getSummary()) ? s : s + " · " + c.getSummary());
		int rank = 0;
		for (ResidentTO r : list) {
			if (rank >= HH_MAX || r.getPriority() <= 0) break;
			rank++;
			String hh = join(" · ", r.getHhMbrCnt() == null ? null : r.getHhMbrCnt() + "인", r.getMaxAge() == null ? null : "최고 " + r.getMaxAge() + "세");
			List<String> tags = new ArrayList<>(r.getTags());
			for (String bn : r.getBenefits()) tags.add(bn + "(수급 확인용)");
			rp.getHouseholds().add(new String[] {
					String.valueOf(rank),
					blank(r.getResFlr()) ? "-" : r.getResFlr().trim().matches("[0-9]+") ? r.getResFlr().trim() + "층" : r.getResFlr().trim(),
					join(" · ", r.getHeadNm(), r.getBirthDay()),
					blank(hh) ? "-" : hh,
					r.getPriority() + "점",
					tags.isEmpty() ? "-" : String.join(" · ", tags),
					r.getPrograms().isEmpty() ? "-" : String.join(" · ", r.getPrograms()),
					welfareLink(r) });
		}
	}

	/** 복지 연계 칸 = 원본 값 그대로 (CLAUDE.md 5-1 : 지원연계 → 처리결과 → "이력 없음", map-panel.js 와 같은 규칙) */
	static String welfareLink(ResidentTO r) {
		if (!blank(r.getSupportType())) return r.getSupportType() + " 연계";
		if (!blank(r.getDetectResult())) return r.getDetectResult();
		return "이력 없음";
	}

	/** "서울특별시 구로구 가리봉동 152-13" → "가리봉동 152-13" */
	static String shortAddr(String addr) {
		String a = nvl(addr).replace("서울특별시 ", "");
		int gu = a.indexOf("구 ");
		return gu >= 0 ? a.substring(gu + 2) : a;
	}

	/** AI 응답(JSON) → 브리핑 칸 + HWPX 용 본문 6칸. JSON 이 아니면 전체를 종합 의견으로 */
	static void apply(AiReportTO rp, String answer, List<PhotoRef> photos, int photoAll) {
		JsonNode n = LlmService.extractJson(answer);
		if (n == null || !n.isObject()) {
			rp.setOpinion(answer == null ? "" : answer.trim());
			rp.getSections().add(new AiReportTO.Section("종합 의견", rp.getOpinion()));
			return;
		}
		rp.setSummary(text(n.get("summary")));
		rp.setFindings(list(n.get("findings")));
		rp.setOpinion(text(n.get("opinion")));
		rp.setActions(list(n.get("actions")));
		Map<Integer, String> notes = new HashMap<>();
		JsonNode pn = n.get("photoNotes");
		if (pn != null && pn.isArray())
			for (JsonNode x : pn) if (x.hasNonNull("no")) notes.put(x.get("no").asInt(), text(x.get("note")));
		for (PhotoRef p : photos) {
			AiReportTO.Photo ph = new AiReportTO.Photo();
			ph.setNo(p.no);
			ph.setImg(thumb(p.file));
			ph.setNote(nvl(notes.get(p.no), "판독 내용 없음"));
			ph.setDate(p.date);
			ph.setLabel(p.label);
			if (ph.getImg() != null) rp.getPhotos().add(ph);
		}

		// HWPX · 미리보기 조각용 6칸 (같은 내용을 글로)
		StringBuilder photoText = new StringBuilder();
		for (PhotoRef p : photos) photoText.append(photoText.length() > 0 ? "\n" : "").append("- 사진 #").append(p.no)
				.append(blank(p.label) ? "" : " (" + p.label + ")").append(" : ").append(nvl(notes.get(p.no), "판독 내용 없음"));
		StringBuilder living = new StringBuilder(text(n.get("living")));
		if (!blank(rp.getHhSummary())) living.append(living.length() > 0 ? "\n" : "").append("- 거주 가구 : ").append(rp.getHhSummary());
		for (String[] h : rp.getHouseholds())
			living.append("\n- 우선 확인 ").append(h[0]).append(" : ").append(h[1]).append(" · ").append(h[2]).append(" · ").append(h[3])
					.append(" · 가점 ").append(h[4]).append(" · ").append(h[5]).append(" · 복지 연계 ").append(h[7]);
		StringBuilder opinion = new StringBuilder(nvl(rp.getOpinion()));
		for (String a : rp.getActions()) opinion.append(opinion.length() > 0 ? "\n" : "").append("- ").append(a);
		String[] bodies = {
				rp.getSummary(), text(n.get("progress")), bullets(rp.getFindings()),
				photos.isEmpty() ? (photoAll == 0 ? "현장 사진 없음." : "사진 파일을 읽지 못해 판독하지 않음.") : photoText.toString(),
				living.toString(), opinion.toString() };
		for (int i = 0; i < HEADINGS.length; i++) rp.getSections().add(new AiReportTO.Section(HEADINGS[i], blank(bodies[i]) ? "해당 내용 없음." : bodies[i].trim()));
	}

	private static String text(JsonNode v) {
		if (v == null || v.isNull()) return "";
		return v.isArray() ? bullets(list(v)) : v.asText().trim();
	}

	private static List<String> list(JsonNode v) {
		List<String> out = new ArrayList<>();
		if (v == null || v.isNull()) return out;
		if (v.isArray()) { for (JsonNode x : v) if (!blank(x.asText())) out.add(x.asText().trim().replaceFirst("^[-·•]\\s*", "")); }
		else for (String line : v.asText().split("\\r?\\n")) if (!blank(line)) out.add(line.trim().replaceFirst("^[-·•]\\s*", ""));
		return out;
	}

	private static String bullets(List<String> items) {
		StringBuilder sb = new StringBuilder();
		for (String s : items) sb.append(sb.length() > 0 ? "\n" : "").append("- ").append(s);
		return sb.toString();
	}

	/** 보고서에 넣을 사진 : 긴 변 900px 이하 JPEG 로 줄인다 (PDF 크기). 못 읽으면 null */
	static String thumb(Path f) {
		if (f == null) return null;
		try {
			java.awt.image.BufferedImage src = javax.imageio.ImageIO.read(f.toFile());
			if (src == null) return null;
			int w = src.getWidth(), h = src.getHeight(), max = 900;
			double k = Math.min(1.0, (double) max / Math.max(w, h));
			int tw = Math.max(1, (int) Math.round(w * k)), th = Math.max(1, (int) Math.round(h * k));
			java.awt.image.BufferedImage dst = new java.awt.image.BufferedImage(tw, th, java.awt.image.BufferedImage.TYPE_INT_RGB);
			java.awt.Graphics2D g = dst.createGraphics();
			g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
			g.drawImage(src, 0, 0, tw, th, null);
			g.dispose();
			java.io.ByteArrayOutputStream os = new java.io.ByteArrayOutputStream();
			javax.imageio.ImageIO.write(dst, "jpg", os);
			return "data:image/jpeg;base64," + java.util.Base64.getEncoder().encodeToString(os.toByteArray());
		} catch (IOException | RuntimeException e) {
			return null;
		}
	}

	/** 판독에 보낼 사진 고르기 : 최근 기록부터, 기록당 PHOTO_PER_RECORD 장, 모두 PHOTO_MAX 장. 번호는 오래된 기록 → 최근 순으로 다시 매긴다 */
	List<PhotoRef> pickPhotos(List<RecordTO> recs) {
		List<PhotoRef> out = new ArrayList<>();
		for (int i = recs.size() - 1; i >= 0 && out.size() < PHOTO_MAX; i--) {
			RecordTO r = recs.get(i);
			int n = 0;
			for (PhotoTO p : r.getPhotos()) {
				if (n >= PHOTO_PER_RECORD || out.size() >= PHOTO_MAX) break;
				String url = dataUrl(mobileService.photoPath(p));
				if (url == null) continue;
				PhotoRef ref = new PhotoRef();
				ref.recIdx = i;
				ref.recordId = r.getRecordId();
				ref.label = p.getLabel();
				ref.dataUrl = url;
				ref.file = mobileService.photoPath(p);
				ref.date = r.getVisitedAt();
				out.add(ref);
				n++;
			}
		}
		out.sort(Comparator.comparingInt(x -> x.recIdx));   // 안정 정렬이라 같은 기록 안의 사진 순서는 그대로
		for (int i = 0; i < out.size(); i++) out.get(i).no = i + 1;
		return out;
	}

	/** 사진 파일 → data URL. 없거나 너무 크면 null */
	static String dataUrl(Path f) {
		if (f == null) return null;
		try {
			if (Files.size(f) > PHOTO_MAX_BYTES) return null;
			String name = f.getFileName().toString().toLowerCase();
			String mime = name.endsWith(".png") ? "image/png" : name.endsWith(".webp") ? "image/webp" : "image/jpeg";
			return "data:" + mime + ";base64," + java.util.Base64.getEncoder().encodeToString(Files.readAllBytes(f));
		} catch (IOException e) {
			return null;
		}
	}

	/** 초안 → 파일 저장 + ai_report 기록. {reportId, fileName, title, format} */
	/** 초안 → 고른 포맷의 파일 내용 (PDF · HWPX). 생성 때 한 번 만들어 미리보기와 저장이 같은 파일을 쓴다 */
	public byte[] render(AiReportTO rp) {
		return "PDF".equals(rp.getFormat()) ? pdfWriter.write(rp) : hwpxWriter.write(rp);
	}

	public Map<String, Object> save(MemberTO member, AiReportTO rp) {
		return save(member, rp, null);
	}

	/** bytes = 생성 때 만든 파일 (없으면 지금 만든다) */
	public Map<String, Object> save(MemberTO member, AiReportTO rp, byte[] bytes) {
		if (rp == null) throw new IllegalStateException("보고서를 먼저 생성해 주세요.");
		archiveService.assertMyGu(member, rp.getBldId());
		if (bytes == null) bytes = render(rp);
		String ext = "PDF".equals(rp.getFormat()) ? ".pdf" : ".hwpx";

		Path dir = root().resolve(safe(rp.getBldId()));
		Path file;
		try {
			Files.createDirectories(dir);
			file = write(dir, safe(rp.getTitle()), ext, bytes);
		} catch (InvalidPathException e) {
			// 서버 OS 가 한글 파일 이름을 못 쓰는 경우 (리눅스 기본 로케일 등) : 같은 날짜의 영문 이름으로. 내려받을 때 이름은 여전히 보고서명
			try {
				file = write(dir, "AI_report_" + rp.getPeriodFrom().replace('-', '.') + "~" + rp.getPeriodTo().replace('-', '.'), ext, bytes);
			} catch (IOException | InvalidPathException e2) {
				throw new IllegalStateException("보고서 파일을 서버에 저장하지 못했습니다.");
			}
		} catch (IOException e) {
			throw new IllegalStateException("보고서 파일을 서버에 저장하지 못했습니다.");
		}

		Map<String, Object> p = new HashMap<>();
		p.put("bldId", rp.getBldId());
		p.put("userId", member.getUserId());
		p.put("title", rp.getTitle());
		p.put("format", rp.getFormat());
		p.put("periodFrom", rp.getPeriodFrom());
		p.put("periodTo", rp.getPeriodTo());
		p.put("recordCnt", rp.getRecordCnt());
		p.put("fileName", root().relativize(file).toString().replace('\\', '/'));
		try {
			p.put("content", JSON.writeValueAsString(rp));
		} catch (Exception e) {
			p.put("content", null);
		}
		dao.addReport(p);

		Map<String, Object> out = new HashMap<>();
		out.put("reportId", ((Number) p.get("reportId")).longValue());   // 생성 키가 BIGINT UNSIGNED 라 BigInteger 로 올 수 있다
		out.put("fileName", rp.getTitle() + ext);                        // 화면 안내 · 내려받는 이름 = 보고서명
		out.put("serverFile", root().relativize(file).toString().replace('\\', '/'));
		out.put("title", rp.getTitle());
		out.put("format", rp.getFormat());
		return out;
	}

	/** 저장된 보고서 파일 (관할 밖 건물이면 ForbiddenException, 없으면 null). [0] = 경로, [1] = 내려받을 파일 이름 (= 보고서명 + 확장자) */
	public Object[] getReportFile(MemberTO member, long reportId) {
		Map<String, Object> r = dao.getReport(reportId);
		if (r == null) return null;
		archiveService.assertMyGu(member, String.valueOf(r.get("bld_id")));
		Path f;
		try {
			f = root().resolve(String.valueOf(r.get("file_name"))).normalize();
		} catch (InvalidPathException e) {
			return null;
		}
		if (!f.startsWith(root()) || !Files.isRegularFile(f)) return null;
		String ext = "PDF".equals(String.valueOf(r.get("format"))) ? ".pdf" : ".hwpx";
		return new Object[] { f, safe(String.valueOf(r.get("title"))) + ext };
	}

	/** dir/이름.ext 로 쓰기. 같은 이름이 있으면 " (2)", " (3)" … 를 붙인다 */
	private static Path write(Path dir, String name, String ext, byte[] bytes) throws IOException {
		Path file = dir.resolve(name + ext);
		for (int i = 2; Files.exists(file); i++) file = dir.resolve(name + " (" + i + ")" + ext);
		Files.write(file, bytes);
		return file;
	}

	/** 2025.10.14~2026.11.22 AI 보고서 */
	static String title(LocalDate from, LocalDate to) {
		return from.format(DOT) + "~" + to.format(DOT) + " AI 보고서";
	}

	// ---------- LLM ----------

	/**
	 * 2026-12-02 : 보고서가 글 위주라는 피드백 → 지도 · 표 · 사진은 서버가 DB 로 채우고, AI 는 짧은 조각만 쓴다.
	 * 거주 가구는 숫자 요약만 보낸다 (이름 · 생년월일 · 동호수는 AI 에 보내지 않음, 보고서 표는 서버가 가린 값으로 채움).
	 */
	static String systemPrompt() {
		return String.join("\n",
				"너는 서울시 구청의 취약 주거 '현장 확인 브리핑'에 들어갈 짧은 문장을 쓰는 행정 보조 도구다.",
				"지도 · 주변 건물 · 거주 가구 표 · 경과 막대 · 사진은 시스템이 따로 넣는다. 너는 아래 칸의 문장만 짧게 쓴다.",
				"입력 = 한 시설에 쌓인 현장조사이력(방문 일시, 방문 결과, 사전 탐지 요인 확인, 관찰 메모, 모바일 앱의 항목별 취약점수 · 녹취록), 부서 이관 · 인수인계, 거주 가구 숫자 요약.",
				"규칙:",
				"- 한국어 공문서 문체 ('~함', '~임', '~필요함'). 길게 쓰지 않는다. 한 항목은 한 줄(40자 안팎).",
				"- 입력에 없는 사실을 지어내지 않는다. 기록끼리 다르면 날짜를 밝혀 변화로 적는다. 추정은 '~로 보임'으로 구분한다.",
				"- 사람 이름, 연락처, 주민등록번호 등 개인을 특정할 수 있는 정보는 쓰지 않는다. 담당자는 '담당자', 거주자는 '거주자'로 적는다. 녹취록에 이름이 나와도 옮기지 않는다.",
				"- 항목별 취약점수는 1(양호) ~ 5(위험)이며 4점 이상은 주의 항목이다.",
				"- 취약도 점수는 우선 확인할 건물을 고르기 위한 상대 점수다. '위험 건물', '위험 확률'로 단정하지 말고 '우선확인 후보', '환산 점수'처럼 입력에 적힌 의미 그대로 쓴다.",
				"- 사진 판독(photoNotes) : 사진마다 한 줄. '보이는 것 → ~ 의심됨' 꼴. 예) '벽면 하단 검은 얼룩 → 곰팡이 의심됨', '천장 모서리 번진 자국 → 누수 의심됨', '통로에 짐이 쌓임 → 대피 동선 막힘 의심됨'.",
				"  보이는 것만 근거로 하고 단정하지 않는다. 사진으로 알 수 없는 것(원인, 위생 판정, 거주자 건강)은 쓰지 않는다. 사람 얼굴 · 신체, 서류 · 화면 글자, 차량 번호는 적지 않는다.",
				"- 아래 키를 가진 JSON 객체 하나만 출력한다. 설명 문장이나 코드 블록 표시는 넣지 않는다.",
				"{",
				"  \"summary\": \"한눈에 보기 : 이 시설의 상황을 2 ~ 3문장으로 (무엇이 의심돼 몇 번 확인했고 지금 어떤 상태인지)\",",
				"  \"progress\": \"현장조사 경과 : 날짜별 변화를 2 ~ 4줄, 줄마다 '- ' 로 시작\",",
				"  \"findings\": [\"현장에서 확인된 것 한 줄씩, 3 ~ 5개 (사전 탐지 요인이 맞았는지 · 새로 발견한 것 · 항목 점수 4점 이상)\"],",
				"  \"photoNotes\": [{\"no\": 1, \"note\": \"보이는 것 → ~ 의심됨\"}],",
				"  \"living\": \"거주 환경 및 지원 필요 사항 1 ~ 2줄 (거주 가구 숫자 요약 · 필요한 지원 기록을 근거로)\",",
				"  \"opinion\": \"종합 의견 2 ~ 3문장\",",
				"  \"actions\": [\"후속 조치 한 줄씩, 2 ~ 3개 (누가 · 무엇을)\"]",
				"}",
				"사진이 없으면 photoNotes 는 빈 배열 [] 로 둔다.");
	}

	static String userPrompt(ArchiveDetailTO d, String place, List<RecordTO> recs) {
		return userPrompt(d, place, recs, List.of(), 0);
	}

	static String userPrompt(ArchiveDetailTO d, String place, List<RecordTO> recs, List<PhotoRef> photos, int photoAll) {
		BuildingTO b = d.getBuilding();
		StringBuilder u = new StringBuilder();
		u.append("[대상 시설] ").append(place).append(" / ").append(nvl(b.getAddr())).append('\n');
		u.append("[용도 · 규모] ").append(nvl(b.getUseNm(), "용도 미상")).append(floors(b))
				.append(blank(b.getUseaprDay()) || b.getUseaprDay().length() < 4 ? "" : " / 사용승인 " + b.getUseaprDay().substring(0, 4) + "년").append('\n');
		u.append("[취약도] 저장 ").append(d.getSavedScore()).append("점, 현장 확인 보정 후 ").append(d.getAdjustedScore()).append("점").append(scoreSource(d)).append("\n");
		u.append("[사전 탐지 요인] ").append(blank(d.getDetectedText()) ? "없음" : d.getDetectedText()).append('\n');
		u.append("\n[현장조사이력] 오래된 순, 총 ").append(recs.size()).append("건\n");
		int budget = 40_000;      // 프롬프트가 너무 길어지지 않게 (녹취록부터 줄인다)
		int i = 1;
		for (RecordTO r : recs) {
			u.append("\n(").append(i++).append(") ").append(r.getVisitedAt()).append(" · 방문 결과 ").append(r.getResultLabel()).append('\n');
			if (!blank(r.getCheckText())) u.append("  현장 체크: ").append(r.getCheckText()).append('\n');
			u.append("  관찰 메모: ").append(nvl(r.getContent())).append('\n');
			if (r.getScoreAdj() != null) u.append("  점수 보정: ").append(r.getScoreAdj() > 0 ? "+" : "").append(r.getScoreAdj()).append('\n');
			if (!blank(r.getTransferDept())) u.append("  이관: ").append(r.getTransferDept()).append(' ').append(nvl(r.getTransferReq())).append('\n');
			if (r.isFromApp()) {
				u.append("  [모바일 앱 기록]");
				if (r.getResidentStatus() != null) u.append(" 거주자 상태 ").append(r.getResidentStatus()).append(';');
				if (!r.getSupports().isEmpty()) u.append(" 필요한 지원 ").append(String.join(", ", r.getSupports())).append(';');
				if (!r.getPhotos().isEmpty()) u.append(" 사진 ").append(r.getPhotos().size()).append("장;");
				u.append('\n');
				for (Map.Entry<String, Integer> s : r.getScores().entrySet())
					u.append("   - ").append(MobileService.SCORE_LABELS.getOrDefault(s.getKey(), s.getKey())).append(' ').append(s.getValue()).append("점\n");
			}
			// 이 기록에서 판독에 보낸 사진 번호 (앱 기록이 아니어도 사진이 붙어 있으면)
			StringBuilder nos = new StringBuilder();
			for (PhotoRef p : photos) if (p.recordId == r.getRecordId()) nos.append(nos.length() > 0 ? ", " : "").append("사진 #").append(p.no).append(blank(p.label) ? "" : " (" + p.label + ")");
			if (nos.length() > 0) u.append("  첨부 사진: ").append(nos).append('\n');
			if ("FAILED".equals(r.getVoiceState())) u.append("  녹취록: 녹음은 있었으나 변환 실패로 내용 없음 (대화 내용을 추정하지 말 것)\n");
			if (!blank(r.getTranscript()) && budget > 0) {
				String t = r.getTranscript();
				int max = Math.min(budget, 4000);
				if (r.isVoiceTruncated()) u.append("  (이 녹취록은 너무 길어 앞부분만 저장됨. 뒷부분 내용은 알 수 없음)\n");
				u.append("  녹취록(AI 자동 변환, 이름 · 숫자 · 지명은 틀릴 수 있음): ").append(t.length() > max ? t.substring(0, max) + " …(이하 생략)" : t).append('\n');
				budget -= Math.min(t.length(), max);
			}
		}
		if (!d.getTransfers().isEmpty()) {
			u.append("\n[부서 이관]\n");
			for (TransferTO t : d.getTransfers())
				u.append("- ").append(t.getCreatedAt()).append(' ').append(t.getDeptNm()).append(' ').append(t.getReqType())
						.append(" (").append("REPLIED".equals(t.getStatus()) ? "회신 완료" : "회신 대기").append(")\n");
		}
		// 거주 가구 : 숫자 요약만 (2026-12-02). 이름 · 생년월일 · 동호수는 보내지 않는다
		ResidentCountTO rc = d.getResidents();
		if (rc != null && rc.getHhCnt() > 0)
			u.append("\n[거주 가구 요약] ").append(rc.getHhCnt()).append("가구 · ").append(rc.getMbrCnt()).append("명 · 취약 가구(가점 10 이상) ").append(rc.getVulnHh())
					.append(blank(rc.getSummary()) ? "" : " · " + rc.getSummary()).append('\n');
		else u.append("\n[거주 가구 요약] 정보 없음\n");
		if (!d.getMemos().isEmpty()) {
			u.append("\n[인수인계 메모]\n");
			for (MemoTO m : d.getMemos()) u.append("- ").append(m.getCreatedAt()).append(' ').append(m.getMemo()).append('\n');
		}
		if (photos.isEmpty()) u.append("\n[현장 사진] ").append(photoAll == 0 ? "없음" : "파일을 읽지 못해 첨부하지 않음").append(" (photoNotes 는 [] 로 둘 것)\n");
		else u.append("\n[현장 사진] 이 메시지에 붙인 이미지 ").append(photos.size()).append("장. 붙인 순서 = 사진 #1, #2 … (위 현장조사이력의 '첨부' 번호)")
				.append(photos.size() < photoAll ? ", 전체 " + photoAll + "장 중 최근 기록의 사진만" : "").append('\n');
		return u.toString();
	}

	/** 점수의 출처 · 의미 (보고서 · LLM 프롬프트 공통). 보관함 점수가 모델 B 로 저장됐으면 환산 점수, 표시가 없으면 산식 정보 없는 기존 점수 */
	static String scoreSource(ArchiveDetailTO d) {
		if (d.getFactor() != null) {
			if ("b".equals(d.getFactor().getScoreModel())) return " · 보관함 저장 당시 점수 모델 B 환산 점수 (80점 이상 = 3개 구 우선확인 후보)";
			return AnalysisCriteriaTO.modelBConfig() ? " · 산식 정보 없이 저장된 기존 점수 (지금 화면의 환산 점수와 다른 기준일 수 있음)" : "";
		}
		return AnalysisCriteriaTO.modelBConfig() ? " · 보관함 미저장, 현재 점수 모델 B 환산 점수" : "";
	}

	// ---------- 공통 ----------

	/** 05 화면 제목과 같은 시설 이름 ("가리봉동 12-34 ○○빌라") */
	static String placeName(BuildingTO b) {
		String addr = nvl(b.getAddr()).replace("서울특별시 ", "");
		int gu = addr.indexOf("구 ");
		String shortAddr = gu >= 0 ? addr.substring(gu + 2) : addr;
		return (shortAddr + " " + nvl(blank(b.getBldNm()) ? b.getUseNm() : b.getBldNm())).trim();
	}

	private static String floors(BuildingTO b) {
		String s = "";
		if (b.getGrndFlr() != null) s += " · 지상 " + b.getGrndFlr() + "층";
		if (b.getUgrndFlr() != null && b.getUgrndFlr() > 0) s += " / 지하 " + b.getUgrndFlr() + "층";
		return s;
	}

	/** 보고서 폴더 = app.report.dir (비어 있으면 [사용자 홈]/itgeo-report) */
	Path root() {
		String d = blank(reportDir) ? Paths.get(System.getProperty("user.home"), "itgeo-report").toString() : reportDir.trim();
		return Paths.get(d).toAbsolutePath().normalize();
	}

	/** 파일 · 폴더 이름에 못 쓰는 글자 빼기 (~ 와 . 와 공백은 그대로) */
	static String safe(String s) {
		String t = nvl(s).replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim();
		return t.isEmpty() || t.matches("\\.+") ? "report" : t;
	}

	private static String join(String sep, String... parts) {
		StringBuilder sb = new StringBuilder();
		for (String p : parts) if (!blank(p)) { if (sb.length() > 0) sb.append(sep); sb.append(p.trim()); }
		return sb.toString();
	}

	private static boolean blank(String s) {
		return s == null || s.isBlank();
	}

	private static String nvl(String s) {
		return s == null ? "" : s;
	}

	private static String nvl(String s, String def) {
		return blank(s) ? def : s;
	}
}
