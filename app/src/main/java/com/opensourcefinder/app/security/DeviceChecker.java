package com.opensourcefinder.app.security;

import android.app.KeyguardManager;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.provider.Settings;

import androidx.core.app.NotificationManagerCompat;

import com.opensourcefinder.app.R;

import java.io.File;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;

public final class DeviceChecker {
    private static final String[] ROOT_PATHS = {
            "/system/bin/su", "/system/xbin/su", "/sbin/su", "/su/bin/su", "/system/sbin/su",
            "/vendor/bin/su", "/system/app/Superuser.apk", "/data/adb/magisk", "/data/adb/ksu"
    };
    private static final String[] ROOT_PACKAGES = {
            "com.topjohnwu.magisk", "eu.chainfire.supersu", "com.noshufou.android.su",
            "com.koushikdutta.superuser", "me.weishu.kernelsu", "com.rifsxd.ksunext"
    };
    private static final long DAY_MS = 24L * 60L * 60L * 1000L;

    private DeviceChecker() {}

    public static long patchMillis() {
        String patch = Build.VERSION.SECURITY_PATCH;
        if (patch == null || patch.isEmpty()) return -1L;
        try {
            SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
            format.setTimeZone(TimeZone.getTimeZone("UTC"));
            Date date = format.parse(patch);
            return date == null ? -1L : date.getTime();
        } catch (ParseException e) {
            return -1L;
        }
    }

    public static List<SecurityFinding> run(Context context) {
        List<SecurityFinding> out = new ArrayList<>();
        out.add(patchLevel());
        out.add(androidVersion());
        out.add(screenLock(context));
        out.add(debugging(context));
        out.add(root(context));
        out.add(accessibility(context));
        out.add(deviceAdmins(context));
        out.add(notificationAccess(context));
        SecurityFinding verification = appVerification(context);
        if (verification != null) out.add(verification);
        SecurityFinding dns = privateDns(context);
        if (dns != null) out.add(dns);
        return out;
    }

