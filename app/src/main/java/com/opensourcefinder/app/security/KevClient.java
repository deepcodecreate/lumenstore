package com.opensourcefinder.app.security;

import com.opensourcefinder.app.network.HttpClients;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

public final class KevClient {
    private static final String URL = "https://www.cisa.gov/sites/default/files/feeds/known_exploited_vulnerabilities.json";
    private static final long GRACE_MS = 60L * 24L * 60L * 60L * 1000L;

    public static final class Result {
        public final boolean ok;
        public final int count;
        public final List<String> latest;

        Result(boolean ok, int count, List<String> latest) {
            this.ok = ok;
            this.count = count;
            this.latest = latest;
        }
    }

    private static final class Entry {
        final String cve;
        final long added;

        Entry(String cve, long added) {
            this.cve = cve;
            this.added = added;
        }
    }

    private KevClient() {}

    public static Result query(long patchMillis) {
        OkHttpClient client = HttpClients.shared().newBuilder()
                .readTimeout(25, TimeUnit.SECONDS)
                .connectTimeout(12, TimeUnit.SECONDS)
                .build();
        Request request = new Request.Builder().url(URL).header("accept", "application/json").build();
        try (Response response = client.newCall(request).execute()) {
            ResponseBody body = response.body();
            if (!response.isSuccessful() || body == null) return new Result(false, 0, new ArrayList<>());
            JSONArray array = new JSONObject(body.string()).getJSONArray("vulnerabilities");
            SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
            format.setTimeZone(TimeZone.getTimeZone("UTC"));
            long cutoff = patchMillis + GRACE_MS;
            List<Entry> matches = new ArrayList<>();
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.optJSONObject(i);
                if (item == null) continue;
                String text = (item.optString("vendorProject") + " " + item.optString("product")).toLowerCase(Locale.ROOT);
                if (!isMobile(text)) continue;
                Date added;
                try {
                    added = format.parse(item.optString("dateAdded"));
                } catch (ParseException e) {
                    continue;
                }
                if (added == null || added.getTime() < cutoff) continue;
                matches.add(new Entry(item.optString("cveID"), added.getTime()));
            }
            Collections.sort(matches, (a, b) -> Long.compare(b.added, a.added));
            List<String> latest = new ArrayList<>();
            for (int i = 0; i < matches.size() && i < 3; i++) latest.add(matches.get(i).cve);
            return new Result(true, matches.size(), latest);
        } catch (IOException | JSONException e) {
            return new Result(false, 0, new ArrayList<>());
        }
    }

    private static boolean isMobile(String text) {
        return text.contains("android") || text.contains("pixel") || text.contains("qualcomm")
                || text.contains("mali") || text.contains("mediatek") || text.contains("samsung mobile");
    }
}
