package itgeo.report;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Locale;

import javax.imageio.ImageIO;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * AI 현장 확인보고서의 위치 지도 (2026-12-02).
 * 브이월드 2D 이미지 API(app.vworld.api-key, 건물 3D 와 같은 키)로 대상 건물 좌표를 가운데에 둔 지도를 받고,
 * 가운데에 핀과 반경 100m 원을 직접 그린다 (지도 서비스의 핀 기능에 기대지 않아 핀이 늘 정가운데).
 * 키가 없거나 호출이 실패하면 null → 보고서에는 "지도를 불러오지 못함" 칸.
 * 서버 밖으로 나가는 값 = 건물 좌표와 키뿐 (거주자 정보는 보내지 않는다).
 */
@Component
public class ReportMap {

	static final int W = 640, H = 400, ZOOM = 17;
	/** 반경 원 (m). 보고서 "주변 건물" 목록과 같은 값 */
	public static final int RADIUS_M = 100;
	/** 핀 · 원 색 = 화면 메인 컬러 (빨간색은 쓰지 않기로 함, common.css --primary) */
	static final Color MAIN = new Color(0x44, 0x8E, 0xDE);

	@Value("${app.vworld.api-key:}")
	String key;

	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

	/** (lng, lat) 가운데 지도 PNG data URL. 실패하면 null */
	public String image(double lng, double lat) {
		if (key == null || key.isBlank() || lng == 0 || lat == 0) return null;
		try {
			String url = "https://api.vworld.kr/req/image?service=image&request=getmap&crs=epsg:4326&format=png&basemap=GRAPHIC"
					+ "&zoom=" + ZOOM + "&size=" + W + "," + H
					+ "&center=" + String.format(Locale.ROOT, "%.7f,%.7f", lng, lat)
					+ "&key=" + URLEncoder.encode(key.trim(), StandardCharsets.UTF_8);
			HttpResponse<byte[]> r = http.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(8)).GET().build(),
					HttpResponse.BodyHandlers.ofByteArray());
			String type = r.headers().firstValue("content-type").orElse("");
			if (r.statusCode() != 200 || !type.startsWith("image")) return null;   // 키 오류 등은 XML · JSON 으로 온다
			BufferedImage src = ImageIO.read(new ByteArrayInputStream(r.body()));
			if (src == null) return null;
			return "data:image/png;base64," + Base64.getEncoder().encodeToString(png(drawPin(src, lat)));
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return null;
		} catch (Exception e) {
			return null;
		}
	}

	/** 가운데에 반경 원 + 물방울 핀 */
	static BufferedImage drawPin(BufferedImage src, double lat) {
		int w = src.getWidth(), h = src.getHeight();
		BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = img.createGraphics();
		try {
			g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g.drawImage(src, 0, 0, null);
			double cx = w / 2.0, cy = h / 2.0;

			// 반경 원 : 웹 메르카토르 축척 (m/px) = 156543.03 × cos(위도) ÷ 2^zoom
			double mpp = 156543.03392 * Math.cos(Math.toRadians(lat)) / Math.pow(2, ZOOM);
			double rp = RADIUS_M / mpp;
			Ellipse2D ring = new Ellipse2D.Double(cx - rp, cy - rp, rp * 2, rp * 2);
			g.setColor(new Color(MAIN.getRed(), MAIN.getGreen(), MAIN.getBlue(), 30));
			g.fill(ring);
			g.setColor(new Color(MAIN.getRed(), MAIN.getGreen(), MAIN.getBlue(), 170));
			g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, new float[] { 6f, 5f }, 0f));
			g.draw(ring);

			// 핀 그림자 (끝점 아래 납작한 타원)
			g.setColor(new Color(0, 0, 0, 60));
			g.fill(new Ellipse2D.Double(cx - 7, cy - 2.5, 14, 5));

			// 물방울 핀 : 끝점 = 정가운데, 머리 반지름 13
			double r = 13, headY = cy - 30;
			Path2D pin = new Path2D.Double();
			pin.moveTo(cx, cy);
			pin.curveTo(cx - 5, cy - 9, cx - r, headY + 9, cx - r, headY);
			pin.curveTo(cx - r, headY - r * 1.35, cx + r, headY - r * 1.35, cx + r, headY);
			pin.curveTo(cx + r, headY + 9, cx + 5, cy - 9, cx, cy);
			pin.closePath();
			g.setColor(MAIN);
			g.fill(pin);
			g.setColor(Color.WHITE);
			g.setStroke(new BasicStroke(2.2f));
			g.draw(pin);
			g.fill(new Ellipse2D.Double(cx - 5, headY - 5, 10, 10));
		} finally {
			g.dispose();
		}
		return img;
	}

	static byte[] png(BufferedImage img) throws java.io.IOException {
		ByteArrayOutputStream os = new ByteArrayOutputStream();
		ImageIO.write(img, "png", os);
		return os.toByteArray();
	}
}
