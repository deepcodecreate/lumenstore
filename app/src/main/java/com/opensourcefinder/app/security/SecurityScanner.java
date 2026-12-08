package com.opensourcefinder.app.security;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import com.opensourcefinder.app.R;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class SecurityScanner {
    public static final int STAGE_DEVICE = 0;
    public static final int STAGE_APPS = 1;
    public static final int STAGE_ONLINE = 2;
    public static final int STAGE_FEED = 3;
    public static final int STAGE_EXPLOITS = 4;

    private static final long CACHE_MS = 10L * 60L * 1000L;

    private static volatile Result last;

    public static final class Result {
        public final List<SecurityFinding> findings;
        public final List<AppRisk> threats;
        public final int scanned;
        public final long time;

        Result(List<SecurityFinding> findings, List<AppRisk> threats, int scanned, long time) {
            this.findings = findings;
            this.threats = threats;
            this.scanned = scanned;
            this.time = time;
        }

        public int deviceIssues() {
            int count = 0;
            for (SecurityFinding finding : findings) {
                if (isThreatFinding(finding)) continue;
                if (finding.level >= SecurityFinding.WARN) count++;
            }
            return count;
        }

        public int threatCount() {
            return threats.size();
        }

        public int score() {
            double penalty = 0;
            for (SecurityFinding finding : findings) {
                if (isThreatFinding(finding)) continue;
                if (finding.level == SecurityFinding.DANGER) penalty += 15;
                else if (finding.level == SecurityFinding.WARN) penalty += 6;
            }
            double threatPenalty = 0;
            for (AppRisk app : threats) {
                int level = app.level();
                if (level == AppRisk.CRITICAL) threatPenalty += 25;
                else if (level == AppRisk.HIGH) threatPenalty += 15;
                else threatPenalty += 8;
            }
            penalty += Math.min(70, threatPenalty);
            return (int) Math.max(0, Math.min(100, Math.round(100 - penalty)));
        }
    }

    private static boolean isThreatFinding(SecurityFinding finding) {
        return finding.titleRes == R.string.sec_f_malware_title || finding.titleRes == R.string.sec_f_stalk_title;
    }

    public interface Listener {
        void onProgress(int percent, int stage, String detail);

        void onFinished(Result result);

        void onFailed();
    }

    private static final class Candidate {
        final String packageName;
        final String label;
        final String versionName;
        final String md5;
        final String certificate;

        Candidate(String packageName, String label, String versionName, String md5, String certificate) {
            this.packageName = packageName;
            this.label = label;
            this.versionName = versionName;
            this.md5 = md5;
            this.certificate = certificate;
        }
    }

    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private volatile boolean cancelled;
    private volatile boolean running;

    public SecurityScanner(Context context) {
        this.context = context.getApplicationContext();
    }

    public static Result lastFresh() {
        Result result = last;
        if (result == null) return null;
        return System.currentTimeMillis() - result.time <= CACHE_MS ? result : null;
    }

    public boolean isRunning() {
        return running;
    }

    public void cancel() {
        cancelled = true;
        executor.shutdownNow();
    }

    public void start(Listener listener) {
        if (running) return;
        running = true;
        executor.execute(() -> {
            try {
                Result result = scan(listener);
                if (result != null) last = result;
                main.post(() -> {
                    running = false;
                    if (!cancelled && result != null) listener.onFinished(result);
                });
            } catch (Exception e) {
                main.post(() -> {
                    running = false;
                    if (!cancelled) listener.onFailed();
                });
            }
        });
    }

    private void progress(Listener listener, int percent, int stage, String detail) {
        if (cancelled) return;
        main.post(() -> {
            if (!cancelled) listener.onProgress(percent, stage, detail);
        });
    }

    @SuppressWarnings("deprecation")
    private Result scan(Listener listener) {
        progress(listener, 2, STAGE_DEVICE, null);
        List<SecurityFinding> findings = new ArrayList<>(DeviceChecker.run(context));
        if (cancelled) return null;

        PackageManager pm = context.getPackageManager();
        List<PackageInfo> targets = new ArrayList<>();
        for (PackageInfo info : pm.getInstalledPackages(0)) {
            ApplicationInfo app = info.applicationInfo;
            if (app == null) continue;
            if ((app.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0) continue;
            targets.add(info);
        }

        int signingFlag = Build.VERSION.SDK_INT >= 28 ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
        List<Candidate> candidates = new ArrayList<>();
        int total = targets.size();
        for (int i = 0; i < total; i++) {
            if (cancelled) return null;
            PackageInfo info = targets.get(i);
            String label = pm.getApplicationLabel(info.applicationInfo).toString();
            String md5 = digest(info.applicationInfo.sourceDir, "MD5");
            String certificate = null;
            try {
                certificate = certificateSha1(pm.getPackageInfo(info.packageName, signingFlag));
            } catch (Exception ignored) {
            }
            candidates.add(new Candidate(info.packageName, label, info.versionName, md5, certificate));
            progress(listener, 8 + (int) (52f * (i + 1) / Math.max(1, total)), STAGE_APPS, label);
        }
        if (cancelled) return null;

        Map<String, AppRisk> threats = new LinkedHashMap<>();

        progress(listener, 64, STAGE_ONLINE, null);
        List<String> hashes = new ArrayList<>();
        Map<String, List<Candidate>> byHash = new HashMap<>();
        for (Candidate candidate : candidates) {
            if (candidate.md5 == null) continue;
            List<Candidate> list = byHash.get(candidate.md5);
            if (list == null) {
                list = new ArrayList<>();
                byHash.put(candidate.md5, list);
                hashes.add(candidate.md5);
            }
            list.add(candidate);
        }
        MalwareHashClient.Outcome outcome = MalwareHashClient.lookup(hashes);
        if (cancelled) return null;
        int malwareHits = 0;
        if (outcome.ok) {
            for (Map.Entry<String, Integer> hit : outcome.hits.entrySet()) {
                List<Candidate> list = byHash.get(hit.getKey());
                if (list == null) continue;
                int percent = hit.getValue();
                for (Candidate candidate : list) {
                    AppRisk risk = threat(threats, candidate);
                    if (percent > 0) {
                        risk.addEvidence(percent >= 50 ? 90 : percent >= 25 ? 70 : 45, R.string.sec_e_cymru, percent);
                    } else {
                        risk.addEvidence(70, R.string.sec_e_cymru_listed);
                    }
                    malwareHits++;
                }
            }
        }
        if (!outcome.ok) {
            findings.add(new SecurityFinding(SecurityFinding.INFO, R.string.sec_f_malware_title,
                    R.string.sec_f_malware_offline, null));
        } else if (malwareHits > 0) {
            findings.add(new SecurityFinding(SecurityFinding.DANGER, R.string.sec_f_malware_title,
                    R.string.sec_f_malware_danger, null, malwareHits));
        } else {
            findings.add(new SecurityFinding(SecurityFinding.OK, R.string.sec_f_malware_title,
                    R.string.sec_f_malware_ok, null, hashes.size()));
        }

        progress(listener, 78, STAGE_FEED, null);
        StalkerwareFeed feed = StalkerwareFeed.load(context);
        if (cancelled) return null;
        if (feed == null) {
            findings.add(new SecurityFinding(SecurityFinding.INFO, R.string.sec_f_stalk_title,
                    R.string.sec_f_stalk_offline, null));
        } else {
            int stalkHits = 0;
            for (Candidate candidate : candidates) {
                String byCert = candidate.certificate == null ? null : feed.certificates.get(candidate.certificate);
                String byPackage = feed.packages.get(candidate.packageName);
                if (byCert == null && byPackage == null) continue;
                AppRisk risk = threat(threats, candidate);
                if (byCert != null) risk.addEvidence(95, R.string.sec_e_stalk_cert, byCert);
                if (byPackage != null) risk.addEvidence(80, R.string.sec_e_stalk_package, byPackage);
                stalkHits++;
            }
            if (stalkHits > 0) {
                findings.add(new SecurityFinding(SecurityFinding.DANGER, R.string.sec_f_stalk_title,
                        R.string.sec_f_stalk_danger, null, stalkHits));
            } else {
                findings.add(new SecurityFinding(SecurityFinding.OK, R.string.sec_f_stalk_title,
                        R.string.sec_f_stalk_ok, null, feed.families));
            }
        }

        progress(listener, 90, STAGE_EXPLOITS, null);
        findings.add(exploitedFinding());
        if (cancelled) return null;

        Collections.sort(findings, (a, b) -> Integer.compare(b.level, a.level));
        List<AppRisk> ordered = new ArrayList<>(threats.values());
        Collections.sort(ordered, (a, b) -> Integer.compare(b.score(), a.score()));
        return new Result(findings, ordered, total, System.currentTimeMillis());
    }

    private static AppRisk threat(Map<String, AppRisk> threats, Candidate candidate) {
        AppRisk risk = threats.get(candidate.packageName);
        if (risk == null) {
            risk = new AppRisk(candidate.packageName, candidate.label, candidate.versionName);
            threats.put(candidate.packageName, risk);
        }
        return risk;
    }

    private SecurityFinding exploitedFinding() {
        long patch = DeviceChecker.patchMillis();
        if (patch < 0) {
            return new SecurityFinding(SecurityFinding.INFO, R.string.sec_f_kev_title, R.string.sec_f_kev_offline, null);
        }
        KevClient.Result kev = KevClient.query(patch);
        if (!kev.ok) {
            return new SecurityFinding(SecurityFinding.INFO, R.string.sec_f_kev_title, R.string.sec_f_kev_offline, null);
        }
        if (kev.count == 0) {
            return new SecurityFinding(SecurityFinding.OK, R.string.sec_f_kev_title, R.string.sec_f_kev_ok, null);
        }
        StringBuilder ids = new StringBuilder();
        for (int i = 0; i < kev.latest.size(); i++) {
            if (i > 0) ids.append(", ");
            ids.append(kev.latest.get(i));
        }
        return new SecurityFinding(SecurityFinding.WARN, R.string.sec_f_kev_title, R.string.sec_f_kev_warn,
                Settings.ACTION_DEVICE_INFO_SETTINGS, kev.count, ids.toString());
    }

    @SuppressWarnings("deprecation")
    private static String certificateSha1(PackageInfo info) throws NoSuchAlgorithmException {
        Signature[] signatures;
        if (Build.VERSION.SDK_INT >= 28) {
            signatures = info.signingInfo == null ? null : info.signingInfo.getApkContentsSigners();
        } else {
            signatures = info.signatures;
        }
        if (signatures == null || signatures.length == 0) return null;
        MessageDigest digest = MessageDigest.getInstance("SHA-1");
        return hex(digest.digest(signatures[0].toByteArray())).toUpperCase(java.util.Locale.ROOT);
    }

    private static String digest(String path, String algorithm) {
        if (path == null) return null;
        try (InputStream in = new FileInputStream(new File(path))) {
            MessageDigest digest = MessageDigest.getInstance(algorithm);
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) > 0) digest.update(buffer, 0, read);
            return hex(digest.digest());
        } catch (IOException | NoSuchAlgorithmException e) {
            return null;
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder out = new StringBuilder();
        for (byte b : bytes) out.append(String.format("%02x", b));
        return out.toString();
    }
}
