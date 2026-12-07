package com.opensourcefinder.app.security;

import android.Manifest;
import android.app.AppOpsManager;
import android.app.usage.NetworkStats;
import android.app.usage.NetworkStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.TrafficStats;
import android.net.Uri;
import android.os.Build;
import android.os.Process;
import android.os.SystemClock;
import android.provider.Settings;

import com.opensourcefinder.app.R;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class NetUsageMonitor {
    private static final double SMOOTHING = 0.6;
    private static final double FLOOR_BPS = 64;
    private static final int MAX_ROWS = 80;

    public static final class Row {
        public final int uid;
        public final String packageName;
        public final String label;
        public final long rxBps;
        public final long txBps;
        public final long todayBytes;

        Row(int uid, String packageName, String label, long rxBps, long txBps, long todayBytes) {
            this.uid = uid;
            this.packageName = packageName;
            this.label = label;
            this.rxBps = rxBps;
            this.txBps = txBps;
            this.todayBytes = todayBytes;
        }

        public boolean sameAs(Row other) {
            return rxBps == other.rxBps && txBps == other.txBps && todayBytes == other.todayBytes;
        }
    }

    public static final class Snapshot {
        public final long rxBps;
        public final long txBps;
        public final long todayRx;
        public final long todayTx;
        public final boolean perApp;
        public final List<Row> rows;

        Snapshot(long rxBps, long txBps, long todayRx, long todayTx, boolean perApp, List<Row> rows) {
            this.rxBps = rxBps;
            this.txBps = txBps;
            this.todayRx = todayRx;
            this.todayTx = todayTx;
            this.perApp = perApp;
            this.rows = rows;
        }
    }

    private final Context context;
    private final PackageManager pm;
    private final NetworkStatsManager stats;
    private final Map<Integer, long[]> previous = new HashMap<>();
    private final Map<Integer, double[]> smooth = new HashMap<>();
    private final Map<Integer, String[]> names = new HashMap<>();
    private long lastTotalRx = -1;
    private long lastTotalTx = -1;
    private long lastTime;

    public NetUsageMonitor(Context context) {
        this.context = context.getApplicationContext();
        this.pm = this.context.getPackageManager();
        this.stats = (NetworkStatsManager) this.context.getSystemService(Context.NETWORK_STATS_SERVICE);
    }

    public static boolean hasUsageAccess(Context context) {
        AppOpsManager ops = (AppOpsManager) context.getSystemService(Context.APP_OPS_SERVICE);
        if (ops == null) return false;
        int mode = legacyCheck(ops, context);
        if (mode == AppOpsManager.MODE_DEFAULT) {
            return context.checkCallingOrSelfPermission(Manifest.permission.PACKAGE_USAGE_STATS)
                    == PackageManager.PERMISSION_GRANTED;
        }
        return mode == AppOpsManager.MODE_ALLOWED;
    }

    @SuppressWarnings("deprecation")
    private static int legacyCheck(AppOpsManager ops, Context context) {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                return ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.getPackageName());
            }
            return ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.getPackageName());
        } catch (Exception e) {
            return AppOpsManager.MODE_ERRORED;
        }
    }

    public static Intent usageAccessIntent(Context context) {
        Intent intent = new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS);
        if (Build.VERSION.SDK_INT >= 29) intent.setData(Uri.parse("package:" + context.getPackageName()));
        return intent;
    }

    public synchronized void reset() {
        previous.clear();
        smooth.clear();
        lastTotalRx = -1;
        lastTotalTx = -1;
        lastTime = 0;
    }

    public synchronized Snapshot sample() {
        long now = SystemClock.elapsedRealtime();
        long rx = TrafficStats.getTotalRxBytes();
        long tx = TrafficStats.getTotalTxBytes();
        double dt = lastTime == 0 ? 0 : (now - lastTime) / 1000.0;
        long rxBps = 0;
        long txBps = 0;
        if (dt > 0.2 && lastTotalRx >= 0 && rx >= lastTotalRx && tx >= lastTotalTx
                && rx != TrafficStats.UNSUPPORTED && tx != TrafficStats.UNSUPPORTED) {
            rxBps = (long) ((rx - lastTotalRx) / dt);
            txBps = (long) ((tx - lastTotalTx) / dt);
        }
        lastTotalRx = rx;
        lastTotalTx = tx;
        lastTime = now;

        if (stats == null || !hasUsageAccess(context)) {
            return new Snapshot(rxBps, txBps, 0, 0, false, new ArrayList<>());
        }

        long start = startOfToday();
        long end = System.currentTimeMillis();
        Map<Integer, long[]> current = new HashMap<>();
        collect(ConnectivityManager.TYPE_WIFI, start, end, current);
        collect(ConnectivityManager.TYPE_MOBILE, start, end, current);

        List<Row> rows = new ArrayList<>();
        long todayRx = 0;
        long todayTx = 0;
        for (Map.Entry<Integer, long[]> entry : current.entrySet()) {
            int uid = entry.getKey();
            long[] now2 = entry.getValue();
            todayRx += now2[0];
            todayTx += now2[1];
            double[] speed = smooth.get(uid);
            if (speed == null) {
                speed = new double[2];
                smooth.put(uid, speed);
            }
            long[] before = previous.get(uid);
            if (before != null && dt > 0.2) {
                double instantRx = Math.max(0, now2[0] - before[0]) / dt;
                double instantTx = Math.max(0, now2[1] - before[1]) / dt;
                speed[0] = speed[0] * (1 - SMOOTHING) + instantRx * SMOOTHING;
                speed[1] = speed[1] * (1 - SMOOTHING) + instantTx * SMOOTHING;
                if (speed[0] < FLOOR_BPS) speed[0] = 0;
                if (speed[1] < FLOOR_BPS) speed[1] = 0;
            }
            long total = now2[0] + now2[1];
            if (total <= 0 && speed[0] == 0 && speed[1] == 0) continue;
            String[] name = resolve(uid);
            rows.add(new Row(uid, name[0], name[1], (long) speed[0], (long) speed[1], total));
        }
        previous.clear();
        previous.putAll(current);
        if (rows.size() > MAX_ROWS) {
            rows.sort((a, b) -> Long.compare(b.todayBytes, a.todayBytes));
            rows = new ArrayList<>(rows.subList(0, MAX_ROWS));
        }
        return new Snapshot(rxBps, txBps, todayRx, todayTx, true, rows);
    }

    private void collect(int type, long start, long end, Map<Integer, long[]> out) {
        NetworkStats result = null;
        try {
            result = stats.querySummary(type, null, start, end);
            NetworkStats.Bucket bucket = new NetworkStats.Bucket();
            while (result.hasNextBucket()) {
                result.getNextBucket(bucket);
                int uid = bucket.getUid();
                long[] sum = out.get(uid);
                if (sum == null) {
                    sum = new long[2];
                    out.put(uid, sum);
                }
                sum[0] += bucket.getRxBytes();
                sum[1] += bucket.getTxBytes();
            }
        } catch (Exception ignored) {
        } finally {
            if (result != null) result.close();
        }
    }

    private String[] resolve(int uid) {
        String[] cached = names.get(uid);
        if (cached != null) return cached;
        String pkg = null;
        String label;
        if (uid == NetworkStats.Bucket.UID_REMOVED) {
            label = context.getString(R.string.net_removed);
        } else if (uid == NetworkStats.Bucket.UID_TETHERING) {
            label = context.getString(R.string.net_tethering);
        } else if (uid == Process.SYSTEM_UID) {
            label = context.getString(R.string.net_system);
        } else {
            String[] packages = pm.getPackagesForUid(uid);
            if (packages != null && packages.length > 0) {
                pkg = packages[0];
                try {
                    ApplicationInfo info = pm.getApplicationInfo(pkg, 0);
                    label = pm.getApplicationLabel(info).toString();
                } catch (PackageManager.NameNotFoundException e) {
                    label = pkg;
                }
            } else {
                label = context.getString(R.string.net_uid, uid);
            }
        }
        String[] value = {pkg, label};
        names.put(uid, value);
        return value;
    }

    private static long startOfToday() {
        Calendar calendar = Calendar.getInstance();
        calendar.set(Calendar.HOUR_OF_DAY, 0);
        calendar.set(Calendar.MINUTE, 0);
        calendar.set(Calendar.SECOND, 0);
        calendar.set(Calendar.MILLISECOND, 0);
        return calendar.getTimeInMillis();
    }
}
