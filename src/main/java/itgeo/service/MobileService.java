package itgeo.service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import com.fasterxml.jackson.databind.ObjectMapper;

import itgeo.common.BadRequestException;
import itgeo.common.AudioFormat;
import itgeo.common.ForbiddenException;
import itgeo.common.VoiceException;
import itgeo.dao.MobileDAO;
import itgeo.to.AnalysisCriteriaTO;
import itgeo.to.BuildingDetailTO;
import itgeo.to.BuildingTO;
import itgeo.to.MemberTO;
import itgeo.to.PhotoTO;
import itgeo.to.RecordDetailTO;
import itgeo.to.ScheduleItemTO;

/**
 * 모바일 앱 현장 기록 저장 (reference/db/06_app_tables.sql).
 * 기록 본문은 웹과 같은 ArchiveService.addCheck (visit_history + survey_record), 앱에만 있는 값은 survey_record_detail,
 * 사진은 app.upload.dir 폴더 + survey_photo. 웹 05 타임라인은 ArchiveService.getArchiveDetail 이 같이 읽어 보여 준다.
 */
@Service
public class MobileService implements InitializingBean, DisposableBean {

	private static final Logger log = LoggerFactory.getLogger(MobileService.class);

	/** 앱 점수 항목 키 → 라벨 (mobile/src/screens/Record.tsx SECTIONS 와 같은 키) */
	public static final Map<String, String> SCORE_LABELS = new LinkedHashMap<>();
	static {
		SCORE_LABELS.put("around", "건물 주변");
		SCORE_LABELS.put("flood", "침수 흔적·배수");
		SCORE_LABELS.put("exit", "비상 탈출로");
		SCORE_LABELS.put("clean", "내부 청결");
		SCORE_LABELS.put("mold", "곰팡이·습기");
	}
	public static final List<String> RESIDENT_STATUS = Arrays.asList("양호", "주의", "긴급", "부재");
	public static final List<String> SUPPORTS = Arrays.asList("집 수리", "주거 이전", "긴급복지", "돌봄 연계", "의료", "안부 확인");

	/** 사진 1장 최대 크기 (디코딩 후). 앱은 1280px · JPEG 70% 로 줄여 보낸다 */
	public static final int PHOTO_MAX_BYTES = 5 * 1024 * 1024;
	/** 한 기록에 붙일 수 있는 사진 수 */
	public static final int PHOTO_MAX_COUNT = 10;
	// 녹취록 최대 글자 수는 app.stt.transcript-max (넘으면 앞부분만 저장 + 표시)

	private static final ObjectMapper JSON = new ObjectMapper();

	@Autowired
	MobileDAO dao;

	@Autowired
	ArchiveService archiveService;

	@Autowired
	ScheduleService scheduleService;

	@Autowired
	MapService mapService;

	@Value("${app.upload.dir:}")
	String uploadDir;

	/** 앱 현장 기록 저장 → recordId. 본문(웹과 같은 저장) + 상세 한 트랜잭션 */
	@Transactional
	public long saveRecord(long userId, String bldId, String result, Map<String, String> checks, List<String> added,
			String content, int scoreAdj, String residentStatus, Map<String, Integer> scores, List<String> supports) {
		if (residentStatus != null && residentStatus.isBlank()) residentStatus = null;
		if (residentStatus != null && !RESIDENT_STATUS.contains(residentStatus)) throw new IllegalArgumentException("거주자 상태를 확인해 주세요.");
		if ("부재".equals(residentStatus) && (result == null || "MET".equals(result))) result = "ABSENT";

		long recordId = archiveService.addCheck(userId, bldId, null, result, checks, added, content, scoreAdj);

		Map<String, Integer> sc = new LinkedHashMap<>();
		if (scores != null) for (Map.Entry<String, Integer> e : scores.entrySet()) {
			Integer v = e.getValue();
			if (SCORE_LABELS.containsKey(e.getKey()) && v != null && v >= 1 && v <= 5) sc.put(e.getKey(), v);
		}
		StringBuilder sp = new StringBuilder();
		if (supports != null) for (String s : supports) if (SUPPORTS.contains(s)) { if (sp.length() > 0) sp.append(','); sp.append(s); }

		RecordDetailTO d = new RecordDetailTO();
		d.setRecordId(recordId);
		d.setResidentStatus(residentStatus);
		try { d.setScores(sc.isEmpty() ? null : JSON.writeValueAsString(sc)); } catch (Exception e) { d.setScores(null); }
		d.setSupports(sp.length() == 0 ? null : sp.toString());
		// 녹취록은 record.do 로 받지 않는다 (앱 자체 음성 인식 제거). 녹음 파일 → voice/upload.do → Whisper 로만 채운다
		dao.addRecordDetail(d);
		return recordId;
	}

