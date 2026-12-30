package com.opensourcefinder.app.background;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;

import com.opensourcefinder.app.MainActivity;
import com.opensourcefinder.app.R;
import com.opensourcefinder.app.model.MatchedApp;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class UpdateNotifier {
    private static final String CHANNEL = "app_updates";
    private static final String PREFS = "update_notifier";
    private static final String KEY = "notified";

    private UpdateNotifier() {
    }

    static void notifyUpdates(Context context, List<MatchedApp> apps) {
        if (Build.VERSION.SDK_INT >= 33
                && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null || !manager.areNotificationsEnabled()) return;
        manager.createNotificationChannel(new NotificationChannel(CHANNEL,
                context.getString(R.string.update_channel_name), NotificationManager.IMPORTANCE_DEFAULT));

        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        Set<String> notified = prefs.getStringSet(KEY, new HashSet<>());
        Set<String> current = new HashSet<>();

        PendingIntent open = PendingIntent.getActivity(context, 0,
                new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        for (MatchedApp app : apps) {
            if (app == null || app.isNotInstalled() || !app.isUpdateAvailable()) continue;
            String id = app.getStoreKey() + "@" + app.getLatestVersionCode() + "@" + app.getLatestTag();
            current.add(id);
            if (notified.contains(id)) continue;
            String label = app.getAppLabel() != null ? app.getAppLabel() : app.getPackageName();
            Notification notification = new Notification.Builder(context, CHANNEL)
                    .setSmallIcon(android.R.drawable.stat_sys_download_done)
                    .setContentTitle(context.getString(R.string.update_available_title, label))
                    .setContentText(app.getLatestTag())
                    .setContentIntent(open)
                    .setAutoCancel(true)
                    .build();
            manager.notify(app.getStoreKey(), 1, notification);
        }
        prefs.edit().putStringSet(KEY, current).apply();
    }
}