    public static Set<String> accessibilityPackages(Context context) {
        Set<String> packages = new HashSet<>();
        String enabled = Settings.Secure.getString(context.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (enabled == null || enabled.isEmpty()) return packages;
        for (String item : enabled.split(":")) {
            ComponentName component = ComponentName.unflattenFromString(item);
            if (component != null) packages.add(component.getPackageName());
        }
        return packages;
    }

    public static Set<String> adminPackages(Context context) {
        Set<String> packages = new HashSet<>();
        DevicePolicyManager manager = (DevicePolicyManager) context.getSystemService(Context.DEVICE_POLICY_SERVICE);
        if (manager == null) return packages;
        List<ComponentName> admins = manager.getActiveAdmins();
        if (admins == null) return packages;
        for (ComponentName admin : admins) packages.add(admin.getPackageName());
        return packages;
    }

    public static Set<String> listenerPackages(Context context) {
        Set<String> packages = NotificationManagerCompat.getEnabledListenerPackages(context);
        return packages == null ? new HashSet<>() : packages;
    }

    private static SecurityFinding patchLevel() {
        long patch = patchMillis();
        if (patch < 0) {
            return new SecurityFinding(SecurityFinding.INFO, R.string.sec_f_patch_title, R.string.sec_f_patch_unknown,
                    Settings.ACTION_DEVICE_INFO_SETTINGS);
        }
        long age = System.currentTimeMillis() - patch;
        int months = (int) Math.max(0, age / (30L * DAY_MS));
        String label = Build.VERSION.SECURITY_PATCH;
        if (age <= 120L * DAY_MS) {
            return new SecurityFinding(SecurityFinding.OK, R.string.sec_f_patch_title, R.string.sec_f_patch_ok, null, label);
        }
        if (age <= 240L * DAY_MS) {
            return new SecurityFinding(SecurityFinding.WARN, R.string.sec_f_patch_title, R.string.sec_f_patch_warn,
                    Settings.ACTION_DEVICE_INFO_SETTINGS, label, months);
        }
        return new SecurityFinding(SecurityFinding.DANGER, R.string.sec_f_patch_title, R.string.sec_f_patch_danger,
                Settings.ACTION_DEVICE_INFO_SETTINGS, label, months);
    }

    private static SecurityFinding androidVersion() {
        int api = Build.VERSION.SDK_INT;
        String release = Build.VERSION.RELEASE;
        if (api >= 33) {
            return new SecurityFinding(SecurityFinding.OK, R.string.sec_f_os_title, R.string.sec_f_os_ok, null, release, api);
        }
        if (api >= 30) {
            return new SecurityFinding(SecurityFinding.WARN, R.string.sec_f_os_title, R.string.sec_f_os_warn, null, release, api);
        }
        return new SecurityFinding(SecurityFinding.DANGER, R.string.sec_f_os_title, R.string.sec_f_os_danger, null, release, api);
    }

    private static SecurityFinding screenLock(Context context) {
        KeyguardManager manager = (KeyguardManager) context.getSystemService(Context.KEYGUARD_SERVICE);
        boolean secure = manager != null && manager.isDeviceSecure();
        if (secure) {
            return new SecurityFinding(SecurityFinding.OK, R.string.sec_f_lock_title, R.string.sec_f_lock_ok, null);
        }
        return new SecurityFinding(SecurityFinding.DANGER, R.string.sec_f_lock_title, R.string.sec_f_lock_danger,
                Settings.ACTION_SECURITY_SETTINGS);
    }

    private static int globalInt(Context context, String name, int fallback) {
        try {
            return Settings.Global.getInt(context.getContentResolver(), name, fallback);
        } catch (Exception e) {
            return fallback;
        }
    }

    private static SecurityFinding debugging(Context context) {
        boolean adb = globalInt(context, Settings.Global.ADB_ENABLED, 0) == 1;
        boolean wireless = globalInt(context, "adb_wifi_enabled", 0) == 1;
        boolean developer = globalInt(context, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1;
        if (adb || wireless) {
            return new SecurityFinding(SecurityFinding.WARN, R.string.sec_f_adb_title, R.string.sec_f_adb_warn,
                    Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS);
        }
        if (developer) {
            return new SecurityFinding(SecurityFinding.INFO, R.string.sec_f_adb_title, R.string.sec_f_dev_info,
                    Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS);
        }
        return new SecurityFinding(SecurityFinding.OK, R.string.sec_f_adb_title, R.string.sec_f_adb_ok, null);
    }

    private static SecurityFinding root(Context context) {
        List<String> found = new ArrayList<>();
        String tags = Build.TAGS;
        if (tags != null && tags.contains("test-keys")) found.add("test-keys");
        for (String path : ROOT_PATHS) {
            File file = new File(path);
            if (file.exists()) {
                found.add(file.getName());
                break;
            }
        }
        PackageManager pm = context.getPackageManager();
        for (String pkg : ROOT_PACKAGES) {
            try {
                pm.getPackageInfo(pkg, 0);
                found.add(pkg.substring(pkg.lastIndexOf('.') + 1));
                break;
            } catch (PackageManager.NameNotFoundException ignored) {
            }
        }
        if (found.isEmpty()) {
            return new SecurityFinding(SecurityFinding.OK, R.string.sec_f_root_title, R.string.sec_f_root_ok, null);
        }
        return new SecurityFinding(SecurityFinding.WARN, R.string.sec_f_root_title, R.string.sec_f_root_warn, null,
                join(found));
    }

    private static SecurityFinding accessibility(Context context) {
        List<String> names = userAppLabels(context, accessibilityPackages(context));
        if (names.isEmpty()) {
            return new SecurityFinding(SecurityFinding.OK, R.string.sec_f_a11y_title, R.string.sec_f_a11y_ok, null);
        }
        return new SecurityFinding(SecurityFinding.WARN, R.string.sec_f_a11y_title, R.string.sec_f_a11y_warn,
                Settings.ACTION_ACCESSIBILITY_SETTINGS, join(names));
    }

    private static SecurityFinding deviceAdmins(Context context) {
        List<String> names = userAppLabels(context, adminPackages(context));
        if (names.isEmpty()) {
            return new SecurityFinding(SecurityFinding.OK, R.string.sec_f_admin_title, R.string.sec_f_admin_ok, null);
        }
        return new SecurityFinding(SecurityFinding.WARN, R.string.sec_f_admin_title, R.string.sec_f_admin_warn,
                Settings.ACTION_SECURITY_SETTINGS, join(names));
    }

    private static SecurityFinding notificationAccess(Context context) {
        List<String> names = userAppLabels(context, listenerPackages(context));
        if (names.isEmpty()) {
            return new SecurityFinding(SecurityFinding.OK, R.string.sec_f_notif_title, R.string.sec_f_notif_ok, null);
        }
        return new SecurityFinding(SecurityFinding.INFO, R.string.sec_f_notif_title, R.string.sec_f_notif_info,
                "android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS", join(names));
    }

    private static SecurityFinding appVerification(Context context) {
        int value = globalInt(context, "package_verifier_enable", -1);
        if (value == -1) return null;
        if (value == 1) {
            return new SecurityFinding(SecurityFinding.OK, R.string.sec_f_verify_title, R.string.sec_f_verify_ok, null);
        }
        return new SecurityFinding(SecurityFinding.WARN, R.string.sec_f_verify_title, R.string.sec_f_verify_warn,
                Settings.ACTION_SECURITY_SETTINGS);
    }

    private static SecurityFinding privateDns(Context context) {
        String mode;
        try {
            mode = Settings.Global.getString(context.getContentResolver(), "private_dns_mode");
        } catch (Exception e) {
            return null;
        }
        if (mode == null) return null;
        if ("off".equals(mode)) {
            return new SecurityFinding(SecurityFinding.INFO, R.string.sec_f_dns_title, R.string.sec_f_dns_info,
                    Settings.ACTION_WIRELESS_SETTINGS);
        }
        return new SecurityFinding(SecurityFinding.OK, R.string.sec_f_dns_title, R.string.sec_f_dns_ok, null);
    }

    private static List<String> userAppLabels(Context context, Set<String> packages) {
        List<String> names = new ArrayList<>();
        PackageManager pm = context.getPackageManager();
        for (String pkg : packages) {
            try {
                ApplicationInfo info = pm.getApplicationInfo(pkg, 0);
                boolean preinstalled = (info.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0;
                if (!preinstalled) names.add(pm.getApplicationLabel(info).toString());
            } catch (PackageManager.NameNotFoundException ignored) {
            }
        }
        return names;
    }

    private static String join(List<String> items) {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) builder.append(", ");
            builder.append(items.get(i));
        }
        return builder.toString();
    }
}
