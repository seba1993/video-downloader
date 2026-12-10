import com.github.luischavez.videodownloader.Context;
import com.github.luischavez.videodownloader.support.MediaOfflineException;
import java.lang.reflect.Proxy;

public class LiveNewsNowSupportTest {
    static class FixtureSupport extends GenericSupport {
        String html;
        String requested;
        FixtureSupport() {
            super((Context) Proxy.newProxyInstance(LiveNewsNowSupportTest.class.getClassLoader(),
                    new Class<?>[]{Context.class}, (p,m,a) -> null));
        }
        @Override protected String getContent(String url) { requested = url; return html; }
        String resolve(String url) throws MediaOfflineException { return resolveContent(url); }
    }
    private static void equal(String expected, String actual) {
        if (!expected.equals(actual)) throw new AssertionError("Expected " + expected + " but got " + actual);
    }
    public static void main(String[] args) throws Exception {
        FixtureSupport support = new FixtureSupport();
        String page = "https://www.livenewsnow.com/american/cnn-live-free.html";
        support.html = "var C={\"channel\":\"cnn\",\"streamUrl\":\"https:\\/\\/example.test\\/cnn.m3u8?start=1\\u0026end=2\\u0026sig=a%2Bb%3D\"};";
        equal("https://example.test/cnn.m3u8?start=1&end=2&sig=a%2Bb%3D", support.resolve(page));
        support.html = "source='https://example.test/ad.m3u8'; var C={\"streamUrl\":\"https://example.test/cnn.m3u8?sig=new\\u0026end=3\"};";
        equal("https://example.test/cnn.m3u8?sig=new&end=3", support.resolve(page));
        support.html = "streamURL = 'https://example.test/fox.m3u8?one=1&two=2';";
        equal("https://example.test/fox.m3u8?one=1&two=2", support.resolve(page));
        support.html = "file: 'https://example.test/fox.m3u8?one=1&amp;two=2'";
        equal("https://example.test/fox.m3u8?one=1&two=2", support.resolve(page));
        support.html = "<a href=\"https://example.test/cnn.m3u8?one=1\\u0026two=2\">stream</a>";
        equal("https://example.test/cnn.m3u8?one=1&two=2", support.resolve(page));
        support.html = "var C={\"streamUrl\":\"https://example.test/foxbusiness/index.m3u8?token=fresh\\u0026expires=123\"};";
        equal("https://example.test/foxbusiness/index.m3u8?token=fresh&expires=123",
                support.resolve("https://streamfare.com/fox-business-live-stream"));
        equal("https://www.livenewsnow.com/business/fox-business-network-fbn.html", support.requested);
        support.html = "const streamURL = \"https:\\/\\/example.test\\/cnbc.m3u8?token=a%2Bb\\u0026expires=123\";";
        equal("https://example.test/cnbc.m3u8?token=a%2Bb&expires=123",
                support.resolve("https://www.newslive.com/business/cnbc-live-free.html"));
        support.html = "var C={\"streamUrl\":\"file:///C:/unexpected.m3u8\"};";
        try { support.resolve(page); throw new AssertionError("non-HTTP stream accepted"); }
        catch (MediaOfflineException expected) { }
        System.out.println("LiveNewsNowSupportTest passed: JSON Unicode/slashes, signed query preservation, old players, Fox fallback, NewsLive, validation");
    }
}
