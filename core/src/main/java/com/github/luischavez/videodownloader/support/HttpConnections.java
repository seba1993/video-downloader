package com.github.luischavez.videodownloader.support;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

public final class HttpConnections {
    private HttpConnections() { }

    public static int connectTimeoutMillis() { return timeout("downloader.http.connectTimeoutMillis", 10000); }
    public static int readTimeoutMillis() { return timeout("downloader.http.readTimeoutMillis", 15000); }

    private static int timeout(String name, int fallback) {
        int value = Integer.getInteger(name, fallback);
        return value > 0 && value <= 120000 ? value : fallback;
    }

    public static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setConnectTimeout(connectTimeoutMillis());
        connection.setReadTimeout(readTimeoutMillis());
        return connection;
    }

    public static void close(HttpURLConnection connection) {
        if (connection == null) return;
        try {
            InputStream error = connection.getErrorStream();
            if (error != null) error.close();
        } catch (IOException ignored) {
        } finally {
            connection.disconnect();
        }
    }
}
