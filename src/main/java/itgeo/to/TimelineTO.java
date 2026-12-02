package itgeo.to;

import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.Locale;

import lombok.Data;

/**
 * 05 건물 확인 이력 타임라인 한 줄 (2026-12-01 전면 개편, 피그마 W05-N2 "게시글형 타임라인").
 * 최근이 위. 현장 확인(VISIT)은 큰 카드, 부서 전달(SEND) · 분석 저장(SAVE)은 선 위 한 줄, 맨 위 회신 대기(WAIT), 연도가 바뀌는 곳에 YEAR.
 * ArchiveDetailTO.getTimeline() 이 만든다.
 */
@Data
public class TimelineTO {
	public static final String VISIT = "VISIT", SEND = "SEND", SAVE = "SAVE", WAIT = "WAIT", YEAR = "YEAR";

	private String kind;
	private String at;               // yyyy-MM-dd HH:mm 또는 yyyy-MM-dd (분석 저장)
	private RecordTO record;         // VISIT
	private int visitNo;             // VISIT : 몇 번째 현장 확인인지 (오래된 것부터 1)
	private Integer scoreBefore;     // VISIT : 이 기록의 보정 전 · 후 취약도 (보정이 있을 때만)
	private Integer scoreAfter;
	private TransferTO transfer;     // SEND · WAIT
	private boolean withRecord;      // SEND : 현장 기록을 연결해서 넘겼는지
	private int year;                // YEAR

	public TimelineTO(String kind, String at) {
		this.kind = kind;
		this.at = at;
	}

	private LocalDate date() {
		try {
			return at == null || at.length() < 10 ? null : LocalDate.parse(at.substring(0, 10));
		} catch (RuntimeException e) {
			return null;
		}
	}

	/** "11월 4일" */
	public String getDayText() {
		LocalDate d = date();
		return d == null ? "" : d.getMonthValue() + "월 " + d.getDayOfMonth() + "일";
	}

	/** "수요일" */
	public String getWeekday() {
		LocalDate d = date();
		return d == null ? "" : d.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.KOREAN);
	}

	/** "수" (사진 보기 창 "11.04 (수) 10:20") */
	public String getWeekdayShort() {
		LocalDate d = date();
		return d == null ? "" : d.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.KOREAN);
	}

	/** "10:20" (시각이 없으면 "") */
	public String getTime() {
		return at != null && at.length() >= 16 ? at.substring(11, 16) : "";
	}

	/** "11.04" */
	public String getDotDate() {
		return at != null && at.length() >= 10 ? at.substring(5, 10).replace('-', '.') : "";
	}

	public int getYearOf() {
		LocalDate d = date();
		return d == null ? 0 : d.getYear();
	}
}
