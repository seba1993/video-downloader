package com.github.luischavez.videodownloader.app.orchestrator;

import com.github.luischavez.videodownloader.app.AppContext;
import com.github.luischavez.videodownloader.app.configuration.StreamConfiguration;
import com.github.luischavez.videodownloader.configuration.ConfigurationManager;
import com.github.luischavez.videodownloader.support.FFMPEGTask;
import com.github.luischavez.videodownloader.task.Task;
import com.github.luischavez.videodownloader.task.TaskManager;
import com.google.gson.*;
import mpx.integration.OrchestratorClient;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.*;
import java.util.concurrent.*;

/** Optional, non-blocking delivery of closed capture files. Never moves/deletes media. */
public final class OrchestratorBridge implements AutoCloseable {
    public interface KindProbe { String inspect(Path file) throws Exception; }
    private static final Gson JSON = new GsonBuilder().disableHtmlEscaping().create();
    private final Path spool;
    private final OrchestratorClient client;
    private final String instanceId, hostId;
    private final KindProbe probe;
    private final FileChannel lockChannel;
    private final FileLock spoolLock;
    private final ScheduledExecutorService executor;
    private final Set<String> watching = ConcurrentHashMap.newKeySet();

    public OrchestratorBridge(Path spool, OrchestratorClient client, String instanceId, String hostId, KindProbe probe) throws IOException {
        this.spool=spool; this.client=client; this.instanceId=instanceId; this.hostId=hostId; this.probe=probe;
        Files.createDirectories(spool);
        lockChannel=FileChannel.open(spool.resolve(".delivery.lock"),StandardOpenOption.CREATE,StandardOpenOption.WRITE);
        FileLock acquired;
        try {acquired=lockChannel.tryLock();} catch(RuntimeException error) {lockChannel.close();throw new IOException("Delivery spool is already in use");}
        if(acquired==null) {lockChannel.close();throw new IOException("Delivery spool is already in use");}
        spoolLock=acquired;
        executor=Executors.newScheduledThreadPool(2, runnable -> { Thread t=new Thread(runnable,"OrchestratorDelivery");t.setDaemon(true);return t; });
    }

