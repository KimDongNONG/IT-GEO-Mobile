package itgeo.common;

/**
 * 추천 서버(FastAPI)를 부르다 생긴 문제. 종류(kind)에 따라 화면 안내와 HTTP 상태가 달라진다.
 *
 *   DOWN          연결하지 못함 (서버가 꺼져 있음)
 *   TIMEOUT       제한 시간 안에 응답이 없음
 *   REJECTED      추천 서버가 입력을 거절함 (4xx)
 *   SERVER_ERROR  추천 서버 내부 오류 (5xx)
 *   BAD_RESPONSE  응답을 읽을 수 없거나 약속과 다름
 */
public class RecommenderException extends RuntimeException {
	private static final long serialVersionUID = 1L;

	public enum Kind { DOWN, TIMEOUT, REJECTED, SERVER_ERROR, BAD_RESPONSE }

	private final Kind kind;

	public RecommenderException(Kind kind, String message) {
		super(message);
		this.kind = kind;
	}

	public RecommenderException(Kind kind, String message, Throwable cause) {
		super(message, cause);
		this.kind = kind;
	}

	public Kind getKind() {
		return kind;
	}

	/** 사용자에게 보일 안내 (안쪽 오류 글자는 싣지 않는다) */
	public String userMessage() {
		switch (kind) {
			case DOWN:         return "추천 서버에 연결할 수 없습니다. 추천 서버(FastAPI)가 켜져 있는지 확인해 주세요. 리스트는 직접 만들 수 있습니다.";
			case TIMEOUT:      return "추천 서버 응답이 늦어 중단했습니다. 잠시 뒤 다시 시도해 주세요.";
			case REJECTED:     return "추천 서버가 요청을 받지 않았습니다. 후보 자료를 확인해 주세요.";
			case SERVER_ERROR: return "추천 서버에서 오류가 났습니다. 잠시 뒤 다시 시도해 주세요.";
			default:           return "추천 서버 응답을 확인할 수 없어 결과를 쓰지 않았습니다.";
		}
	}
}
