package com.opensourcefinder.app.download;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import com.opensourcefinder.app.R;
import com.opensourcefinder.app.ui.TablerIconRes;

public class DownloadService extends Service {

    private static final String CHANNEL = "download_service";
    private static final int ID = 0x4C53;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private PowerManager.WakeLock wakeLock;
    private WifiManager.WifiLock wifiLock;
    private int lastStartId;

    private final Runnable watch = new Runnable() {
        @Override public void run() {
            if (DownloadTracker.get().hasActive()) handler.postDelayed(this, 2000L);
            else stopSelf(lastStartId);
        }
    };

    static void ensureRunning(Context context) {
        try {
            ContextCompat.startForegroundService(context, new Intent(context, DownloadService.class));
        } catch (Exception ignored) {}
    }

    @Override public void onCreate() {
        super.onCreate();
        PowerManager power = (PowerManager) getSystemService(Context.POWER_SERVICE);
        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "lumenstore:download");
        wakeLock.setReferenceCounted(false);
        WifiManager wifi = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        if (wifi != null) {
            wifiLock = wifi.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "lumenstore:download");
            wifiLock.setReferenceCounted(false);
        }
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        lastStartId = startId;
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            } else {
                startForeground(ID, notification());
            }
        } catch (Exception e) {
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        wakeLock.acquire(6 * 60 * 60 * 1000L);
        if (wifiLock != null) wifiLock.acquire();
        if (intent == null) DownloadTracker.get().resumeInterrupted(this);
        handler.removeCallbacks(watch);
        handler.postDelayed(watch, 2000L);
        return START_STICKY;
    }

    private Notification notification() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager manager = getSystemService(NotificationManager.class);
            manager.createNotificationChannel(new NotificationChannel(
                    CHANNEL, getString(R.string.downloads_title), NotificationManager.IMPORTANCE_LOW));
        }
        return new NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(TablerIconRes.get(this, "ic_download"))
                .setContentTitle(getString(R.string.downloads_running))
                .setOngoing(true)
                .setSilent(true)
                .build();
    }

    @Override public void onDestroy() {
        handler.removeCallbacks(watch);
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        if (wifiLock != null && wifiLock.isHeld()) wifiLock.release();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }
}
