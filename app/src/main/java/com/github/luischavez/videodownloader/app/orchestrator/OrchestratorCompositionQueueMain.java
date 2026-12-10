package com.github.luischavez.videodownloader.app.orchestrator;

import com.google.gson.*;
import mpx.integration.OrchestratorClient;
import java.io.*;
import java.nio.channels.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

/** PC1 worker for queued composition requests; independent of capture GUI/PIDs. */
public final class OrchestratorCompositionQueueMain {
    private static final Gson JSON=new Gson();
    public static void main(String[] args) throws Exception {
        if(args.length!=1)throw new IOException("Configuration file required");
        Path config=Paths.get(args[0]).toAbsolutePath();Properties p=new Properties();
        try(InputStream input=Files.newInputStream(config)){p.load(input);}
        if(!Boolean.parseBoolean(p.getProperty("allowPlanExecution","false")))throw new IOException("Plan execution disabled");
        Path credentials=Paths.get(p.getProperty("credentialFile"));if(!credentials.isAbsolute())credentials=config.getParent().resolve(credentials);
        String token=JSON.fromJson(new String(Files.readAllBytes(credentials),StandardCharsets.UTF_8),JsonObject.class).get("token").getAsString();
        OrchestratorClient client=new OrchestratorClient(p.getProperty("endpoint"),token);
        Path spool=Paths.get(p.getProperty("spoolDirectory","orchestrator-outbox"));if(!spool.isAbsolute())spool=config.getParent().resolve(spool);Files.createDirectories(spool);
        Path ffmpeg=config.getParent().resolve("tools").resolve(System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win")?"ffmpeg.exe":"ffmpeg");
        String workerId=p.getProperty("compositionWorkerId","pc1-downloader-compositions"),hostId=p.getProperty("hostId","PC1");
        try(FileChannel channel=FileChannel.open(spool.resolve("queue-worker.lock"),StandardOpenOption.CREATE,StandardOpenOption.WRITE)) {
            FileLock lock=channel.tryLock();if(lock==null)throw new IOException("Queue worker already running");
            try {
                while(true) {
                    try {
                        JsonObject ask=new JsonObject();ask.addProperty("workerId",workerId);
                        JsonElement value=JSON.fromJson(client.claimWork(JSON.toJson(ask)),JsonObject.class).get("result");
                        if(value!=null && !value.isJsonNull())runJob(client,value.getAsJsonObject(),spool,ffmpeg,hostId);
                    } catch(Exception error) {System.err.println("Queue temporarily unavailable: "+error.getClass().getSimpleName());}
                    Thread.sleep(5000);
                }
            } finally {lock.release();}
        }
    }

    private static void runJob(OrchestratorClient client,JsonObject job,Path spool,Path ffmpeg,String hostId) throws Exception {
        String id=job.get("id").getAsString();JsonObject lease=new JsonObject();lease.addProperty("leaseToken",job.get("lease_token").getAsString());
        AtomicLong lastRenew=new AtomicLong(System.nanoTime());
        ScheduledExecutorService renewer=Executors.newSingleThreadScheduledExecutor(r->{Thread t=new Thread(r,"CompositionLease");t.setDaemon(true);return t;});
        renewer.scheduleWithFixedDelay(()->{try{client.renewWork(id,JSON.toJson(lease));lastRenew.set(System.nanoTime());}catch(IOException ignored){}},25,25,TimeUnit.SECONDS);
        JsonObject finish=lease.deepCopy();
        try {
            System.out.println("Executing request "+id);
            OrchestratorCompositionMain.execute(client,job.get("plan_id").getAsString(),Paths.get(job.get("output_path").getAsString()),spool,ffmpeg,hostId,600,
                ()->System.nanoTime()-lastRenew.get()<TimeUnit.SECONDS.toNanos(90));
            finish.addProperty("success",true);
        } catch(Exception error) {finish.addProperty("success",false);finish.addProperty("errorCode","EXECUTION_FAILED");}
        finally {renewer.shutdownNow();}
        client.finishWork(id,JSON.toJson(finish));
        System.out.println("Finished request "+id);
    }
}
