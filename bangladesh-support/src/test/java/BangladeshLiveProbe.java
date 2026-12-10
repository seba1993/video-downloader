import com.github.luischavez.videodownloader.support.*;
import java.util.*;
import java.nio.file.*;
import java.util.concurrent.TimeUnit;
public class BangladeshLiveProbe {
    public static void main(String[] args) throws Exception {
        BangladeshSupport support=new BangladeshSupport(BangladeshSupportTest.context());
        Path output=null;
        for(String arg:args)if(arg.startsWith("--record=")){output=Paths.get(arg.substring(9)).toAbsolutePath();Files.createDirectories(output);}
        for(String location:args) {
            if(location.startsWith("--record="))continue;
            try {
                List<Media> media=support.getMedia(location);media.sort(Comparable::compareTo);
                if(media.isEmpty())throw new IllegalStateException("No media");
                System.out.println("OK "+location+" variants="+media.size()+" selected="+media.get(0).getQuality());
                if(output!=null) {
                    String name=java.net.URI.create(location).getHost().replaceAll("[^a-zA-Z0-9]","-")+"-"+UUID.randomUUID();
                    FFMPEGTask task=(FFMPEGTask)support.generateTask(location,media.get(0),Map.of("base_file_name",name,"destination_path",output.toString(),"output_type","Audio Opus","max_duration_seconds",8));
                    ProcessBuilder builder=new ProcessBuilder("cmd.exe","/c",task.getCommand()).redirectErrorStream(true).redirectOutput(output.resolve(name+".log").toFile());
                    String tools=Paths.get("../nuevabranch/tools").toAbsolutePath().normalize().toString();
                    builder.environment().put("PATH",tools+java.io.File.pathSeparator+builder.environment().getOrDefault("PATH",""));
                    Process process=builder.start();
                    try {
                        if(!process.waitFor(60,TimeUnit.SECONDS))throw new IllegalStateException("Recording timeout");
                        if(process.exitValue()!=0)throw new IllegalStateException("Recording failed; inspect "+name+".log");
                    } finally {if(process.isAlive()){process.descendants().forEach(p->p.destroyForcibly());process.destroyForcibly();process.waitFor();}}
                    Path file=Paths.get(task.getFileName());
                    if(!Files.exists(file)||Files.size(file)==0)throw new IllegalStateException("Missing audio output");
                    Process probe=new ProcessBuilder(Paths.get(tools,"ffprobe.exe").toString(),"-v","error","-show_entries","format=duration:stream=codec_name,codec_type","-of","json",file.toString()).redirectOutput(output.resolve(name+".json").toFile()).start();
                    try {if(!probe.waitFor(15,TimeUnit.SECONDS)||probe.exitValue()!=0)throw new IllegalStateException("ffprobe failed");}
                    finally{if(probe.isAlive()){probe.destroyForcibly();probe.waitFor();}}
                    System.out.println("RECORDED "+file+" bytes="+Files.size(file));
                }
            } catch(Exception e) {
                System.err.println("FAIL "+location+" "+e.getClass().getSimpleName()+": "+String.valueOf(e.getMessage()).replaceAll("https?://\\S+","[URL]"));
                System.exit(1);
            }
        }
    }
}
