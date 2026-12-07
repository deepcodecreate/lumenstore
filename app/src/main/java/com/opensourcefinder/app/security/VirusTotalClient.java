package com.opensourcefinder.app.security;

import com.opensourcefinder.app.network.HttpClients;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;

import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

public final class VirusTotalClient {
    public static final int STATUS_OK = 0;
    public static final int STATUS_NOT_FOUND = 1;
    public static final int STATUS_RATE_LIMITED = 2;
    public static final int STATUS_BAD_KEY = 3;
    public static final int STATUS_ERROR = 4;

    public static final class Verdict {
        public final int status;
        public final int malicious;
        public final int suspicious;
        public final int total;
        public final String label;

        public Verdict(int status, int malicious, int suspicious, int total, String label) {
            this.status = status;
            this.malicious = malicious;
            this.suspicious = suspicious;
            this.total = total;
            this.label = label;
        }
    }

    private VirusTotalClient() {}

    public static Verdict lookup(String apiKey, String sha256) {
        Request request = new Request.Builder()
                .url("https://www.virustotal.com/api/v3/files/" + sha256)
                .header("x-apikey", apiKey)
                .header("accept", "application/json")
                .build();
        try (Response response = HttpClients.shared().newCall(request).execute()) {
            int code = response.code();
            if (code == 404) return new Verdict(STATUS_NOT_FOUND, 0, 0, 0, null);
            if (code == 429) return new Verdict(STATUS_RATE_LIMITED, 0, 0, 0, null);
            if (code == 401 || code == 403) return new Verdict(STATUS_BAD_KEY, 0, 0, 0, null);
            ResponseBody body = response.body();
            if (!response.isSuccessful() || body == null) return new Verdict(STATUS_ERROR, 0, 0, 0, null);
            JSONObject attributes = new JSONObject(body.string()).getJSONObject("data").getJSONObject("attributes");
            JSONObject stats = attributes.getJSONObject("last_analysis_stats");
            int malicious = stats.optInt("malicious");
            int suspicious = stats.optInt("suspicious");
            int total = malicious + suspicious + stats.optInt("undetected") + stats.optInt("harmless");
            String label = null;
            JSONObject classification = attributes.optJSONObject("popular_threat_classification");
            if (classification != null) label = classification.optString("suggested_threat_label", null);
            return new Verdict(STATUS_OK, malicious, suspicious, total, label);
        } catch (IOException | JSONException e) {
            return new Verdict(STATUS_ERROR, 0, 0, 0, null);
        }
    }
}
