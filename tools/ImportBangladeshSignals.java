import com.github.luischavez.videodownloader.Context;
import com.github.luischavez.videodownloader.app.configuration.StreamConfiguration;
import com.github.luischavez.videodownloader.configuration.*;
import com.github.luischavez.videodownloader.configuration.validation.*;
import com.google.gson.*;
import java.io.*;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.util.*;

/** Offline-only import: validate/register through ConfigurationManager, append new BINs only. */
public class ImportBangladeshSignals {
    static class Manager extends BaseConfigurationManager {
        Manager(Context context){super(context);}
        @Override protected boolean doWork(){return false;}
        @Override protected Validation newValidationInstance(Class<? extends Validation> type) {
            try {return type.getDeclaredConstructor().newInstance();}
            catch(NoSuchMethodException e){try{return type.getConstructor(Context.class).newInstance(getWrappedContext());}catch(Exception nested){throw new IllegalStateException(nested);}}
            catch(Exception e){throw new IllegalStateException(e);}
        }
    }
    static byte[] serialize(Object o) throws Exception {
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try(ObjectOutputStream out=new ObjectOutputStream(bytes)){out.writeObject(o);}return bytes.toByteArray();
    }
    static Object read(byte[] bytes) throws Exception {
        try(ObjectInputStream in=new ObjectInputStream(new ByteArrayInputStream(bytes))){return in.readObject();}
    }
    public static void main(String[] args) throws Exception {
        Path root=Paths.get(args[0]).toRealPath();
        Path manifest=Paths.get(args[1]).toRealPath();
        boolean execute=args.length>2 && args[2].equals("execute");
        final Manager[] holder=new Manager[1];
        com.github.luischavez.videodownloader.system.System system=(com.github.luischavez.videodownloader.system.System)Proxy.newProxyInstance(ImportBangladeshSignals.class.getClassLoader(),new Class<?>[]{com.github.luischavez.videodownloader.system.System.class},(p,m,a)->m.getName().equals("getManager")?holder[0]:null);
        Context context=(Context)Proxy.newProxyInstance(ImportBangladeshSignals.class.getClassLoader(),new Class<?>[]{Context.class},(p,m,a)->m.getName().equals("getSystem")?system:null);
        holder[0]=new Manager(context);Manager manager=holder[0];
        Map<Path,byte[]> originals=new LinkedHashMap<>();Set<Long> ids=new HashSet<>();
        try(DirectoryStream<Path> files=Files.newDirectoryStream(root,"*.bin")) {
            for(Path file:files){byte[] bytes=Files.readAllBytes(file);originals.put(file,bytes);Object object=read(bytes);if(object instanceof Configuration){Configuration c=(Configuration)object;if(!ids.add(c.uid()))throw new IOException("Duplicate UID");manager.add(c,true);}}
        }
        JsonArray entries=new JsonParser().parse(new String(Files.readAllBytes(manifest),StandardCharsets.UTF_8)).getAsJsonArray();
        if(entries.size()!=20)throw new IOException("Expected 20 verified entries");
        List<StreamConfiguration> additions=new ArrayList<>();
        for(JsonElement element:entries) {
            JsonObject item=element.getAsJsonObject();String alias=item.get("alias").getAsString(),url=item.get("url").getAsString();
            StreamConfiguration existing=manager.list(StreamConfiguration.class).stream().filter(c->alias.equals(c.getAlias())||url.equals(c.getUrl())).findFirst().orElse(null);
            if(existing!=null){if(!alias.equals(existing.getAlias())||!url.equals(existing.getUrl())||!"Bangladesh".equals(existing.getCountry()))throw new IOException("Alias/URL conflict: "+alias);continue;}
            StreamConfiguration c=new StreamConfiguration();if(!ids.add(c.uid()))throw new IOException("UID collision");
            c.setAlias(alias);c.setUrl(url);c.setCountry("Bangladesh");c.setType(item.has("type")?item.get("type").getAsString():"Audio Opus");c.setPreferredQuality(item.has("quality")?item.get("quality").getAsInt():144);
            c.setDestinationPath("D:\\Servidor\\Signals\\Bangladesh");c.setBaseFileName(alias);c.setTimeZoneId(ZoneId.of("Asia/Dhaka").getId());
            c.setDailySplit(true);c.setDailySplitAt(LocalTime.MIDNIGHT);c.setDailyPause(false);c.setDailyPauseAt(LocalTime.MIDNIGHT);c.setDailyResumeAt(LocalTime.of(5,0));
            c.setScheduleWhenAvailable(true);c.setEnabled(true);c.setConcatenate(false);c.setSub(false);c.setLanguage("Bengali");
            ValidationResults validation=manager.validate(c);
            if(validation.fails()){for(ValidationResult v:validation)if(!v.isSuccess())System.err.println(v.getMessage());throw new IOException("Validation failed: "+alias);}
            manager.add(c,true);additions.add(c);
            System.out.println("ADD "+alias+" uid="+c.uid());
        }
        System.out.println("PLAN additions="+additions.size()+" existingFiles="+originals.size());
        if(!execute)return;
        if(additions.isEmpty())return;
        Path backup=root.getParent().resolve("configuration-backups").resolve("before-bangladesh-"+System.currentTimeMillis());Files.createDirectories(backup);
        for(Path file:originals.keySet())Files.write(backup.resolve(file.getFileName()),originals.get(file),StandardOpenOption.CREATE_NEW);
        for(Path file:originals.keySet())if(!Arrays.equals(originals.get(file),Files.readAllBytes(file)))throw new IOException("Concurrent change");
        for(StreamConfiguration c:additions) {
            Path file=root.resolve("config_streamconfiguration_"+c.uid()+".bin");
            byte[] bytes=serialize(c);StreamConfiguration check=(StreamConfiguration)read(bytes);
            if(!check.isEnabled()||!c.getType().equals(check.getType())||check.getPreferredQuality()!=c.getPreferredQuality()||!check.getDestinationPath().equals(c.getDestinationPath()))throw new IOException("Serialization check failed");
            Files.write(file,bytes,StandardOpenOption.CREATE_NEW);
        }
        for(Path file:originals.keySet())if(!Arrays.equals(originals.get(file),Files.readAllBytes(file)))throw new IOException("Existing configuration modified");
        System.out.println("VERIFIED additions="+additions.size()+" old files unchanged; BACKUP="+backup);
    }
}
