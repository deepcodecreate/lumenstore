package com.opensourcefinder.app.security;

import android.content.Context;

import com.opensourcefinder.app.network.HttpClients;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

public final class StalkerwareFeed {
    private static final String URL = "https://raw.githubusercontent.com/AssoEchap/stalkerware-indicators/master/ioc.yaml";
    private static final String CACHE_NAME = "stalkerware_ioc.yaml";
    private static final long TTL_MS = 24L * 60L * 60L * 1000L;

    public final Map<String, String> packages = new HashMap<>();
    public final Map<String, String> certificates = new HashMap<>();
    public int families;

    private StalkerwareFeed() {}

    public static StalkerwareFeed load(Context context) {
        File cache = new File(context.getCacheDir(), CACHE_NAME);
        String text = null;
        boolean fresh = cache.exists() && System.currentTimeMillis() - cache.lastModified() < TTL_MS;
        if (!fresh) {
            text = download();
            if (text != null) write(cache, text);
        }
        if (text == null && cache.exists()) text = read(cache);
        if (text == null) return null;
        StalkerwareFeed feed = new StalkerwareFeed();
        feed.parse(text);
        if (feed.packages.isEmpty() && feed.certificates.isEmpty()) return null;
        return feed;
    }

    private static String download() {
        Request request = new Request.Builder().url(URL).build();
        try (Response response = HttpClients.shared().newCall(request).execute()) {
            ResponseBody body = response.body();
            if (!response.isSuccessful() || body == null) return null;
            return body.string();
        } catch (IOException e) {
            return null;
        }
    }

    private static void write(File file, String text) {
        try (OutputStream out = new FileOutputStream(file)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        } catch (IOException ignored) {
        }
    }

    private static String read(File file) {
        try (InputStream in = new FileInputStream(file)) {
            java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
            byte[] chunk = new byte[16 * 1024];
            int read;
            while ((read = in.read(chunk)) > 0) buffer.write(chunk, 0, read);
            return new String(buffer.toByteArray(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }

    private void parse(String text) {
        String name = null;
        String section = null;
        for (String raw : text.split("\n")) {
            String line = raw.replace("\r", "");
            if (line.startsWith("- name")) {
                int colon = line.indexOf(':');
                if (colon < 0) continue;
                name = clean(line.substring(colon + 1));
                section = null;
                families++;
            } else if (line.startsWith("  - ")) {
                String value = clean(line.substring(4));
                if (name == null || value.isEmpty()) continue;
                if ("packages".equals(section)) packages.put(value, name);
                else if ("certificates".equals(section)) certificates.put(value.toUpperCase(Locale.ROOT), name);
            } else if (line.startsWith("  ") && line.trim().endsWith(":")) {
                section = line.trim().substring(0, line.trim().length() - 1);
            } else if (line.startsWith("  ")) {
                section = null;
            }
        }
    }

    private static String clean(String value) {
        String trimmed = value.trim();
        if (trimmed.length() >= 2 && (trimmed.startsWith("\"") && trimmed.endsWith("\"")
                || trimmed.startsWith("'") && trimmed.endsWith("'"))) {
            return trimmed.substring(1, trimmed.length() - 1);
        }
        return trimmed;
    }
}
