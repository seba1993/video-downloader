package com.github.luischavez.videodownloader.support;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;

public class HttpTimeoutTest {
    private static final com.github.luischavez.videodownloader.Context CONTEXT =
            (com.github.luischavez.videodownloader.Context) java.lang.reflect.Proxy.newProxyInstance(
                    HttpTimeoutTest.class.getClassLoader(), new Class<?>[]{com.github.luischavez.videodownloader.Context.class}, (p,m,a) -> null);
    static class Support extends BaseSupport {
        Support() { super(CONTEXT); }
        String fetch(String url) throws Exception { return getContent(url); }
        protected Pattern[] getLocationPatterns() { return new Pattern[0]; }
        protected MediaResolver[] getMediaResolvers() { return new MediaResolver[0]; }
        protected String[] getLinks(String location) { return new String[0]; }
        public com.github.luischavez.videodownloader.task.Task generateTask(String l, Media m, Map<String,Object> p) { return null; }
    }
    static void timeout(Callable<?> call) throws Exception {
        long start = System.nanoTime();
        try { call.call(); throw new AssertionError("request did not time out"); }
        catch (AssertionError e) { throw e; }
        catch (Exception e) {
            Throwable cause = e;
            while (cause.getCause() != null) cause = cause.getCause();
            if (!(cause instanceof SocketTimeoutException)) throw new AssertionError("wrong failure", e);
        }
        if (TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start) > 2500) throw new AssertionError("timeout too late");
    }
    public static void main(String[] args) throws Exception {
        System.setProperty("downloader.http.readTimeoutMillis", "200");
        System.setProperty("downloader.http.connectTimeoutMillis", "200");
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        ExecutorService workers = Executors.newCachedThreadPool(r -> {Thread t = new Thread(r); t.setDaemon(true); return t;});
        server.setExecutor(workers);
        server.createContext("/ok", exchange -> {
            byte[] body = "ok".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            try (java.io.OutputStream out = exchange.getResponseBody()) { out.write(body); }
            finally { exchange.close(); }
        });
        server.createContext("/slow", exchange -> {
            try { Thread.sleep(1500); exchange.sendResponseHeaders(200, 0); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            finally { exchange.close(); }
        });
        server.createContext("/body", exchange -> {
            exchange.sendResponseHeaders(200, 100);
            try { exchange.getResponseBody().write(1); exchange.getResponseBody().flush(); Thread.sleep(1500); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            finally { exchange.close(); }
        });
        server.createContext("/denied", exchange -> { exchange.sendResponseHeaders(403, -1); exchange.close(); });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            Support support = new Support();
            timeout(() -> support.fetch(base + "/slow"));
            timeout(() -> support.fetch(base + "/body"));
            try { support.fetch(base + "/denied"); throw new AssertionError("403 accepted"); }
            catch (MediaOfflineException expected) { }
            for (int i = 0; i < 10; i++) if (!"ok".equals(support.fetch(base + "/ok"))) throw new AssertionError("HTTP recovery failed");
            Class<?> generic = Class.forName("GenericSupport");
            Object instance = generic.getConstructor(com.github.luischavez.videodownloader.Context.class).newInstance(CONTEXT);
            java.lang.reflect.Method post = generic.getDeclaredMethod("postJson", String.class, String.class, Map.class);
            post.setAccessible(true);
            timeout(() -> {try { return post.invoke(instance, base + "/slow", "{}", Collections.emptyMap()); }
                catch (java.lang.reflect.InvocationTargetException e) { throw (Exception)e.getCause(); }});
            if (!"ok".equals(post.invoke(instance, base + "/ok", "{}", Collections.emptyMap()).toString().trim())) throw new AssertionError("POST recovery failed");
            System.out.println("HttpTimeoutTest passed: stalled headers/body, ABC-style POST, 403, subsequent requests");
        } finally { server.stop(0); workers.shutdownNow(); }
    }
}
