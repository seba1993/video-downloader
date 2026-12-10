import com.github.luischavez.videodownloader.Context;
import com.github.luischavez.videodownloader.manager.support.PluggableSupportManager;
import com.github.luischavez.videodownloader.support.Support;
import java.io.File;
import java.lang.reflect.*;
public class BangladeshPluginSmokeTest {
    public static void main(String[] args) throws Exception {
        File root=new File(args[0]);
        Context context=(Context)Proxy.newProxyInstance(BangladeshPluginSmokeTest.class.getClassLoader(),new Class<?>[]{Context.class},(p,m,a)->{
            if(m.getName().equals("getWorkingDir"))return root.getAbsolutePath();
            if(m.getName().equals("buildPath")){File file=null;for(String part:(String[])a[0])if(part!=null&&!part.isEmpty())file=file==null?new File(part):new File(file,part);return file==null?"":file.getPath();}
            return null;
        });
        PluggableSupportManager manager=new PluggableSupportManager(context);
        Method tick=PluggableSupportManager.class.getDeclaredMethod("doWork");tick.setAccessible(true);tick.invoke(manager);
        for(String url:new String[]{"https://www.satv.tv/live/","http://jago.fm/","https://radiodinraat.fm/","https://radiotodaybd.fm/"}) {
            Support support=manager.get(url);
            if(support==null||!support.getClass().getName().equals("BangladeshSupport"))throw new AssertionError("Bangladesh plugin not selected: "+url);
        }
        for(String url:new String[]{"https://www.youtube.com/@example/streams","https://radiocut.fm/radiostation/radio10/","https://www.cbsnews.com/live/","https://www.nbcnews.com/watch"})if(manager.get(url)==null)throw new AssertionError("Existing support disappeared: "+url);
        System.out.println("BangladeshPluginSmokeTest PASS: complete plugin folder loads; old supports still available");
    }
}
