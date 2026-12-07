package com.opensourcefinder.app.security;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;

import com.opensourcefinder.app.R;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class SecurityScanner {
    public static final int STAGE_DEVICE = 0;
    public static final int STAGE_APPS = 1;
    public static final int STAGE_ONLINE = 2;

    private static final int VT_MAX_APPS = 25;
    private static final long VT_INTERVAL_MS = 15500L;
    private static final long CACHE_MS = 10L * 60L * 1000L;

    private static volatile Result last;

    public static final class Result {
        public final List<SecurityFinding> findings;
        public final List<AppRisk> apps;
        public final int scanned;
        public final long time;

        Result(List<SecurityFinding> findings, List<AppRisk> apps, int scanned, long time) {
            this.findings = findings;
            this.apps = apps;
            this.scanned = scanned;
            this.time = time;
        }

        public int deviceIssues() {
            int count = 0;
            for (SecurityFinding finding : findings) {
                if (finding.level >= SecurityFinding.WARN) count++;
            }
            return count;
        }

        public int riskyApps() {
            int count = 0;
            for (AppRisk app : apps) {
                if (app.level() >= AppRisk.MEDIUM) count++;
            }
            return count;
        }

        public int score() {
            double penalty = 0;
            for (SecurityFinding finding : findings) {
                if (finding.level == SecurityFinding.DANGER) penalty += 15;
                else if (finding.level == SecurityFinding.WARN) penalty += 6;
            }
            double appPenalty = 0;
            for (AppRisk app : apps) {
                int level = app.level();
                if (level == AppRisk.CRITICAL) appPenalty += 12;
                else if (level == AppRisk.HIGH) appPenalty += 5;
                else if (level == AppRisk.MEDIUM) appPenalty += 1.5;
            }
            penalty += Math.min(45, appPenalty);
            return (int) Math.max(0, Math.min(100, Math.round(100 - penalty)));
        }

        public void sortApps() {
            Collections.sort(apps, (a, b) -> Integer.compare(b.score(), a.score()));
        }
    }

    public interface Listener {
        void onProgress(int percent, int stage, String detail);

        void onFinished(Result result);

        void onFailed();
    }

    public interface VirusTotalListener {
        void onProgress(int done, int total);

        void onVerdict(AppRisk app, VirusTotalClient.Verdict verdict);

        void onFinished(int status);
    }

    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService scanExecutor = Executors.newSingleThreadExecutor();
    private final ExecutorService vtExecutor = Executors.newSingleThreadExecutor();
    private volatile boolean cancelled;
    private volatile boolean running;
    private volatile boolean vtRunning;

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

    public boolean isVirusTotalRunning() {
        return vtRunning;
    }

    public void cancel() {
        cancelled = true;
        scanExecutor.shutdownNow();
        vtExecutor.shutdownNow();
    }

    public void start(Listener listener) {
        if (running) return;
        running = true;
        scanExecutor.execute(() -> {
            try {
                Result result = scan(listener);
                if (result != null) {
                    last = result;
                    main.post(() -> {
                        running = false;
                        if (!cancelled) listener.onFinished(result);
                    });
                } else {
                    main.post(() -> running = false);
                }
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

        AppAnalyzer analyzer = new AppAnalyzer(context);
        List<AppRisk> apps = new ArrayList<>();
        int total = targets.size();
        for (int i = 0; i < total; i++) {
            if (cancelled) return null;
            PackageInfo info = targets.get(i);
            AppRisk risk = analyzer.analyze(info);
            if (risk != null) apps.add(risk);
            int percent = 8 + (int) (78f * (i + 1) / Math.max(1, total));
            progress(listener, percent, STAGE_APPS, risk != null ? risk.label : info.packageName);
        }
        if (cancelled) return null;

        progress(listener, 90, STAGE_ONLINE, null);
        findings.add(exploitedFinding());
        if (cancelled) return null;

        Collections.sort(findings, (a, b) -> Integer.compare(b.level, a.level));
        Result result = new Result(findings, apps, total, System.currentTimeMillis());
        result.sortApps();
        return result;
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
                android.provider.Settings.ACTION_DEVICE_INFO_SETTINGS, kev.count, ids.toString());
    }

    public void checkVirusTotal(Result result, VirusTotalListener listener) {
        String key = SecurityStore.getVirusTotalKey(context);
        if (key.isEmpty() || vtRunning || cancelled) return;
        List<AppRisk> candidates = new ArrayList<>();
        for (AppRisk app : result.apps) {
            if (!app.trustedSource || app.level() >= AppRisk.MEDIUM) candidates.add(app);
        }
        if (candidates.size() > VT_MAX_APPS) candidates = new ArrayList<>(candidates.subList(0, VT_MAX_APPS));
        final List<AppRisk> queue = candidates;
        if (queue.isEmpty()) return;
        vtRunning = true;
        vtExecutor.execute(() -> {
            int status = VirusTotalClient.STATUS_OK;
            int total = queue.size();
            boolean waited = false;
            try {
                for (int i = 0; i < total; i++) {
                    if (cancelled) return;
                    final int done = i;
                    main.post(() -> {
                        if (!cancelled) listener.onProgress(done, total);
                    });
                    AppRisk app = queue.get(i);
                    String hash = sha256(app.sourceDir);
                    if (hash == null) continue;
                    VirusTotalClient.Verdict verdict = SecurityStore.getCachedVerdict(context, hash);
                    if (verdict == null) {
                        if (waited) Thread.sleep(VT_INTERVAL_MS);
                        verdict = VirusTotalClient.lookup(key, hash);
                        waited = true;
                        if (verdict.status == VirusTotalClient.STATUS_RATE_LIMITED
                                || verdict.status == VirusTotalClient.STATUS_BAD_KEY) {
                            status = verdict.status;
                            break;
                        }
                        SecurityStore.putCachedVerdict(context, hash, verdict);
                    }
                    final VirusTotalClient.Verdict applied = verdict;
                    app.sha256 = hash;
                    main.post(() -> {
                        if (!cancelled) listener.onVerdict(app, applied);
                    });
                }
            } catch (InterruptedException e) {
                return;
            } finally {
                final int finalStatus = status;
                main.post(() -> {
                    vtRunning = false;
                    if (!cancelled) listener.onFinished(finalStatus);
                });
            }
        });
    }

    private static String sha256(String path) {
        if (path == null) return null;
        try (InputStream in = new FileInputStream(new File(path))) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) > 0) digest.update(buffer, 0, read);
            StringBuilder out = new StringBuilder();
            for (byte b : digest.digest()) out.append(String.format("%02x", b));
            return out.toString();
        } catch (IOException | NoSuchAlgorithmException e) {
            return null;
        }
    }
}
