package com.opensourcefinder.app.scanner;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Looper;

import com.opensourcefinder.app.network.HttpClients;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

public final class MirrorRepos {
    public static final String BASE = "https://raw.githubusercontent.com/deepcodecreate/lumenrepo/main/";
    public static final int AVAILABLE = 1;
    public static final int MISSING = 2;
    public static final int UNREACHABLE = 3;

    private static final String FDROID_KEY = "fdroid_main";
    private static final String IZZY_KEY = "izzysoft";
    private static final String PREFS = "mirror_probe";
    private static final long AVAILABLE_TTL_MS = 20L * 60L * 1000L;
    private static final long MISSING_TTL_MS = 3L * 60L * 1000L;
    private static final long UNREACHABLE_TTL_MS = 60L * 1000L;
    private static final long MAX_AGE_MS = 14L * 24L * 60L * 60L * 1000L;
    private static final Object LOCK = new Object();

    private MirrorRepos() {}

    private static String directoryFor(String cacheKey) {
        if (FDROID_KEY.equals(cacheKey)) return "fdroid";
        if (IZZY_KEY.equals(cacheKey)) return "izzy";
        return null;
    }

    public static String mirrorUrl(String cacheKey) {
        String directory = directoryFor(cacheKey);
        return directory == null ? null : BASE + directory + "/index-v2.json";
    }

    public static boolean isMirrorUrl(String url) {
        return repoNameFor(url) != null;
    }

    public static String liteOf(String url) {
        if (url == null || !url.endsWith("/index-v2.json")) return url;
        return url.substring(0, url.length() - "/index-v2.json".length()) + "/index-lite-v2.json";
    }

    public static FdroidIndexManager.RepoDef forMatching(Context context, FdroidIndexManager.RepoDef repo) {
        if (context == null || repo == null || !isMirrorUrl(repo.indexUrl) || repo.indexUrl.endsWith("/index-lite-v2.json")) return repo;
        SharedPreferences prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!prefs.getBoolean(repo.cacheKey + "_lite", false)) return repo;
        return new FdroidIndexManager.RepoDef(repo.name, liteOf(repo.indexUrl), repo.cacheKey);
    }

    public static String repoNameFor(String url) {
        if (url == null) return null;
        int query = url.indexOf('?');
        String clean = query >= 0 ? url.substring(0, query) : url;
        if (clean.equals(BASE + "fdroid/index-v2.json") || clean.equals(BASE + "fdroid/index-lite-v2.json")) return "F-Droid";
        if (clean.equals(BASE + "izzy/index-v2.json") || clean.equals(BASE + "izzy/index-lite-v2.json")) return "IzzyOnDroid";
        return null;
    }

    public static FdroidIndexManager.RepoDef resolve(Context context, FdroidIndexManager.RepoDef official) {
        String mirror = mirrorUrl(official.cacheKey);
        if (mirror == null) return official;
        int status = status(context, official.cacheKey);
        FdroidIndexManager.RepoDef mirrored = new FdroidIndexManager.RepoDef(official.name, mirror, official.cacheKey);
        if (status == AVAILABLE) return mirrored;
        if (status == UNREACHABLE) {
            File local = FdroidIndexManager.indexFile(context, mirror);
            if (local.isFile() && local.length() > 0) return mirrored;
        }
        return official;
    }

    private static int status(Context context, String cacheKey) {
        SharedPreferences prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        int cached = prefs.getInt(cacheKey + "_s", 0);
        if (cached != 0 && now - prefs.getLong(cacheKey + "_t", 0L) < ttlFor(cached)) return cached;
        if (Looper.myLooper() == Looper.getMainLooper()) return cached == 0 ? MISSING : cached;
        synchronized (LOCK) {
            int again = prefs.getInt(cacheKey + "_s", 0);
            if (again != 0 && System.currentTimeMillis() - prefs.getLong(cacheKey + "_t", 0L) < ttlFor(again)) return again;
            int probed = probe(cacheKey, prefs);
            prefs.edit().putInt(cacheKey + "_s", probed).putLong(cacheKey + "_t", System.currentTimeMillis()).apply();
            return probed;
        }
    }

    private static long ttlFor(int status) {
        if (status == AVAILABLE) return AVAILABLE_TTL_MS;
        if (status == MISSING) return MISSING_TTL_MS;
        return UNREACHABLE_TTL_MS;
    }

    private static int probe(String cacheKey, SharedPreferences prefs) {
        String directory = directoryFor(cacheKey);
        if (directory == null) return MISSING;
        HttpURLConnection connection = null;
        try {
            String url = BASE + directory + "/state.json?cb=" + (System.currentTimeMillis() / 60000L);
            connection = HttpClients.open(new URL(url));
            connection.setConnectTimeout(6000);
            connection.setReadTimeout(8000);
            connection.setUseCaches(false);
            connection.setRequestProperty("User-Agent", "OpenSourceFinder/1.0");
            int code = connection.getResponseCode();
            if (code >= 500) return UNREACHABLE;
            if (code != HttpURLConnection.HTTP_OK) return MISSING;
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (InputStream in = connection.getInputStream()) {
                byte[] buffer = new byte[1024];
                int read;
                while ((read = in.read(buffer)) != -1 && out.size() < 8192) out.write(buffer, 0, read);
            }
            JSONObject state = new JSONObject(out.toString("UTF-8"));
            if (state.optInt("packages", 0) < 50) return MISSING;
            prefs.edit().putBoolean(cacheKey + "_lite", state.optJSONObject("lite") != null).apply();
            long sourceTime = state.optLong("sourceTimestamp", 0L);
            if (sourceTime > 0L && System.currentTimeMillis() - sourceTime > MAX_AGE_MS) return MISSING;
            return AVAILABLE;
        } catch (JSONException e) {
            return MISSING;
        } catch (IOException e) {
            return UNREACHABLE;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }
}