	/** 사진 1장 저장 (data:image/jpeg;base64,... ). 내가 쓴 기록에만 붙일 수 있다 → photoId */
	public long savePhoto(long userId, long recordId, String label, String dataUrl) {
		if (dao.getMyRecordBld(userId, recordId) == null) throw new ForbiddenException("내가 저장한 기록에만 사진을 붙일 수 있습니다.");
		if (dataUrl == null) throw new IllegalArgumentException("사진이 없습니다.");
		int comma = dataUrl.indexOf(',');
		String head = comma > 0 ? dataUrl.substring(0, comma) : "";
		String ext = head.startsWith("data:image/jpeg") ? "jpg" : head.startsWith("data:image/png") ? "png" : head.startsWith("data:image/webp") ? "webp" : null;
		if (ext == null || !head.endsWith(";base64")) throw new IllegalArgumentException("JPEG · PNG · WEBP 사진만 올릴 수 있습니다.");
		byte[] bytes;
		try {
			bytes = Base64.getDecoder().decode(dataUrl.substring(comma + 1).trim());
		} catch (IllegalArgumentException e) {
			throw new IllegalArgumentException("사진 데이터를 읽을 수 없습니다.");
		}
		if (bytes.length == 0 || bytes.length > PHOTO_MAX_BYTES) throw new IllegalArgumentException("사진은 5MB 까지 올릴 수 있습니다.");
		if (dao.getPhotos(List.of(recordId)).size() >= PHOTO_MAX_COUNT) throw new IllegalArgumentException("사진은 기록 하나에 " + PHOTO_MAX_COUNT + "장까지입니다.");

		String name = recordId + "_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12) + "." + ext;
		try {
			Path dir = uploadRoot();
			Files.createDirectories(dir);
			Files.write(dir.resolve(name), bytes);
		} catch (IOException e) {
			throw new IllegalStateException("사진을 저장하지 못했습니다.");
		}
		PhotoTO p = new PhotoTO();
		p.setRecordId(recordId);
		p.setFileName(name);
		p.setLabel(label == null || label.isBlank() ? null : label.trim().length() > 30 ? label.trim().substring(0, 30) : label.trim());
		dao.addPhoto(p);
		return p.getPhotoId();
	}

	/** 사진 보기 : 파일 경로. 관할 밖 건물이면 ForbiddenException, 없으면 null */
	/** AI 보고서 사진 판독용 (2026-11-30) : 이미 관할 확인을 거친 기록의 사진(PhotoTO.fileName) → 파일. 없거나 폴더 밖이면 null. DB 는 다시 읽지 않는다 */
	public Path photoPath(PhotoTO p) {
		if (p == null || p.getFileName() == null) return null;
		Path f = uploadRoot().resolve(p.getFileName()).normalize();
		return f.startsWith(uploadRoot()) && Files.isRegularFile(f) ? f : null;
	}

	public Path getPhotoFile(MemberTO member, long photoId) {
		PhotoTO p = dao.getPhoto(photoId);
		if (p == null) return null;
		archiveService.assertMyGu(member, p.getBldId());
		Path f = uploadRoot().resolve(p.getFileName()).normalize();
		if (!f.startsWith(uploadRoot()) || !Files.isRegularFile(f)) return null;
		return f;
	}

