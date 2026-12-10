import com.sun.net.httpserver.HttpServer;
import com.github.luischavez.videodownloader.support.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;

public class NewsLivePlaylistTest {
    public static void main(String[] args) throws Exception {
        String source = "https://www.newslive.com/business/cnbc-live-free.html";
        AtomicBoolean deny = new AtomicBoolean(), headersValid = new AtomicBoolean();
        java.util.concurrent.atomic.AtomicReference<String> received = new java.util.concurrent.atomic.AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/hls/index.m3u8", exchange -> {
            received.set("referer=" + exchange.getRequestHeaders().getFirst("Referer") + " origin="
                    + exchange.getRequestHeaders().getFirst("Origin") + " ua=" + exchange.getRequestHeaders().getFirst("User-Agent")
                    + " query=" + exchange.getRequestURI().getRawQuery());
            headersValid.set(source.equals(exchange.getRequestHeaders().getFirst("Referer"))
                    && exchange.getRequestHeaders().getFirst("User-Agent").contains("Mozilla")
                    && "token=a%2Bb&expires=123".equals(exchange.getRequestURI().getRawQuery()));
            try {
                if (deny.get()) { exchange.sendResponseHeaders(403, -1); return; }
                byte[] body = "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:4\n#EXTINF:4.0,\nsegment.ts\n".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, body.length);
                try (java.io.OutputStream out = exchange.getResponseBody()) { out.write(body); }
            } finally { exchange.close(); }
        });
        server.start();
        try {
            LiveNewsNowSupportTest.FixtureSupport support = new LiveNewsNowSupportTest.FixtureSupport();
            support.html = "const streamURL = \"http://127.0.0.1:" + server.getAddress().getPort()
                    + "/hls/index.m3u8?token=a%2Bb\\u0026expires=123\";";
            if (support.getMedia(source).size() != 1 || !headersValid.get()) throw new AssertionError("playlist request or media parsing failed: " + received.get());
            deny.set(true);
            try { support.getMedia(source); throw new AssertionError("upstream 403 was hidden"); }
            catch (MediaOfflineException expected) {
                if (!expected.getMessage().contains("403")) throw expected;
            }
            System.out.println("NewsLivePlaylistTest passed: signed query, extraction/recording headers, HLS media, real HTTP failure propagation");
        } finally { server.stop(0); }
    }
}
