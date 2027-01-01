package com.opensourcefinder.app;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Build;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.File;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public final class CrashLog {
    private CrashLog() {}

    private static File file(Context context) {
        return new File(context.getFilesDir(), "last_crash.txt");
    }

    static void install(Context context) {
        final Context app = context.getApplicationContext();
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            try (PrintWriter out = new PrintWriter(file(app), "UTF-8")) {
                out.println(BuildConfig.VERSION_NAME + " | " + Build.MODEL + " | API " + Build.VERSION.SDK_INT);
                out.println(thread.getName());
                error.printStackTrace(out);
            } catch (Throwable ignored) {}
            if (previous != null) previous.uncaughtException(thread, error);
        });
    }

    static void showIfPresent(Activity activity) {
        File log = file(activity);
        if (!log.exists()) return;
        try {
            String text = new String(Files.readAllBytes(log.toPath()), StandardCharsets.UTF_8);
            log.delete();
            new MaterialAlertDialogBuilder(activity)
                    .setTitle(R.string.crash_title)
                    .setMessage(text.length() > 3000 ? text.substring(0, 3000) : text)
                    .setNegativeButton(R.string.cancel, null)
                    .setPositiveButton(R.string.crash_copy, (dialog, which) -> {
                        ClipboardManager clipboard = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
                        clipboard.setPrimaryClip(ClipData.newPlainText("crash", text));
                    })
                    .show();
        } catch (Exception ignored) {}
    }
}
