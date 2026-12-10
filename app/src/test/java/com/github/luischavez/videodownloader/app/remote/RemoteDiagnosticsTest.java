package com.github.luischavez.videodownloader.app.remote;

import com.github.luischavez.videodownloader.app.AppContext;
import com.github.luischavez.videodownloader.app.configuration.StreamConfiguration;
import com.github.luischavez.videodownloader.app.task.ScheduleStreamTask;
import com.github.luischavez.videodownloader.configuration.ConfigurationManager;
import com.github.luischavez.videodownloader.schedule.*;
import com.github.luischavez.videodownloader.support.*;
import com.github.luischavez.videodownloader.task.TaskManager;
import com.google.gson.*;
import java.lang.reflect.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

public class RemoteDiagnosticsTest {
    @SuppressWarnings("unchecked") static <T> T proxy(Class<T> type, InvocationHandler h) {
        return (T) java.lang.reflect.Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, h);
    }
    public static void main(String[] args) throws Exception {
        StreamConfiguration config = new StreamConfiguration();
        config.setAlias("Synthetic News"); config.setCountry("USA"); config.setEnabled(true);
        config.setUrl("https://synthetic.test/live"); config.setType("Audio Opus");
        config.setTimeZoneId("America/New_York"); config.setScheduleWhenAvailable(true);
        Map<Class<?>,Object> managers = new HashMap<>();
        ScheduleManager.ScheduleEntry[] entry = new ScheduleManager.ScheduleEntry[1];
        managers.put(ConfigurationManager.class, proxy(ConfigurationManager.class, (p,m,a) -> {
            if (m.getName().equals("find")) return config;
            if (m.getName().equals("list")) return new ArrayList<>(Collections.singletonList(config));
            return null;
        }));
        managers.put(ScheduleManager.class, proxy(ScheduleManager.class, (p,m,a) -> entry[0]));
        managers.put(TaskManager.class, proxy(TaskManager.class, (p,m,a) -> null));
        managers.put(SupportManager.class, proxy(SupportManager.class, (p,m,a) -> {
            if (m.getName().equals("get")) return proxy(Support.class, (sp,sm,sa) -> null);
            if (m.getName().equals("mediaOrThrow")) throw new MediaOfflineException("HTTP 403 https://example.test/?token=SECRET");
            return null;
        }));
        com.github.luischavez.videodownloader.system.System system = proxy(com.github.luischavez.videodownloader.system.System.class,
                (p,m,a) -> m.getName().equals("getManager") ? managers.get(a[0]) : null);
        Constructor<AppContext> constructor = AppContext.class.getDeclaredConstructor(com.github.luischavez.videodownloader.system.System.class);
        constructor.setAccessible(true);
        AppContext context = constructor.newInstance(system);
        ScheduleStreamTask task = new ScheduleStreamTask(context, config.uid());
        entry[0] = new ScheduleManager.ScheduleEntry(new AllTimeSchedule(), task);
        try { task.run(); } catch (MediaOfflineException expected) { }
        Properties properties = new Properties(); properties.setProperty("bind", "127.0.0.1");
        int port;
        try (ServerSocket socket = new ServerSocket(0, 0, InetAddress.getByName("127.0.0.1"))) { port = socket.getLocalPort(); }
        properties.setProperty("port", Integer.toString(port));
        properties.setProperty("token", "synthetic-test-token-not-a-real-credential");
        Constructor<RemoteApiServer> apiConstructor = RemoteApiServer.class.getDeclaredConstructor(AppContext.class, Properties.class);
        apiConstructor.setAccessible(true);
        RemoteApiServer server = apiConstructor.newInstance(context, properties);
        Method start = RemoteApiServer.class.getDeclaredMethod("start"); start.setAccessible(true); start.invoke(server);
        String base = "http://127.0.0.1:" + port;
        try {
            HttpURLConnection denied = (HttpURLConnection)new URL(base + "/api/streams").openConnection();
            try { if (denied.getResponseCode() != 401) throw new AssertionError("unauthenticated API accepted"); }
            finally { denied.disconnect(); }
            HttpURLConnection request = (HttpURLConnection)new URL(base + "/api/streams").openConnection();
            request.setRequestProperty("Authorization", "Bearer " + properties.getProperty("token"));
            try {
                String body;
                try (java.io.InputStream in = request.getInputStream()) { body = new String(in.readAllBytes(), StandardCharsets.UTF_8); }
                JsonObject row = JsonParser.parseString(body).getAsJsonArray().get(0).getAsJsonObject();
                if (!"error".equals(row.get("status").getAsString()) || row.get("lastAttemptAt").isJsonNull()
                        || row.get("attemptCount").getAsInt() != 1 || !row.get("lastError").getAsString().contains("403")
                        || body.contains("SECRET")) throw new AssertionError("API diagnostics missing or unsafe: " + body);
            } finally { request.disconnect(); }
            HttpURLConnection page = (HttpURLConnection)new URL(base + "/").openConnection();
            try (java.io.InputStream in = page.getInputStream()) {
                String html = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                if (!html.contains("lastAttemptAt") || !html.contains("lastErrorAt")) throw new AssertionError("old dashboard packaged");
            } finally { page.disconnect(); }
            System.out.println("RemoteDiagnosticsTest passed: authenticated API, attempts/errors/redaction, packaged dashboard");
            if (args.length > 0 && "serve".equals(args[0])) {
                System.out.println("SYNTHETIC_UI_URL=" + base);
                Thread.sleep(180000);
            }
        } finally { server.stop(); task.cancelTimers(); }
    }
}
