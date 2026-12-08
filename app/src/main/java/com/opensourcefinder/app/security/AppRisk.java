package com.opensourcefinder.app.security;

import java.util.ArrayList;
import java.util.List;

public final class AppRisk {
    public static final int MEDIUM = 1;
    public static final int HIGH = 2;
    public static final int CRITICAL = 3;

    public static final class Reason {
        public final int resId;
        public final Object[] args;

        Reason(int resId, Object[] args) {
            this.resId = resId;
            this.args = args == null ? new Object[0] : args;
        }
    }

    public final String packageName;
    public final String label;
    public final String versionName;
    public final List<Reason> reasons = new ArrayList<>();
    public int summaryRes;
    public Object[] summaryArgs = new Object[0];
    private int score;

    AppRisk(String packageName, String label, String versionName) {
        this.packageName = packageName;
        this.label = label;
        this.versionName = versionName;
    }

    void addEvidence(int evidenceScore, int resId, Object... args) {
        reasons.add(new Reason(resId, args));
        if (evidenceScore > score) {
            score = evidenceScore;
            summaryRes = resId;
            summaryArgs = args == null ? new Object[0] : args;
        }
    }

    public int score() {
        return score;
    }

    public int level() {
        if (score >= 80) return CRITICAL;
        if (score >= 60) return HIGH;
        return MEDIUM;
    }
}
