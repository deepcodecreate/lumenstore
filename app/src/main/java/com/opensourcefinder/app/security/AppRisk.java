package com.opensourcefinder.app.security;

import java.util.ArrayList;
import java.util.List;

import com.opensourcefinder.app.R;

public final class AppRisk {
    public static final int LOW = 0;
    public static final int MEDIUM = 1;
    public static final int HIGH = 2;
    public static final int CRITICAL = 3;

    public static final class Reason {
        public final int weight;
        public final int resId;
        public final Object[] args;

        Reason(int weight, int resId, Object[] args) {
            this.weight = weight;
            this.resId = resId;
            this.args = args == null ? new Object[0] : args;
        }
    }

    public final String packageName;
    public final String label;
    public final String versionName;
    public final String sourceDir;
    public final boolean trustedSource;
    public final List<Reason> reasons = new ArrayList<>();
    public String sha256;
    public VirusTotalClient.Verdict virusTotal;
    private int score;

    AppRisk(String packageName, String label, String versionName, String sourceDir, boolean trustedSource) {
        this.packageName = packageName;
        this.label = label;
        this.versionName = versionName;
        this.sourceDir = sourceDir;
        this.trustedSource = trustedSource;
    }

    void add(int weight, int resId, Object... args) {
        reasons.add(new Reason(weight, resId, args));
        score = Math.min(100, score + weight);
    }

    public int score() {
        return score;
    }

    public int level() {
        if (score >= 60) return CRITICAL;
        if (score >= 35) return HIGH;
        if (score >= 15) return MEDIUM;
        return LOW;
    }

    public void applyVerdict(VirusTotalClient.Verdict verdict) {
        virusTotal = verdict;
        if (verdict == null || verdict.status != VirusTotalClient.STATUS_OK) return;
        String suffix = verdict.label == null || verdict.label.isEmpty() ? "" : " (" + verdict.label + ")";
        if (verdict.malicious >= 5) {
            add(70, R.string.sec_r_vt_bad, verdict.malicious, verdict.total, suffix);
        } else if (verdict.malicious >= 2) {
            add(40, R.string.sec_r_vt_bad, verdict.malicious, verdict.total, suffix);
        } else if (verdict.malicious == 1) {
            add(15, R.string.sec_r_vt_bad, verdict.malicious, verdict.total, suffix);
        } else if (verdict.suspicious >= 2) {
            add(10, R.string.sec_r_vt_susp, verdict.suspicious);
        }
    }
}
