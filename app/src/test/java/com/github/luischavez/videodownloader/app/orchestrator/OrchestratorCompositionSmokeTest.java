package com.github.luischavez.videodownloader.app.orchestrator;

import com.google.gson.*;
import com.sun.net.httpserver.HttpServer;
import mpx.integration.OrchestratorClient;
import java.io.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.atomic.*;

public final class OrchestratorCompositionSmokeTest {
    private static void check(boolean value,String reason){if(!value)throw new AssertionError(reason);}
    private static String sha(Path file)throws Exception{byte[] value=MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file));StringBuilder result=new StringBuilder();for(byte b:value)result.append(String.format("%02x",b&255));return result.toString();}
    public static void main(String[] args)throws Exception{
        Path ffmpeg=Paths.get(args[0]).toAbsolutePath(),root=Files.createTempDirectory("mpx-composition-smoke-");
        String id=String.join("",Collections.nCopies(32,"b"));Path target=root.resolve("output").resolve("joined.opus"),spool=root.resolve("spool");
        Gson gson=new Gson();JsonArray parts=new JsonArray(),inputs=new JsonArray();List<Path> sources=new ArrayList<>();
        AtomicBoolean offline=new AtomicBoolean(true),completed=new AtomicBoolean(false);AtomicInteger posts=new AtomicInteger();
        HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        try{
            for(int i=0;i<2;i++){
                Path source=root.resolve("source "+i+"'s.opus");sources.add(source);
                Process fixture=new ProcessBuilder(ffmpeg.toString(),"-nostdin","-v","error","-f","lavfi","-i","sine=frequency="+(440+i*440)+":duration=1","-c:a","libopus",source.toString()).redirectError(ProcessBuilder.Redirect.INHERIT).start();
                check(fixture.waitFor()==0,"fixture generation failed");String hash=sha(source);
                JsonObject part=new JsonObject();part.addProperty("assetId","asset-"+i);part.addProperty("sha256",hash);parts.add(part);
                JsonObject input=new JsonObject();input.addProperty("assetId","asset-"+i);input.addProperty("sha256",hash);input.addProperty("sizeBytes",Files.size(source));
                JsonArray copies=new JsonArray();JsonObject copy=new JsonObject();copy.addProperty("uri",source.toString());copies.add(copy);input.add("copies",copies);inputs.add(input);
            }
            server.createContext("/v1/",exchange->{
                String path=exchange.getRequestURI().getPath();JsonObject result=new JsonObject();int code=200;
                if("POST".equals(exchange.getRequestMethod())){
                    posts.incrementAndGet();JsonObject event=gson.fromJson(new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8),JsonObject.class);
                    check(event.get("eventType").getAsString().equals("composition.completed"),"wrong event");
                    check(Files.exists(Paths.get(event.get("outputPath").getAsString())),"completion before output exists");
                    if(offline.get())code=503;
                    else{result.addProperty("deliveryId",String.join("",Collections.nCopies(64,"a")));completed.set(true);}
                }else if(path.endsWith("/inputs")){result.add("inputs",inputs);}
                else if(path.startsWith("/v1/plans/")){
                    result.addProperty("status",completed.get()?"completed":"planned");JsonObject manifest=new JsonObject();manifest.add("parts",parts);result.add("manifest",manifest);
                    if(completed.get()){JsonObject completion=new JsonObject();completion.addProperty("output_path",target.toString());completion.addProperty("asset_id","output-asset");completion.addProperty("recording_id","output-recording");result.add("completion",completion);}
                }else{result.addProperty("status","accepted");result.addProperty("assetId","output-asset");result.addProperty("recordingId","output-recording");}
                JsonObject envelope=new JsonObject();envelope.add("result",result);byte[] bytes=gson.toJson(envelope).getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(code,bytes.length);exchange.getResponseBody().write(bytes);exchange.close();
            });server.start();
            OrchestratorClient client=new OrchestratorClient("http://127.0.0.1:"+server.getAddress().getPort(),"test-token-not-real-12345678901234567890");
            Files.createDirectories(target.getParent());Files.write(target,"existing user file".getBytes(StandardCharsets.UTF_8));
            boolean protectedFile=false;try{OrchestratorCompositionMain.execute(client,id,target,spool,ffmpeg,"PC1",1);}catch(IOException expected){protectedFile=true;}
            check(protectedFile && new String(Files.readAllBytes(target),StandardCharsets.UTF_8).equals("existing user file"),"existing output must not be overwritten");
            Files.delete(target); // Own temporary fixture only; never production media.
            byte[] original=Files.readAllBytes(sources.get(0));byte[] changed=original.clone();changed[changed.length/2]^=1;Files.write(sources.get(0),changed);
            boolean rejected=false;try{OrchestratorCompositionMain.execute(client,id,target,spool,ffmpeg,"PC1",1);}catch(IOException expected){rejected=true;}
            check(rejected && !Files.exists(target),"modified input must be rejected");Files.write(sources.get(0),original);
            boolean pending=false;try{OrchestratorCompositionMain.execute(client,id,target,spool,ffmpeg,"PC1",1);}catch(IOException expected){pending=true;}
            check(pending && Files.size(target)>0,"offline completion must retain output");long modified=Files.getLastModifiedTime(target).toMillis();
            offline.set(false);JsonObject accepted=OrchestratorCompositionMain.execute(client,id,target,spool,ffmpeg,"PC1",20);
            check("accepted".equals(accepted.get("status").getAsString()),"missing receipt");
            JsonObject replay=OrchestratorCompositionMain.execute(client,id,target,spool,ffmpeg,"PC1",20);
            check(replay.get("reused").getAsBoolean(),"completed plan must not repeat");
            check(Files.getLastModifiedTime(target).toMillis()==modified,"output was regenerated");
            check(Arrays.equals(original,Files.readAllBytes(sources.get(0))),"source changed");check(posts.get()==2,"wrong delivery retry count");
            System.out.println("PASS -c copy, quoted paths, source hash, offline output retention, resume, no repeat, sources preserved");
        }finally{server.stop(0);try(java.util.stream.Stream<Path> paths=Files.walk(root)){paths.sorted(Comparator.reverseOrder()).forEach(path->{try{Files.deleteIfExists(path);}catch(Exception ignored){}});}}
    }
}
