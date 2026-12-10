package com.github.luischavez.videodownloader.app.task;

import com.github.luischavez.videodownloader.Context;
import com.github.luischavez.videodownloader.manager.support.PluggableSupportManager;
import com.github.luischavez.videodownloader.support.*;
import java.io.File;
import java.lang.reflect.*;
import java.util.Map;

public class ReliabilityJarSmokeTest {
    public static void main(String[] args) throws Exception {
        File root = new File(args[0]);
        Context context = (Context)Proxy.newProxyInstance(ReliabilityJarSmokeTest.class.getClassLoader(), new Class<?>[]{Context.class}, (p,m,a) -> {
            if (m.getName().equals("getWorkingDir")) return root.getAbsolutePath();
            if (m.getName().equals("buildPath")) {
                File path = null;
                for (String part : (String[])a[0]) if (part != null && !part.isEmpty()) path = path == null ? new File(part) : new File(path, part);
                return path == null ? "" : path.getPath();
            }
            return null;
        });
        PluggableSupportManager manager = new PluggableSupportManager(context);
        Method tick = PluggableSupportManager.class.getDeclaredMethod("doWork"); tick.setAccessible(true); tick.invoke(manager);
        Support support = manager.get("https://abc.com/watch-live/synthetic");
        if (support == null || !support.getClass().getName().equals("GenericSupport")) throw new AssertionError("Generic plugin not loaded");
        Class<?> base = support.getClass();
        while (base != null && !base.getName().equals(BaseSupport.class.getName())) base = base.getSuperclass();
        if (base != BaseSupport.class) throw new AssertionError("plugin shadowed patched BaseSupport");
        Field http = base.getDeclaredField("httpClient"); http.setAccessible(true);
        Object client = http.get(support);
        Method config = client.getClass().getMethod("getConfig"); config.setAccessible(true);
        org.apache.http.client.config.RequestConfig options = (org.apache.http.client.config.RequestConfig)config.invoke(client);
        if (options.getConnectTimeout() != 10000 || options.getSocketTimeout() != 15000) throw new AssertionError("plugin timeouts not active");
        for (String url : new String[]{"https://www.youtube.com/@example/streams", "https://radiocut.fm/radiostation/radio10/", "https://www.cbsnews.com/live/", "https://www.nbcnews.com/watch"}) {
            if (manager.get(url) == null) throw new AssertionError("support disappeared: " + url);
        }
        java.lang.System.out.println("ReliabilityJarSmokeTest passed: JCL plugins, parent-class identity, patched HTTP, YouTube/RadioCut/CBS/NBC available");
    }
}