    public static OrchestratorBridge startIfConfigured(AppContext context) {
        Path config=Paths.get(context.getWorkingDir(),"orchestrator.properties");
        if (!Files.isRegularFile(config)) return null;
        try (InputStream input=Files.newInputStream(config)) {
            Properties p=new Properties();p.load(input);
            if (!Boolean.parseBoolean(p.getProperty("enabled","false"))) return null;
            Path credentialPath=Paths.get(p.getProperty("credentialFile"));
            if(!credentialPath.isAbsolute())credentialPath=Paths.get(context.getWorkingDir()).resolve(credentialPath);
            JsonObject credential=JSON.fromJson(new String(Files.readAllBytes(credentialPath),StandardCharsets.UTF_8),JsonObject.class);
            OrchestratorClient client=new OrchestratorClient(p.getProperty("endpoint","http://127.0.0.1:8790"),credential.get("token").getAsString());
            Path ffprobe=Paths.get(context.getWorkingDir(),"tools",System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win")?"ffprobe.exe":"ffprobe");
            Path spoolPath=Paths.get(p.getProperty("spoolDirectory","orchestrator-outbox"));
            if(!spoolPath.isAbsolute())spoolPath=Paths.get(context.getWorkingDir()).resolve(spoolPath);
            OrchestratorBridge bridge=new OrchestratorBridge(spoolPath,client,
                p.getProperty("instanceId","downloader-main"),p.getProperty("hostId","PC1"),file -> measuredKind(ffprobe,file));
            bridge.executor.scheduleWithFixedDelay(() -> bridge.observe(context),0,2,TimeUnit.SECONDS);
            bridge.executor.scheduleWithFixedDelay(() -> bridge.drainQuietly(),5,15,TimeUnit.SECONDS);
            context.info(OrchestratorBridge.class,"local orchestration delivery enabled");
            return bridge;
        } catch (Exception error) {
            context.error(OrchestratorBridge.class,"orchestration disabled: "+error.getClass().getSimpleName());return null;
        }
    }

    private void observe(AppContext context) {
        try {
            TaskManager manager=context.getSystem().getManager(TaskManager.class);
            for (StreamConfiguration configuration:context.getSystem().getManager(ConfigurationManager.class).list(StreamConfiguration.class)) {
                Task task=manager.get(configuration.uid());
                if (!(task instanceof FFMPEGTask) || !task.isRunning()) continue;
                String key=configuration.uid()+":"+task.pid();
                if (!watching.add(key)) continue;
                FFMPEGTask ff=(FFMPEGTask)task;
                final String uid=Long.toString(configuration.uid()),alias=configuration.getAlias();
                final long pid=task.pid();
                final List<Path> paths=new ArrayList<>();
                try {
                    for (String filename:ff.getFileNames()) {
                        Path path=Paths.get(filename);
                        if (!path.isAbsolute()) path=Paths.get(ff.getDestinationPath()).resolve(path);
                        path=path.toAbsolutePath().normalize();paths.add(path);
                    }
                    Optional<ProcessHandle> process=ProcessHandle.of(pid);
                    if (process.isPresent()) watchProcess(uid,alias,paths,process.get()).whenComplete((unused,error) -> watching.remove(key));
                    else { for(Path path:paths) record(uid,alias,path,pid,true);watching.remove(key); }
                } catch(Exception error) { watching.remove(key); }
            }
        } catch(Exception ignored) { /* Capture managers must never depend on delivery availability. */ }
    }

    public synchronized void recordClosed(String uid,String alias,Path file) throws Exception { record(uid,alias,file,-1,true); }

    public CompletableFuture<Void> watchProcess(String uid,String alias,List<Path> files,ProcessHandle process) throws Exception {
        final List<Path> frozen=new ArrayList<>(files);
        for(Path file:frozen)record(uid,alias,file,process.pid(),false);
        return process.onExit().thenRun(() -> {
            for(Path file:frozen)try {record(uid,alias,file,process.pid(),true);}catch(Exception ignored) { }
        });
    }

    private synchronized void record(String uid,String alias,Path file,long pid,boolean closed) throws Exception {
        String normalized=normalize(file),id=identity(instanceId,hostId,uid,normalized);
        Path target=spool.resolve(id+".capture.json");
        JsonObject entry=Files.isRegularFile(target)?read(target):new JsonObject();
        if (entry.has("state") && !"watching".equals(entry.get("state").getAsString())) return;
        entry.addProperty("uid",uid);entry.addProperty("alias",alias);entry.addProperty("path",normalized);entry.addProperty("pid",pid);
        entry.addProperty("pidStartedAt",pid>0?ProcessHandle.of(pid).flatMap(p -> p.info().startInstant()).map(t -> t.toEpochMilli()).orElse(0L):0L);
        entry.addProperty("state",closed?"closed":"watching");
        atomic(target,entry);
    }

    public static String normalize(Path path) throws IOException {
        String value=path.toFile().getCanonicalPath();
        return System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win")?value.toLowerCase(Locale.ROOT):value;
    }

    public static String identity(String instance,String host,String uid,String normalized) throws Exception {
        byte[] bytes=MessageDigest.getInstance("SHA-256").digest(JSON.toJson(Arrays.asList(instance,host,uid,normalized)).getBytes(StandardCharsets.UTF_8));
        StringBuilder result=new StringBuilder();for(byte b:bytes)result.append(String.format("%02x",b&255));return result.toString();
    }

    public synchronized void drainOnce() throws Exception { drainOnce(System.currentTimeMillis()); }
    public synchronized void drainOnce(long nowMillis) throws Exception {
        int handled=0;
        try(DirectoryStream<Path> entries=Files.newDirectoryStream(spool,"*.capture.json")) {
            for(Path target:entries) {
                if (handled>=3) break;
                JsonObject entry;
                try { entry=read(target); } catch(Exception ignored) { continue; }
                String state=entry.get("state").getAsString();
                if ("accepted".equals(state) || "needs_attention".equals(state)) continue;
                if (entry.has("nextAttemptAt") && entry.get("nextAttemptAt").getAsLong()>nowMillis) continue;
                Path media=Paths.get(entry.get("path").getAsString());
                if ("watching".equals(state)) {
                    long pid=entry.get("pid").getAsLong();
                    Optional<ProcessHandle> process=pid>0?ProcessHandle.of(pid):Optional.empty();
                    long expected=entry.has("pidStartedAt")?entry.get("pidStartedAt").getAsLong():0L;
                    if (process.isPresent() && process.get().isAlive() && (expected==0 || process.get().info().startInstant().map(t -> t.toEpochMilli()==expected).orElse(false))) continue;
                    entry.addProperty("state","closed");atomic(target,entry);state="closed";
                }
                if (!Files.isRegularFile(media) || Files.size(media)==0 || nowMillis-Files.getLastModifiedTime(media).toMillis()<60000) continue;
                handled++;
                try {
                    if ("closed".equals(state)) {
                        String id=target.getFileName().toString().replace(".capture.json","");
                        JsonObject event=entry.has("event")?entry.getAsJsonObject("event"):event(entry,id,probe.inspect(media));
                        entry.add("event",event);atomic(target,entry); // Durable before network I/O.
                        JsonObject response=JSON.fromJson(client.submit(JSON.toJson(event)),JsonObject.class);
                        entry.addProperty("deliveryId",response.getAsJsonObject("result").get("deliveryId").getAsString());
                        entry.addProperty("state","submitted");entry.remove("errorType");entry.remove("nextAttemptAt");atomic(target,entry);
                    } else if ("submitted".equals(state)) {
                        JsonObject response=JSON.fromJson(client.receipt(entry.get("deliveryId").getAsString()),JsonObject.class).getAsJsonObject("result");
                        String received=response.get("status").getAsString();
                        if ("accepted".equals(received)) {entry.addProperty("state","accepted");entry.add("receipt",response);}
                        else if ("needs_attention".equals(received)) entry.addProperty("state","needs_attention");
                        atomic(target,entry);
                    }
                } catch(Exception error) {
                    int attempts=entry.has("attempts")?entry.get("attempts").getAsInt()+1:1;
                    entry.addProperty("attempts",attempts);entry.addProperty("nextAttemptAt",nowMillis+Math.min(300000L,15000L*(1L<<Math.min(attempts,4))));
                    entry.addProperty("errorType",error.getClass().getSimpleName());atomic(target,entry);
                }
            }
        }
        JsonObject status=new JsonObject();status.addProperty("lastWorkAt",System.currentTimeMillis());
        int accepted=0,pending=0,attention=0;
        try(DirectoryStream<Path> entries=Files.newDirectoryStream(spool,"*.capture.json")) {
            for(Path target:entries) try {String state=read(target).get("state").getAsString();if("accepted".equals(state))accepted++;else if("needs_attention".equals(state))attention++;else pending++;} catch(Exception ignored) {attention++;}
        }
        status.addProperty("accepted",accepted);status.addProperty("pending",pending);status.addProperty("needsAttention",attention);atomic(spool.resolve("status.json"),status);
    }

    private JsonObject event(JsonObject entry,String id,String kind) throws Exception {
        Path path=Paths.get(entry.get("path").getAsString());String name=path.getFileName().toString();
        int dot=name.lastIndexOf('.');String stem=dot<0?name:name.substring(0,dot),alias=entry.get("alias").getAsString();
        if (stem.length()<20 || !stem.substring(0,stem.length()-20).equalsIgnoreCase(alias)) throw new IOException("Capture name needs review");
        LocalDateTime stamp=LocalDateTime.parse(stem.substring(stem.length()-19),DateTimeFormatter.ofPattern("uuuu_MM_dd_HH_mm_ss").withResolverStyle(ResolverStyle.STRICT));
        JsonObject media=new JsonObject();media.addProperty("path",entry.get("path").getAsString());media.addProperty("kind",kind);
        media.addProperty("source_key","capture-file:"+id);media.addProperty("signal",alias);media.addProperty("day",stamp.toLocalDate().toString());media.addProperty("timeline_version","capture-file:"+id);
        JsonObject event=new JsonObject();event.addProperty("protocolVersion",1);event.addProperty("eventType","file.closed");
        event.addProperty("eventId","closed-"+id);event.addProperty("producer","pc1-output-observer");event.addProperty("hostId",hostId);event.add("media",media);return event;
    }

    private static String measuredKind(Path executable,Path file) throws Exception {
        Path output=Files.createTempFile("mpx-probe-",".json");
        try {
            Process p=new ProcessBuilder(executable.toString(),"-v","error","-show_entries","stream=codec_type","-of","json",file.toString())
                .redirectError(ProcessBuilder.Redirect.DISCARD).redirectOutput(output.toFile()).start();
            if (!p.waitFor(30,TimeUnit.SECONDS)) {p.destroyForcibly();throw new IOException("Media probe timeout");}
            if (p.exitValue()!=0 || Files.size(output)>65536) throw new IOException("Invalid media probe");
            JsonArray streams=read(output).getAsJsonArray("streams");boolean audio=false,video=false;
            for(JsonElement item:streams) {String type=item.getAsJsonObject().get("codec_type").getAsString();audio|="audio".equals(type);video|="video".equals(type);}
            if (!audio && !video) throw new IOException("No media stream");return video?"video_part":"audio_part";
        } finally { Files.deleteIfExists(output); }
    }

    private static JsonObject read(Path path) throws IOException {return JSON.fromJson(new String(Files.readAllBytes(path),StandardCharsets.UTF_8),JsonObject.class);}
    private static void atomic(Path path,JsonObject body) throws IOException {
        Path temporary=path.resolveSibling(path.getFileName()+".tmp");Files.write(temporary,JSON.toJson(body).getBytes(StandardCharsets.UTF_8));
        try {Files.move(temporary,path,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
        catch(AtomicMoveNotSupportedException ignored) {Files.move(temporary,path,StandardCopyOption.REPLACE_EXISTING);}
    }
    private void drainQuietly() {try {drainOnce();} catch(Exception ignored) { }}
    @Override public void close() {
        executor.shutdownNow();
        try {spoolLock.release();} catch(IOException ignored) { }
        try {lockChannel.close();} catch(IOException ignored) { }
    }
}