	/** 모바일 홈 : 하루 일정 + 건물 취약점 · 가구 취약점 (05 건물 상세와 같은 데이터, 같은 건물은 한 번만 읽음) */
	public List<ScheduleItemTO> dayItems(MemberTO m, String date) {
		LocalDate d;
		try {
			d = LocalDate.parse(date);
		} catch (DateTimeParseException | NullPointerException e) {
			throw new BadRequestException("날짜 형식이 올바르지 않습니다.");
		}
		List<ScheduleItemTO> items = scheduleService.myItems(m.getUserId(), d.toString(), d.plusDays(1).toString());
		String gu = m.isGuUser() ? m.getSggCd() : null;
		Map<String, BuildingDetailTO> cache = new HashMap<>();
		for (ScheduleItemTO it : items) {
			if (gu != null && !gu.equals(it.getSggCd())) { it.setBldFactors(List.of()); it.setHhVulns(List.of()); continue; }
			BuildingDetailTO bd = cache.computeIfAbsent(it.getBldId(), id -> {
				AnalysisCriteriaTO c = new AnalysisCriteriaTO();
				c.setBldId(id);
				c.setUserId(m.getUserId());
				if (gu != null) c.setGu(gu);
				return mapService.getBuildingDetail(c);
			});
			it.setBldFactors(bd == null ? List.of() : factorsOf(bd.getBuilding()));
			it.setHhVulns(bd == null || bd.getResidents() == null ? List.of() : bd.getResidents().getVulnList());
		}
		return items;
	}

	/** 요인 점수가 0보다 큰 것 = 건물 취약점 */
	static List<String> factorsOf(BuildingTO b) {
		List<String> out = new ArrayList<>();
		if (b == null) return out;
		if (b.getRawScore() != null || b.getScoreH() != null) {   // 모델 B : 값이 0 보다 큰 영역 이름
			if (b.getScoreH() != null && b.getScoreH() > 0) out.add("거처 특성");
			if (b.getScoreO() != null && b.getScoreO() > 0) out.add("건물 상태");
			if (b.getScoreR() != null && b.getScoreR() > 0) out.add("지형·재해");
			if (b.getScoreA() != null && b.getScoreA() > 0) out.add("생활시설 접근성");
			return out;
		}
		int[] pts = { b.getPtUgrnd(), b.getPtGosiwon(), b.getPtRooftop(), b.getPtViol(), b.getPtOld(), b.getPtFlood(), b.getPtLow(), b.getPtCheap() };
		String[] keys = { "ugrnd", "gosiwon", "rooftop", "viol", "old", "flood", "low", "cheap" };
		for (int i = 0; i < keys.length; i++) if (pts[i] > 0) out.add(ArchiveService.FACTOR_LABELS.get(keys[i]));
		return out;
	}

	// ======================================================================
	// [녹음 STT] 기록 1건 = 녹음 1개. 음성은 서버에 남기지 않는다 (성공 · 실패 모두 임시 파일 삭제).
	// 상태 : (없음) → QUEUED(받음 · 대기열) → PROCESSING(Whisper 변환 중) → DONE / FAILED
	//  - 받을 때마다 시도 id(attempt)를 새로 매긴다. 시작 · 저장 · 실패 기록은 "DB 의 시도 id = 내 것" 일 때만
	//    → 멈춤 판정 뒤 재시도가 들어와도 옛 작업이 늦게 끝나 새 작업을 덮지 못한다
	//  - 대기열에서 기다리는 시간(QUEUED)은 실패로 보지 않는다. 서버가 살아 있으면 대기열 작업은 반드시 실행되고,
	//    대기열이 사라지는 경우(서버 재시작)는 시작할 때 FAILED(SERVER_RESTART) 로 바꾼다
	//  - 멈춤 판정은 Whisper 를 시작한 시각(started_at) 기준 PROCESSING 만, expireStaleVoices UPDATE 한 곳에서 DB 를 FAILED 로 바꾼다
	//    → status.do · 05 화면 · 보고서가 모두 같은 DB 값을 읽는다
	//  - 임시 파일 : 작업 중인 파일(activeFiles)만 남기고, 1분마다 나머지(삭제 실패 · 고아 파일)를 다시 지운다
	//  - 로그에는 녹취 내용을 남기지 않는다 (글자 수 · 시간 · 상태만)
	// ======================================================================

	public static final long VOICE_MAX_BYTES = 25L * 1024 * 1024;   // Whisper 한도
	static final Pattern UPLOAD_ID = Pattern.compile("[A-Za-z0-9_-]{8,64}");
	/** STT 임시 파일 이름 = 시도 id(32자 16진수) + 음성 확장자. 청소는 이 이름만 지운다 */
	static final Pattern STT_TMP_NAME = Pattern.compile("[0-9a-f]{32}\\.(webm|m4a|ogg|wav|flac|mp3)");

