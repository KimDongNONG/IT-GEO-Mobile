package itgeo.common;

/**
 * [녹음 STT] 음성 업로드 · 변환 실패. GlobalExceptionHandler 가 {ok:false, code, retryable, msg} + status 로 돌려준다.
 * retryable = true 이면 앱은 휴대폰 사본을 지우지 않고 다시 보낸다 (최대 7일).
 */
public class VoiceException extends RuntimeException {
	private static final long serialVersionUID = 1L;

	private final int status;
	private final String code;
	private final boolean retryable;

	public VoiceException(int status, String code, boolean retryable, String msg) {
		super(msg);
		this.status = status;
		this.code = code;
		this.retryable = retryable;
	}

	public int getStatus() { return status; }
	public String getCode() { return code; }
	public boolean isRetryable() { return retryable; }
}
