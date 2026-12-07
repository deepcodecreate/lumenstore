package com.opensourcefinder.app.security;

import android.content.Context;
import android.content.SharedPreferences;

public final class SecurityStore {
    private static final String PREFS = "security_shield";
    private static final String KEY_VT = "vt_api_key";
    private static final String VT_PREFIX = "vt_";
    private static final long VT_TTL_MS = 7L * 24L * 60L * 60L * 1000L;

    private SecurityStore() {}

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static String getVirusTotalKey(Context context) {
        return prefs(context).getString(KEY_VT, "");
    }

    public static boolean hasVirusTotalKey(Context context) {
        return !getVirusTotalKey(context).isEmpty();
    }

    public static void setVirusTotalKey(Context context, String key) {
        prefs(context).edit().putString(KEY_VT, key == null ? "" : key.trim()).apply();
    }

    static VirusTotalClient.Verdict getCachedVerdict(Context context, String sha256) {
        String raw = prefs(context).getString(VT_PREFIX + sha256, null);
        if (raw == null) return null;
        String[] parts = raw.split("\\|", -1);
        if (parts.length < 6) return null;
        try {
            int status = Integer.parseInt(parts[0]);
            long time = Long.parseLong(parts[5]);
            if (System.currentTimeMillis() - time > VT_TTL_MS) return null;
            return new VirusTotalClient.Verdict(status, Integer.parseInt(parts[1]), Integer.parseInt(parts[2]),
                    Integer.parseInt(parts[3]), parts[4].isEmpty() ? null : parts[4]);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static void putCachedVerdict(Context context, String sha256, VirusTotalClient.Verdict verdict) {
        if (verdict.status != VirusTotalClient.STATUS_OK && verdict.status != VirusTotalClient.STATUS_NOT_FOUND) return;
        String label = verdict.label == null ? "" : verdict.label.replace("|", " ");
        String raw = verdict.status + "|" + verdict.malicious + "|" + verdict.suspicious + "|" + verdict.total
                + "|" + label + "|" + System.currentTimeMillis();
        prefs(context).edit().putString(VT_PREFIX + sha256, raw).apply();
    }
}