	@Autowired
	SttService sttService;

	/** true = 202 로 바로 답하고 뒤에서 변환 (기본) / false = 요청 안에서 변환 */
	@Value("${app.stt.async:true}")
	boolean sttAsync;

	@Value("${app.stt.tmp-dir:}")
	String sttTmpDir;

	@Value("${app.stt.timeout-sec:300}")
	int sttTimeoutSec;

	/** 동시에 Whisper 를 부르는 작업 수 */
	@Value("${app.stt.workers:2}")
	int sttWorkers;

	/** 대기열 크기 (넘으면 503 QUEUE_FULL, 앱이 나중에 재전송) */
	@Value("${app.stt.queue:20}")
	int sttQueue;

	/** 녹취록 최대 글자 수. 넘으면 앞부분만 저장하고 transcript_truncated 표시 (조용히 자르지 않음) */
	@Value("${app.stt.transcript-max:1000000}")
	int sttTranscriptMax;

	@Value("${app.report.dir:}")
	String reportDirConf;

	/** 변환 멈춤 판정(분). 0 = Whisper 대기 한도 + 5분 */
	@Value("${app.stt.processing-stale-min:0}")
	int sttStaleMinConf;

	private ThreadPoolExecutor sttPool;
	private ScheduledExecutorService sttJanitor;
	/** 지금 작업 중인 임시 파일 (청소 대상에서 뺀다) */
	private final Set<Path> activeFiles = ConcurrentHashMap.newKeySet();

	@Override
	public void afterPropertiesSet() {
		sttPool = new ThreadPoolExecutor(sttWorkers, sttWorkers, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(sttQueue), daemon("stt-worker"));
		// 강제 종료로 finally 가 못 돈 임시 파일 (서버 1대 기준 : 켜질 때 작업 중인 파일은 없음)
		int files = sweepTmp(0);
		if (files > 0) log.warn("[STT] 서버 시작 : 남은 임시 음성 파일 {}개 삭제", files);
		try {
			int n = dao.failStaleVoices();   // 대기열 · 변환 중이던 것 (대기열은 메모리라 이미 없음)
			if (n > 0) log.warn("[STT] 서버 시작 : 대기 · 변환 중이던 녹음 {}건 → FAILED(SERVER_RESTART)", n);
		} catch (Exception e) {
			log.warn("[STT] 상태 칸 없음 (db/01_voice_columns.sql 미실행?)");
		}
		sttJanitor = Executors.newSingleThreadScheduledExecutor(daemon("stt-janitor"));
		sttJanitor.scheduleWithFixedDelay(this::janitor, 60, 60, TimeUnit.SECONDS);
	}

