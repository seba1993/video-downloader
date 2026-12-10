package com.github.luischavez.videodownloader.app.orchestrator;

import com.google.gson.*;
import com.sun.net.httpserver.HttpServer;
import mpx.integration.OrchestratorClient;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.util.concurrent.atomic.AtomicInteger;

/** Synthetic fixture only. Never starts Downloader.main, managers, or real streams. */
public final class OrchestratorBridgeSmokeTest {
    private static void check(boolean value,String message) {if(!value)throw new AssertionError(message);}
    public static void main(String[] args) throws Exception {
        Path root=Files.createTempDirectory("mpx-hook-smoke-");
        HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        AtomicInteger posts=new AtomicInteger(),gets=new AtomicInteger();
        Gson json=new Gson();String token="test-token-not-real-12345678901234567890";
        server.createContext("/v1/",exchange -> {
            check(("Bearer "+token).equals(exchange.getRequestHeaders().getFirst("Authorization")),"missing auth");
            String response;int status;
            if("POST".equals(exchange.getRequestMethod())) {
                int count=posts.incrementAndGet();String body=new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8);
                JsonObject event=json.fromJson(body,JsonObject.class);
                check("audio_part".equals(event.getAsJsonObject("media").get("kind").getAsString()),"measured media kind missing");
                if(count==1) {status=503;response="{}";}
                else {status=202;response="{\"result\":{\"deliveryId\":\""+String.join("",java.util.Collections.nCopies(64,"a"))+"\"}}";}
            } else {gets.incrementAndGet();status=200;response="{\"result\":{\"status\":\"accepted\",\"assetId\":\"asset-test\",\"recordingId\":\"recording-test\"}}";}
            byte[] bytes=response.getBytes(StandardCharsets.UTF_8);exchange.sendResponseHeaders(status,bytes.length);
            exchange.getResponseBody().write(bytes);exchange.close();
        });server.start();
        Path spool=root.resolve("spool"),media=root.resolve("Demo_2026_10_23_10_00_00.opus");
        Files.write(media,"synthetic fixture".getBytes(StandardCharsets.UTF_8));Files.setLastModifiedTime(media,FileTime.fromMillis(System.currentTimeMillis()-120000));
        OrchestratorClient client=new OrchestratorClient("http://127.0.0.1:"+server.getAddress().getPort(),token);
        try {
            try(OrchestratorBridge lifecycle=new OrchestratorBridge(root.resolve("lifecycle"),client,"downloader-main","PC1",file -> "audio_part")) {
                Process shortProcess=new ProcessBuilder(Paths.get(System.getProperty("java.home"),"bin","java").toString(),"-cp",System.getProperty("java.class.path"),WaitExit.class.getName()).start();
                lifecycle.watchProcess("456","Demo",java.util.Collections.singletonList(media),shortProcess.toHandle()).get(10,java.util.concurrent.TimeUnit.SECONDS);
                try(java.util.stream.Stream<Path> entries=Files.list(root.resolve("lifecycle"))) {
                    Path entry=entries.filter(path -> path.toString().endsWith(".capture.json")).findFirst().get();
                    check("closed".equals(json.fromJson(new String(Files.readAllBytes(entry),StandardCharsets.UTF_8),JsonObject.class).get("state").getAsString()),"natural exit must persist closure");
                }
            }
            long now=System.currentTimeMillis();
            try(OrchestratorBridge first=new OrchestratorBridge(spool,client,"downloader-main","PC1",file -> "audio_part")) {
                boolean locked=false;
                try(OrchestratorBridge duplicate=new OrchestratorBridge(spool,client,"downloader-main","PC1",file -> "audio_part")) { }
                catch(java.io.IOException expected) {locked=true;}
                check(locked,"duplicate spool owner must be rejected");
                first.recordClosed("123","Demo",media);first.drainOnce(now);
                check(posts.get()==1,"first delivery must fail once");
                first.drainOnce(now);check(posts.get()==1,"retry must respect backoff");
            }
            try(OrchestratorBridge restarted=new OrchestratorBridge(spool,client,"downloader-main","PC1",file -> {throw new AssertionError("cached event must survive restart");})) {
                restarted.drainOnce(now+600000);restarted.drainOnce(now+600001);restarted.drainOnce(now+600002);
                JsonObject summary=json.fromJson(new String(Files.readAllBytes(spool.resolve("status.json")),StandardCharsets.UTF_8),JsonObject.class);
                check(summary.get("accepted").getAsInt()==1,"receipt must be accepted once");
                check(posts.get()==2 && gets.get()==1,"duplicate send/receipt polling");
            }
            check(new String(Files.readAllBytes(media),StandardCharsets.UTF_8).equals("synthetic fixture"),"source changed");
            String identity=OrchestratorBridge.identity("downloader-main","PC1","123","d:\\señales\\demo.opus");
            check(identity.equals("1cc0dd305946aa7d083cea75715debfa7d783f3de247b1706fc4011cb537e025"),"canonical Python/Java identity mismatch");
            System.out.println("PASS natural exit, single owner, offline persistence, restart, backoff, receipt, no duplicate, source unchanged");
            System.out.println("IDENTITY "+identity);
        } finally {
            server.stop(0);
            try(java.util.stream.Stream<Path> paths=Files.walk(root)) {paths.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {try {Files.deleteIfExists(path);}catch(Exception ignored){}});}
        }
    }
    public static final class WaitExit { public static void main(String[] args) throws Exception {Thread.sleep(300);} }
}
