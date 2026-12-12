package com.opensourcefinder.app.scanner;

import android.content.Context;
import android.util.JsonReader;
import android.util.JsonToken;

import com.opensourcefinder.app.network.HttpClients;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

public final class IzzyStats {
    private static final String URL = "https://dlstats.izzyondroid.org/iod-stats-collector/stats/basic/yearly/rolling.json";
    private static final String CACHE_NAME = "izzy_yearly_downloads.json";
    private static final long TTL_MS = 12L * 60L * 60L * 1000L;
    private static final long MAX_BYTES = 32L * 1024L * 1024L;
    private static final Object LOCK = new Object();

    private IzzyStats() {}

    public static long lookup(Context context, String packageName) {
        if (packageName == null || packageName.isEmpty()) return -1L;
        File cache = new File(context.getCacheDir(), CACHE_NAME);
        synchronized (LOCK) {
            boolean fresh = cache.isFile() && cache.length() > 0
                    && System.currentTimeMillis() - cache.lastModified() < TTL_MS;
            if (!fresh) download(cache);
            if (!cache.isFile() || cache.length() == 0) return -1L;
            return find(cache, packageName);
        }
    }

    private static void download(File cache) {
        File temp = new File(cache.getParentFile(), CACHE_NAME + ".tmp");
        Request request = new Request.Builder().url(URL).header("accept", "application/json").build();
        try (Response response = HttpClients.shared().newCall(request).execute()) {
            ResponseBody body = response.body();
            if (!response.isSuccessful() || body == null) return;
            long written = 0;
            try (InputStream in = body.byteStream(); OutputStream out = new FileOutputStream(temp)) {
                byte[] buffer = new byte[32 * 1024];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    written += read;
                    if (written > MAX_BYTES) throw new IOException("stats too large");
                    out.write(buffer, 0, read);
                }
            }
            if (written > 0 && temp.renameTo(cache)) return;
        } catch (IOException ignored) {
        }
        if (temp.exists()) temp.delete();
    }

    private static long find(File file, String packageName) {
        try (JsonReader reader = new JsonReader(new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            reader.beginObject();
            while (reader.hasNext()) {
                String name = reader.nextName();
                if (!name.equals(packageName)) {
                    reader.skipValue();
                    continue;
                }
                JsonToken token = reader.peek();
                if (token == JsonToken.NUMBER) return (long) reader.nextDouble();
                if (token == JsonToken.BEGIN_OBJECT) {
                    long sum = 0L;
                    reader.beginObject();
                    while (reader.hasNext()) {
                        reader.nextName();
                        if (reader.peek() == JsonToken.NUMBER) sum += (long) reader.nextDouble();
                        else reader.skipValue();
                    }
                    reader.endObject();
                    return sum;
                }
                return -1L;
            }
        } catch (IOException | IllegalStateException | NumberFormatException e) {
            return -1L;
        }
        return -1L;
    }
}
