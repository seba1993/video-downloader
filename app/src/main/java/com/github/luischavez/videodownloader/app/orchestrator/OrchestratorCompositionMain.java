package com.github.luischavez.videodownloader.app.orchestrator;

import com.google.gson.*;
import mpx.integration.OrchestratorClient;
import java.io.*;
import java.nio.channels.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

/** Explicit plan executor. Does not start the GUI or run its global PID cleanup. */
public final class OrchestratorCompositionMain {
    private static final Gson JSON=new GsonBuilder().disableHtmlEscaping().create();

    public static void main(String[] args) throws Exception {
        if(args.length!=3) {System.err.println("Usage: config.properties planId output-file");System.exit(2);return;}
        Path config=Paths.get(args[0]).toAbsolutePath();Properties properties=new Properties();
        try(InputStream input=Files.newInputStream(config)){properties.load(input);}
        if(!Boolean.parseBoolean(properties.getProperty("allowPlanExecution","false")))throw new IOException("Explicit plan execution is disabled in configuration");
        Path credentials=Paths.get(properties.getProperty("credentialFile"));
        if(!credentials.isAbsolute())credentials=config.getParent().resolve(credentials);
        JsonObject secret=JSON.fromJson(new String(Files.readAllBytes(credentials),StandardCharsets.UTF_8),JsonObject.class);
        OrchestratorClient client=new OrchestratorClient(properties.getProperty("endpoint"),secret.get("token").getAsString());
        Path spool=Paths.get(properties.getProperty("spoolDirectory","orchestrator-outbox"));
        if(!spool.isAbsolute())spool=config.getParent().resolve(spool);
        Path ffmpeg=config.getParent().resolve("tools").resolve(System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win")?"ffmpeg.exe":"ffmpeg");
        try {
            JsonObject result=execute(client,args[1],Paths.get(args[2]),spool,ffmpeg,properties.getProperty("hostId","PC1"),600);
            System.out.println(JSON.toJson(result));
        } catch(Exception error) {
            System.err.println("Composition not completed: "+error.getClass().getSimpleName()+"; consult the plan status and execution log.");System.exit(1);
        }
    }

    public static JsonObject execute(OrchestratorClient client,String planId,Path target,Path spool,Path ffmpeg,String hostId,long receiptTimeoutSeconds) throws Exception {
        return execute(client,planId,target,spool,ffmpeg,hostId,receiptTimeoutSeconds,()->true);
    }
    public static JsonObject execute(OrchestratorClient client,String planId,Path target,Path spool,Path ffmpeg,String hostId,long receiptTimeoutSeconds,java.util.function.BooleanSupplier keepLease) throws Exception {
        checkLease(keepLease);
        if(!planId.matches("[a-f0-9]{32}"))throw new IOException("Invalid plan ID");
        target=target.toAbsolutePath().normalize();Path control=spool.resolve("compositions").resolve(planId);Files.createDirectories(control);
        try(FileChannel channel=FileChannel.open(control.resolve("execution.lock"),StandardOpenOption.CREATE,StandardOpenOption.WRITE)) {
            FileLock lock;
            try {lock=channel.tryLock();} catch(OverlappingFileLockException error) {throw new IOException("Another executor owns this plan");}
            if(lock==null)throw new IOException("Another executor owns this plan");
            try {
                JsonObject plan=result(client.plan(planId)),manifest=plan.getAsJsonObject("manifest");
                if("completed".equals(plan.get("status").getAsString())) {
                    JsonObject completed=plan.getAsJsonObject("completion");
                    if(!OrchestratorBridge.normalize(Paths.get(completed.get("output_path").getAsString())).equals(OrchestratorBridge.normalize(target)))
                        throw new IOException("Plan already completed at another path");
                    JsonObject done=new JsonObject();done.addProperty("status","accepted");done.addProperty("reused",true);
                    done.addProperty("assetId",completed.get("asset_id").getAsString());done.addProperty("recordingId",completed.get("recording_id").getAsString());return done;
                }
                Path jobFile=control.resolve("job.json");JsonObject job=Files.isRegularFile(jobFile)?read(jobFile):new JsonObject();
                if(job.has("outputPath") && !job.get("outputPath").getAsString().equals(target.toString()))throw new IOException("Output path changed for this execution");
                job.addProperty("outputPath",target.toString());job.addProperty("planId",planId);
                boolean recover=job.has("state") && Arrays.asList("output_ready","submitted").contains(job.get("state").getAsString());
                if(Files.exists(target) && !recover)throw new IOException("Refusing to overwrite an existing output");
                if(!Files.exists(target)) {
                    JsonObject resolved=result(client.inputs(planId));Map<String,JsonObject> byId=new HashMap<>();
                    for(JsonElement row:resolved.getAsJsonArray("inputs"))byId.put(row.getAsJsonObject().get("assetId").getAsString(),row.getAsJsonObject());
                    StringBuilder list=new StringBuilder("ffconcat version 1.0\n");int verified=0;
                    for(JsonElement item:manifest.getAsJsonArray("parts")) {
                        checkLease(keepLease);
                        JsonObject part=item.getAsJsonObject(),input=byId.get(part.get("assetId").getAsString());
                        if(input==null || !input.get("sha256").getAsString().equals(part.get("sha256").getAsString()))throw new IOException("Input identity changed");
                        Path source=null;
                        for(JsonElement copy:input.getAsJsonArray("copies")) {Path candidate=Paths.get(copy.getAsJsonObject().get("uri").getAsString());if(Files.isRegularFile(candidate)){source=candidate.toRealPath();break;}}
                        if(source==null)throw new IOException("Source unavailable on this host");
                        if(source.equals(target) || (Files.exists(target) && Files.isSameFile(source,target)))throw new IOException("Output cannot replace a source");
                        long bytes=Files.size(source),modified=Files.getLastModifiedTime(source).toMillis();
                        if(bytes!=input.get("sizeBytes").getAsLong() || !digest(source,keepLease).equals(input.get("sha256").getAsString()) || bytes!=Files.size(source) || modified!=Files.getLastModifiedTime(source).toMillis())
                            throw new IOException("Source verification failed");
                        String path=source.toString().replace('\\','/');
                        if(path.chars().anyMatch(c -> c<32))throw new IOException("Unsupported control character in source path");
                        list.append("file '").append(path.replace("'","'\\''")).append("'\n");
                        System.out.println("Verified source "+(++verified));
                    }
                    Files.createDirectories(target.getParent());Path concat=control.resolve("sources.ffconcat");Files.write(concat,list.toString().getBytes(StandardCharsets.UTF_8));
                    int dot=target.getFileName().toString().lastIndexOf('.');if(dot<0)throw new IOException("Output extension required");
                    String extension=target.getFileName().toString().substring(dot);
                    Path partial=target.resolveSibling("."+target.getFileName()+".processing-"+UUID.randomUUID()+extension);
                    job.addProperty("state","rendering");job.addProperty("partialPath",partial.toString());write(jobFile,job);
                    Process process=new ProcessBuilder(ffmpeg.toString(),"-nostdin","-hide_banner","-loglevel","error","-n",
                        "-f","concat","-safe","0","-i",concat.toString(),"-map","0","-c","copy",partial.toString())
                        .redirectError(control.resolve("ffmpeg.log").toFile()).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
                    int code;
                    try {
                        while(!process.waitFor(2,java.util.concurrent.TimeUnit.SECONDS)) {
                            if(!keepLease.getAsBoolean()){process.destroyForcibly();throw new IOException("Execution lease lost");}
                        }
                        code=process.exitValue();
                    } catch(InterruptedException interrupted) {process.destroyForcibly();Thread.currentThread().interrupt();throw interrupted;}
                    if(code!=0)throw new IOException("FFmpeg failed; partial output retained for review");
                    checkLease(keepLease);
                    Files.move(partial,target); // No REPLACE_EXISTING; leave any conflicting file untouched.
                    job.addProperty("state","output_ready");write(jobFile,job);
                    System.out.println("Stream copy finished; awaiting catalog verification");
                }
                long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(receiptTimeoutSeconds);
                while(System.nanoTime()<deadline) {
                    checkLease(keepLease);
                    try {
                        if(!job.has("deliveryId")) {
                            JsonObject event=new JsonObject();event.addProperty("protocolVersion",1);event.addProperty("eventType","composition.completed");
                            event.addProperty("eventId","composition-"+planId);event.addProperty("producer","downloader-plan-runner");
                            event.addProperty("hostId",hostId);event.addProperty("planId",planId);event.addProperty("outputPath",target.toString());
                            JsonObject queued=result(client.submit(JSON.toJson(event)));job.addProperty("deliveryId",queued.get("deliveryId").getAsString());job.addProperty("state","submitted");write(jobFile,job);
                        }
                        JsonObject receipt=result(client.receipt(job.get("deliveryId").getAsString()));String state=receipt.get("status").getAsString();
                        if("accepted".equals(state)){job.addProperty("state","accepted");job.add("receipt",receipt);write(jobFile,job);return receipt;}
                        if("needs_attention".equals(state)){job.addProperty("state","needs_attention");write(jobFile,job);throw new ReceiptRejected();}
                    } catch(ReceiptRejected rejected) {throw rejected;}
                    catch(IOException unavailable) {job.addProperty("lastErrorType",unavailable.getClass().getSimpleName());write(jobFile,job);}
                    Thread.sleep(5000);
                }
                throw new IOException("Receipt pending; output retained, rerun to resume delivery");
            } finally {lock.release();}
        }
    }

    private static final class ReceiptRejected extends IOException { }
    private static JsonObject result(String text) {return JSON.fromJson(text,JsonObject.class).getAsJsonObject("result");}
    private static JsonObject read(Path path) throws IOException {return JSON.fromJson(new String(Files.readAllBytes(path),StandardCharsets.UTF_8),JsonObject.class);}
    private static void write(Path path,JsonObject body) throws IOException {
        Path temporary=path.resolveSibling(path.getFileName()+".tmp");Files.write(temporary,JSON.toJson(body).getBytes(StandardCharsets.UTF_8));
        Files.move(temporary,path,StandardCopyOption.REPLACE_EXISTING);
    }
    private static void checkLease(java.util.function.BooleanSupplier keep) throws IOException {if(!keep.getAsBoolean())throw new IOException("Execution lease lost");}
    private static String digest(Path file,java.util.function.BooleanSupplier keep) throws Exception {
        MessageDigest digest=MessageDigest.getInstance("SHA-256");byte[] buffer=new byte[1024*1024];
        try(InputStream input=Files.newInputStream(file)){int read;while((read=input.read(buffer))!=-1){checkLease(keep);digest.update(buffer,0,read);}}
        StringBuilder result=new StringBuilder();for(byte b:digest.digest())result.append(String.format("%02x",b&255));return result.toString();
    }
}