	@Override
	public void destroy() {
		if (sttJanitor != null) sttJanitor.shutdownNow();
		if (sttPool != null) {
			sttPool.shutdownNow();   // 변환 중 작업은 중단(finally 에서 자기 파일 삭제), 대기열 작업은 실행되지 않음
			try {
				sttPool.awaitTermination(5, TimeUnit.SECONDS);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		}
		activeFiles.clear();       // 대기열에 남은 작업의 파일도 지운다 (실행되지 않으므로)
		int files = sweepTmp(0);   // DB 상태는 다음 시작 때 SERVER_RESTART
		if (files > 0) log.info("[STT] 서버 종료 : 임시 음성 파일 {}개 삭제", files);
	}

	private static java.util.concurrent.ThreadFactory daemon(String name) {
		return r -> {
			Thread t = new Thread(r, name);
			t.setDaemon(true);
			return t;
		};
	}

	/** 1분마다 : 멈춘 변환을 FAILED 로 + 남은 임시 파일 청소 */
	void janitor() {
		try {
			int n = dao.expireStaleVoices(staleMin());
			if (n > 0) log.warn("[STT] 변환이 {}분 넘게 끝나지 않은 녹음 {}건 → FAILED(STALE)", staleMin(), n);
		} catch (RuntimeException e) {
			log.warn("[STT] 멈춤 판정 실패 : {}", e.getClass().getSimpleName());
		}
		int files = sweepTmp(60_000);
		if (files > 0) log.warn("[STT] 남아 있던 임시 음성 파일 {}개 삭제", files);
	}

	/** 작업 중이 아닌 임시 파일 삭제 (minAgeMs 보다 오래된 것만). 지운 개수 */
	int sweepTmp(long minAgeMs) {
		Path dir = sttTmpRoot();
		if (!Files.isDirectory(dir)) return 0;
		int n = 0;
		long now = System.currentTimeMillis();
		try (java.util.stream.Stream<Path> files = Files.list(dir)) {
			for (Path f : (Iterable<Path>) files::iterator) {
				if (!STT_TMP_NAME.matcher(f.getFileName().toString()).matches()) continue;   // STT 가 만든 파일만
				if (!Files.isRegularFile(f, java.nio.file.LinkOption.NOFOLLOW_LINKS) || activeFiles.contains(f)) continue;
				try {
					if (minAgeMs > 0 && now - Files.getLastModifiedTime(f).toMillis() < minAgeMs) continue;
					Files.delete(f);
					n++;
				} catch (IOException e) {
					log.warn("[STT] 임시 파일 삭제 실패 (다음 청소 때 다시) {} : {}", f.getFileName(), e.getClass().getSimpleName());
				}
			}
		} catch (IOException e) {
			log.warn("[STT] 임시 폴더를 읽지 못함 : {}", e.getClass().getSimpleName());
		}
		return n;
	}

	int staleMin() {
		return sttStaleMinConf > 0 ? sttStaleMinConf : sttTimeoutSec / 60 + 5;
	}

	/**
	 * 음성 업로드. 비동기면 QUEUED(컨트롤러가 202), 동기면 SAVED. 같은 녹음 재전송이면 ALREADY_SAVED.
	 * 실패는 VoiceException (status · code · retryable).
	 */
	public Map<String, Object> uploadVoice(long userId, long recordId, String uploadId, String lang, MultipartFile audio) {
		if (uploadId == null || !UPLOAD_ID.matcher(uploadId).matches()) throw new VoiceException(400, "BAD_REQUEST", false, "녹음 id(uploadId)가 올바르지 않습니다.");
		String lg = lang == null || lang.isBlank() ? "auto" : lang.trim().toLowerCase();   // 기본 = 자동 판정 (한국어 고정 시 외국어를 번역해 버림)
		if (!SttService.LANGS.contains(lg)) throw new VoiceException(400, "BAD_REQUEST", false, "지원하지 않는 언어입니다.");
		if (dao.getMyRecordBld(userId, recordId) == null) throw new VoiceException(403, "FORBIDDEN", false, "내가 저장한 기록에만 녹음을 붙일 수 있습니다.");
		dao.expireStaleVoices(staleMin());   // 판단 전에 멈춘 변환을 DB 에 반영
		RecordDetailTO cur = dao.getVoice(recordId);
		if (cur == null) throw new VoiceException(400, "NOT_APP_RECORD", false, "모바일 앱에서 저장한 기록에만 녹음을 붙일 수 있습니다.");

		Map<String, Object> early = decide(cur, uploadId);   // 파일을 읽기 전에 : 같은 녹음 재전송 · 대기 · 변환 중 · 이미 녹취록 있음
		if (early != null) return early;

		if (audio == null || audio.isEmpty()) throw new VoiceException(400, "BAD_REQUEST", false, "음성 파일이 없습니다.");
		if (audio.getSize() > VOICE_MAX_BYTES) throw new VoiceException(413, "TOO_LARGE", false, "음성 파일은 25MB 까지 올릴 수 있습니다.");
		byte[] head = new byte[AudioFormat.SNIFF_BYTES];
		int len;
		try (InputStream in = audio.getInputStream()) {
			len = in.readNBytes(head, 0, head.length);
		} catch (IOException e) {
			throw new VoiceException(500, "SAVE_FAILED", true, "음성 파일을 읽지 못했습니다.");
		}
		String ext = AudioFormat.sniff(Arrays.copyOf(head, len));
		if (ext == null) throw new VoiceException(415, "BAD_FORMAT", false, "지원하지 않는 음성 형식입니다. (webm · m4a · mp3 · ogg · wav · flac)");

		String attempt = UUID.randomUUID().toString().replace("-", "");
		int claimed;
		try {
			claimed = dao.claimVoice(recordId, uploadId, attempt);
		} catch (DuplicateKeyException e) {
			throw new VoiceException(409, "UPLOAD_ID_USED", false, "이 녹음은 다른 기록에 이미 붙어 있습니다.");
		}
		if (claimed == 0) {   // 그 사이 다른 요청이 차지 (동시 요청)
			Map<String, Object> r = decide(dao.getVoice(recordId), uploadId);
			if (r != null) return r;
			throw new VoiceException(409, "IN_PROGRESS", true, "이 기록의 녹음을 변환 중입니다. 잠시 후 상태를 확인해 주세요.");
		}

		Path tmp = sttTmpRoot().resolve(attempt + "." + ext);
		activeFiles.add(tmp);
		try {
			Files.createDirectories(tmp.getParent());
			audio.transferTo(tmp);
		} catch (IOException | RuntimeException e) {
			release(tmp);   // 반쯤 쓰인 파일도 지운다
			markFailed(recordId, attempt, "SAVE_FAILED");
			log.warn("[STT] 임시 저장 실패 record={} : {}", recordId, e.getClass().getSimpleName());
			throw new VoiceException(500, "SAVE_FAILED", true, "음성 파일을 임시 저장하지 못했습니다. 다시 보내 주세요.");
		}
		log.info("[STT] 받음 record={} attempt={} {} {}B lang={} async={}", recordId, attempt, ext, audio.getSize(), lg, sttAsync);

		if (sttAsync) {
			try {
				sttPool.execute(() -> {
					try {
						runJob(recordId, uploadId, attempt, tmp, ext, lg);
					} catch (VoiceException e) {
						log.info("[STT] 비동기 실패 record={} {}", recordId, e.getCode());
					} catch (RuntimeException e) {
						log.warn("[STT] 비동기 오류 record={} : {}", recordId, e.getClass().getSimpleName());
					}
				});
			} catch (RejectedExecutionException e) {
				release(tmp);
				markFailed(recordId, attempt, "QUEUE_FULL");
				throw new VoiceException(503, "QUEUE_FULL", true, "변환 대기 중인 녹음이 많습니다. 잠시 후 다시 보내 주세요.");
			}
			Map<String, Object> out = msg(true, "QUEUED", "녹음을 받았습니다. 녹취록으로 바꾸는 중입니다.");
			out.put("uploadId", uploadId);
			return out;
		}
		return runJob(recordId, uploadId, attempt, tmp, ext, lg);
	}

	/** 대기열에서 꺼낸 작업 : 시작 표시 → Whisper → 저장 → 확인. 임시 파일은 무조건 지운다 */
	Map<String, Object> runJob(long recordId, String uploadId, String attempt, Path tmp, String ext, String lang) {
		try {
			if (dao.startVoice(recordId, attempt) != 1) {   // 그 사이 이 시도가 실패 처리됨 (서버 재시작 등) → Whisper 를 부르지 않는다
				log.info("[STT] 시작 취소 record={} attempt={} (시도가 바뀜)", recordId, attempt);
				throw new VoiceException(409, "SUPERSEDED", true, "다른 요청이 이 녹음을 처리하고 있습니다.");
			}
			SttService.Result r;
			try {
				r = sttService.transcribe(tmp, ext, lang);
			} catch (VoiceException e) {
				markFailed(recordId, attempt, e.getCode());
				throw e;
			}
			if (r.text.isBlank()) {
				markFailed(recordId, attempt, "STT_EMPTY");
				throw new VoiceException(422, "STT_EMPTY", false, "음성이 인식되지 않았습니다. (말소리가 없는 녹음)");
			}
			boolean truncated = r.text.length() > sttTranscriptMax;   // 넘으면 앞부분만 + 표시 (05 화면 · 보고서 · status.do 에 보임)
			String text = truncated ? r.text.substring(0, sttTranscriptMax) : r.text;
			if (truncated) log.warn("[STT] 녹취록이 최대 {}자를 넘어 앞부분만 저장 record={} (원래 {}자)", sttTranscriptMax, recordId, r.text.length());
			int n;
			try {
				n = dao.finishVoice(recordId, attempt, text, r.language, r.model, truncated);
			} catch (DataAccessException e) {
				log.warn("[STT] 저장 실패 record={} : {}", recordId, e.getClass().getSimpleName());
				markFailed(recordId, attempt, "SAVE_FAILED");
				throw new VoiceException(500, "SAVE_FAILED", true, "녹취록을 저장하지 못했습니다. 다시 보내 주세요.");
			}
			if (n == 0) {   // 멈춤 판정(STALE) 뒤 다른 시도가 들어옴 → 이 결과는 버린다 (새 시도를 덮지 않음)
				log.warn("[STT] 결과 버림 record={} attempt={} (멈춤 판정 뒤 시도가 바뀜)", recordId, attempt);
				throw new VoiceException(409, "SUPERSEDED", true, "다른 요청이 이 녹음을 처리하고 있습니다.");
			}
			// 저장 확인 : 다시 읽어 같은 글자인지. 이미 DONE 으로 바뀐 뒤라 failVoice(대기 · 변환 중만 바꿈)로는 못 되돌린다
			//  → 내 시도의 DONE 을 FAILED(SAVE_FAILED) 로, 글자는 비운다 (틀린 녹취록이 DONE 으로 남지 않게, 앱은 재전송)
			RecordDetailTO saved;
			try {
				saved = dao.getVoice(recordId);
			} catch (DataAccessException e) {
				saved = null;
			}
			if (saved == null || !"DONE".equals(saved.getTranscriptStatus()) || !attempt.equals(saved.getTranscriptAttemptId())
					|| !text.equals(saved.getTranscript())) {
				int back = 0;
				try {
					back = dao.failSavedVoice(recordId, attempt);
				} catch (DataAccessException e) {
					log.warn("[STT] 저장 확인 실패 후 되돌리기도 실패 record={} : {}", recordId, e.getClass().getSimpleName());
				}
				log.warn("[STT] 저장 확인 실패 record={} attempt={} → {}", recordId, attempt, back == 1 ? "FAILED(SAVE_FAILED) 로 되돌림" : "되돌릴 행 없음");
				throw new VoiceException(500, "SAVE_FAILED", true, "녹취록 저장을 확인하지 못했습니다. 다시 보내 주세요.");
			}
			Map<String, Object> out = msg(true, "SAVED", "녹취록을 저장했습니다.");
			out.put("uploadId", uploadId);
			out.put("transcript", text);
			out.put("lang", r.language);
			out.put("durationSec", r.durationSec);
			out.put("sttMs", r.elapsedMs);
			out.put("droppedSegments", r.droppedSegments);
			out.put("model", r.model);
			out.put("truncated", truncated);
			return out;
		} finally {
			release(tmp);
		}
	}

	/** 지금 상태로 바로 답할 수 있으면 응답, 업로드를 받아야 하면 null (멈춤 판정은 호출 전에 expireStaleVoices 가 DB 에 반영) */
	Map<String, Object> decide(RecordDetailTO cur, String uploadId) {
		if (cur == null) throw new VoiceException(400, "NOT_APP_RECORD", false, "모바일 앱에서 저장한 기록에만 녹음을 붙일 수 있습니다.");
		String st = cur.getTranscriptStatus();
		boolean same = uploadId.equals(cur.getTranscriptUploadId());
		if ("DONE".equals(st) || st == null && cur.getTranscript() != null) {
			if (same) {   // 응답을 못 받고 같은 녹음을 다시 보낸 경우 : Whisper 를 다시 부르지 않는다
				Map<String, Object> out = msg(true, "ALREADY_SAVED", "이미 저장된 녹취록입니다.");
				out.put("uploadId", uploadId);
				out.put("transcript", cur.getTranscript());
				out.put("lang", cur.getTranscriptLang());
				return out;
			}
			throw new VoiceException(409, "VOICE_EXISTS", false, "이 기록에는 이미 녹취록이 있습니다. (기록 하나에 녹음 1개)");
		}
		if ("QUEUED".equals(st) || "PROCESSING".equals(st)) {   // 대기 · 변환 중 : 시간이 지나도 새로 받지 않는다 (대기열은 반드시 실행됨)
			if (same) throw new VoiceException(409, "IN_PROGRESS", true, "같은 녹음을 변환 중입니다. 잠시 후 상태를 확인해 주세요.");
			throw new VoiceException(409, "IN_PROGRESS_OTHER", true, "이 기록의 다른 녹음을 변환 중입니다.");
		}
		return null;   // 녹음 없음 · 실패 → 받는다
	}

	/** 녹음 상태 (앱 : 비동기 결과 확인 · 응답을 못 받았을 때). DB 값 그대로 */
	public Map<String, Object> voiceStatus(long userId, long recordId) {
		if (dao.getMyRecordBld(userId, recordId) == null) throw new VoiceException(403, "FORBIDDEN", false, "내가 저장한 기록만 볼 수 있습니다.");
		dao.expireStaleVoices(staleMin());   // 응답 전에 DB 에 반영 → 05 화면도 같은 값
		RecordDetailTO cur = dao.getVoice(recordId);
		if (cur == null) throw new VoiceException(400, "NOT_APP_RECORD", false, "모바일 앱에서 저장한 기록이 아닙니다.");
		String st = cur.getTranscriptStatus();
		if (st == null) st = cur.getTranscript() != null ? "DONE" : "NONE";
		String err = cur.getTranscriptError();
		Map<String, Object> out = msg(true, st, null);
		out.put("status", st);
		out.put("uploadId", cur.getTranscriptUploadId());
		out.put("error", "FAILED".equals(st) ? err : null);
		out.put("retryable", "FAILED".equals(st) && !"STT_EMPTY".equals(err) && !"STT_REJECTED".equals(err));
		out.put("lang", cur.getTranscriptLang());
		out.put("model", cur.getTranscriptModel());
		out.put("truncated", Boolean.TRUE.equals(cur.getTranscriptTruncated()));
		out.put("queuedAt", cur.getTranscriptQueuedAt());
		out.put("startedAt", cur.getTranscriptStartedAt());
		out.put("transcribedAt", cur.getTranscribedAt());
		if ("DONE".equals(st)) out.put("transcript", cur.getTranscript());
		return out;
	}

	private void markFailed(long recordId, String attempt, String code) {
		try {
			dao.failVoice(recordId, attempt, code);
		} catch (RuntimeException e) {
			log.warn("[STT] 실패 상태 저장 못함 record={} : {}", recordId, e.getClass().getSimpleName());
		}
	}

	/** 임시 파일 삭제 + 작업 목록에서 뺌. 삭제가 실패하면 1분 뒤 청소가 다시 지운다 */
	private void release(Path f) {
		try {
			Files.deleteIfExists(f);
		} catch (IOException e) {
			log.warn("[STT] 임시 파일 삭제 실패 (청소 때 다시) {} : {}", f.getFileName(), e.getClass().getSimpleName());
		} finally {
			activeFiles.remove(f);
		}
	}

	private static Map<String, Object> msg(boolean ok, String code, String msg) {
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("ok", ok);
		out.put("code", code);
		out.put("msg", msg);
		return out;
	}

	/**
	 * 변환 중 임시 파일 폴더 (app.stt.tmp-dir, 비면 java.io.tmpdir/itgeo-stt).
	 * 사진 폴더 · 보고서 폴더 · 시스템 임시 폴더를 그대로 지정한 경우 그 아래 itgeo-stt 를 쓴다 (청소가 다른 파일 근처에 가지 않게)
	 */
	Path sttTmpRoot() {
		Path sys = Paths.get(System.getProperty("java.io.tmpdir")).toAbsolutePath().normalize();
		if (sttTmpDir == null || sttTmpDir.isBlank()) return sys.resolve("itgeo-stt");
		Path p = Paths.get(sttTmpDir.trim()).toAbsolutePath().normalize();
		boolean shared = p.equals(sys) || p.equals(uploadRoot())
				|| (reportDirConf != null && !reportDirConf.isBlank() && p.equals(Paths.get(reportDirConf.trim()).toAbsolutePath().normalize()));
		return shared ? p.resolve("itgeo-stt") : p;
	}

	/** app.upload.dir 이 비어 있으면 [사용자 홈]/itgeo-upload (예전 이름 itgeo-upload 폴더만 있으면 그 폴더를 계속 씀) */
	Path uploadRoot() {
		if (uploadDir != null && !uploadDir.isBlank()) return Paths.get(uploadDir.trim()).toAbsolutePath().normalize();
		Path home = Paths.get(System.getProperty("user.home"));
		Path dir = home.resolve("itgeo-upload");
		Path old = home.resolve("itgeo-upload");
		return (!Files.exists(dir) && Files.isDirectory(old) ? old : dir).toAbsolutePath().normalize();
	}
}
