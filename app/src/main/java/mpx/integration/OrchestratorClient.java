package mpx.integration;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Java 8+, no third-party dependencies. Local operator API; never expose its token to the web. */
public final class OrchestratorClient {
    private final String base;
    private final String token;

    public OrchestratorClient(String base, String token) throws IOException {
        URL url = new URL(base);
        if (!"http".equals(url.getProtocol()) || !("127.0.0.1".equals(url.getHost()) || "localhost".equals(url.getHost()))
                || url.getUserInfo() != null || url.getQuery() != null || url.getRef() != null
                || !(url.getPath().isEmpty() || "/".equals(url.getPath()))) {
            throw new IOException("Expected local HTTP API base URL");
        }
        if (token == null || token.length() < 32) throw new IOException("Missing private operator API token");
        this.base = base.endsWith("/") ? base.substring(0, base.length()-1) : base;
        this.token = token;
    }

    public String status() throws IOException { return request("GET", "/v1/status", null); }
    public String submit(String eventJson) throws IOException { return request("POST", "/v1/events", eventJson); }
    public String receipt(String deliveryId) throws IOException {
        if (deliveryId == null || !deliveryId.matches("[a-f0-9]{64}")) throw new IOException("Invalid delivery ID");
        return request("GET", "/v1/deliveries/" + deliveryId, null);
    }
    public String plan(String planId) throws IOException { return request("GET", planPath(planId), null); }
    public String inputs(String planId) throws IOException { return request("GET", planPath(planId) + "/inputs", null); }
    public String claimWork(String json) throws IOException { return request("POST","/v1/work",json); }
    public String renewWork(String id,String json) throws IOException { return request("POST",workPath(id)+"/renew",json); }
    public String finishWork(String id,String json) throws IOException { return request("POST",workPath(id)+"/finish",json); }
    private String workPath(String id) throws IOException {
        if(id==null || !id.matches("[a-f0-9]{32}"))throw new IOException("Invalid execution ID");
        return "/v1/work/"+id;
    }
    private String planPath(String id) throws IOException {
        if (id == null || !id.matches("[a-f0-9]{32}")) throw new IOException("Invalid plan ID");
        return "/v1/plans/" + id;
    }

    private String request(String method, String path, String body) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(base + path).openConnection(java.net.Proxy.NO_PROXY);
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(3000); connection.setReadTimeout(10000);
        connection.setRequestMethod(method);
        connection.setRequestProperty("Authorization", "Bearer " + token);
        connection.setRequestProperty("Accept", "application/json");
        try {
            if (body != null) {
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                if (bytes.length > 65536) throw new IOException("Event is too large");
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                connection.setFixedLengthStreamingMode(bytes.length);
                try (java.io.OutputStream output = connection.getOutputStream()) { output.write(bytes); }
            }
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) throw new IOException("Orchestrator HTTP " + code);
            try (InputStream input = connection.getInputStream(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[4096]; int read;
                while ((read = input.read(buffer)) != -1) {
                    if (output.size()+read > 1048576) throw new IOException("Response is too large");
                    output.write(buffer, 0, read);
                }
                return new String(output.toByteArray(), StandardCharsets.UTF_8);
            }
        } finally { connection.disconnect(); }
    }
}
