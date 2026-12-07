package com.opensourcefinder.app.security;

import android.app.AppOpsManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.content.pm.ServiceInfo;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.os.Build;

import com.opensourcefinder.app.R;

import java.io.ByteArrayInputStream;
import java.security.PublicKey;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

public final class AppAnalyzer {
    private static final Set<String> TRUSTED_INSTALLERS = new HashSet<>(Arrays.asList(
            "com.android.vending", "org.fdroid.fdroid", "org.fdroid.basic", "com.looker.droidify",
            "com.aurora.store", "com.amazon.venezia", "com.sec.android.app.samsungapps",
            "com.huawei.appmarket", "com.xiaomi.mipicks", "com.xiaomi.market", "com.heytap.market",
            "com.oppo.market", "com.vivo.appstore", "com.github.android"
    ));
    private static final Set<String> SMS_PERMISSIONS = new HashSet<>(Arrays.asList(
            "android.permission.READ_SMS", "android.permission.RECEIVE_SMS",
            "android.permission.SEND_SMS", "android.permission.RECEIVE_MMS"
    ));
    private static final Set<String> CALL_PERMISSIONS = new HashSet<>(Arrays.asList(
            "android.permission.READ_CALL_LOG", "android.permission.WRITE_CALL_LOG",
            "android.permission.PROCESS_OUTGOING_CALLS"
    ));
    private static final int FLAG_CLEARTEXT = 1 << 27;
    private static final long YEAR_MS = 365L * 24L * 60L * 60L * 1000L;

    private final Context context;
    private final PackageManager pm;
    private final AppOpsManager appOps;
    private final Set<String> accessibility;
    private final Set<String> admins;
    private final Set<String> listeners;
    private final Set<String> trusted = new HashSet<>(TRUSTED_INSTALLERS);

    public AppAnalyzer(Context context) {
        this.context = context.getApplicationContext();
        this.pm = this.context.getPackageManager();
        this.appOps = (AppOpsManager) this.context.getSystemService(Context.APP_OPS_SERVICE);
        this.accessibility = DeviceChecker.accessibilityPackages(this.context);
        this.admins = DeviceChecker.adminPackages(this.context);
        this.listeners = DeviceChecker.listenerPackages(this.context);
        trusted.add(this.context.getPackageName());
    }

    @SuppressWarnings("deprecation")
    private PackageInfo load(String packageName) {
        int signing = Build.VERSION.SDK_INT >= 28 ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
        int base = PackageManager.GET_PERMISSIONS | signing;
        try {
            return pm.getPackageInfo(packageName, base | PackageManager.GET_SERVICES | PackageManager.GET_PROVIDERS);
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        } catch (Exception e) {
            try {
                return pm.getPackageInfo(packageName, base);
            } catch (Exception ignored) {
                return null;
            }
        }
    }

    public AppRisk analyze(PackageInfo summary) {
        PackageInfo info = load(summary.packageName);
        if (info == null || info.applicationInfo == null) return null;
        ApplicationInfo app = info.applicationInfo;
        String pkg = info.packageName;
        String label = pm.getApplicationLabel(app).toString();
        String installer = installer(pkg);
        boolean fromStore = installer != null && trusted.contains(installer);
        AppRisk risk = new AppRisk(pkg, label, info.versionName, app.sourceDir, fromStore);

        Set<String> requested = new HashSet<>();
        Set<String> granted = new HashSet<>();
        if (info.requestedPermissions != null) {
            for (int i = 0; i < info.requestedPermissions.length; i++) {
                String name = info.requestedPermissions[i];
                requested.add(name);
                int flags = info.requestedPermissionsFlags != null && i < info.requestedPermissionsFlags.length
                        ? info.requestedPermissionsFlags[i] : 0;
                if ((flags & PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0) granted.add(name);
            }
        }

        if (accessibility.contains(pkg)) risk.add(25, R.string.sec_r_a11y);
        if (admins.contains(pkg)) risk.add(25, R.string.sec_r_admin);
        if (listeners.contains(pkg)) risk.add(15, R.string.sec_r_notif);
        if (requested.contains("android.permission.SYSTEM_ALERT_WINDOW")
                && opAllowed("android:system_alert_window", app.uid, pkg)) {
            risk.add(12, R.string.sec_r_overlay);
        }
        if (requested.contains("android.permission.REQUEST_INSTALL_PACKAGES")
                && opAllowed("android:request_install_packages", app.uid, pkg)) {
            risk.add(fromStore ? 3 : 8, R.string.sec_r_install);
        }
        if (requested.contains("android.permission.MANAGE_EXTERNAL_STORAGE")
                && opAllowed("android:manage_external_storage", app.uid, pkg)) {
            risk.add(5, R.string.sec_r_storage);
        }

        boolean sms = containsAny(granted, SMS_PERMISSIONS);
        if (sms) risk.add(12, R.string.sec_r_sms);
        if (containsAny(granted, CALL_PERMISSIONS)) risk.add(10, R.string.sec_r_calls);
        if (granted.contains("android.permission.RECORD_AUDIO")) risk.add(4, R.string.sec_r_mic);
        if (granted.contains("android.permission.CAMERA")) risk.add(2, R.string.sec_r_camera);
        if (granted.contains("android.permission.ACCESS_BACKGROUND_LOCATION")) risk.add(8, R.string.sec_r_bgloc);
        if (granted.contains("android.permission.READ_CONTACTS")) risk.add(4, R.string.sec_r_contacts);

        if ((app.flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0) risk.add(20, R.string.sec_r_debuggable);
        if ((app.flags & FLAG_CLEARTEXT) != 0 && app.targetSdkVersion >= 28) risk.add(6, R.string.sec_r_cleartext);
        int target = app.targetSdkVersion;
        if (target < 23) risk.add(16, R.string.sec_r_oldsdk, target);
        else if (target < 26) risk.add(12, R.string.sec_r_oldsdk, target);
        else if (target < 29) risk.add(8, R.string.sec_r_oldsdk, target);
        else if (target < 31) risk.add(4, R.string.sec_r_oldsdk, target);

        int providers = 0;
        if (info.providers != null) {
            for (ProviderInfo provider : info.providers) {
                if (provider.exported && provider.readPermission == null && provider.writePermission == null) providers++;
            }
        }
        if (providers > 0) risk.add(Math.min(12, providers * 6), R.string.sec_r_providers, providers);
        int services = 0;
        if (info.services != null) {
            for (ServiceInfo service : info.services) {
                if (service.exported && service.permission == null) services++;
            }
        }
        if (services > 0) risk.add(Math.min(8, services * 2), R.string.sec_r_services, services);

        inspectSignature(info, risk);

        if (!fromStore) {
            risk.add(6, R.string.sec_r_sideload);
            if (sms) risk.add(15, R.string.sec_r_sideload_sms);
        }
        long age = System.currentTimeMillis() - info.lastUpdateTime;
        int years = (int) (age / YEAR_MS);
        if (years >= 3) risk.add(5, R.string.sec_r_stale, years);
        return risk;
    }

    @SuppressWarnings("deprecation")
    private void inspectSignature(PackageInfo info, AppRisk risk) {
        Signature[] signatures;
        if (Build.VERSION.SDK_INT >= 28) {
            SigningInfo signing = info.signingInfo;
            signatures = signing == null ? null : signing.getApkContentsSigners();
        } else {
            signatures = info.signatures;
        }
        if (signatures == null || signatures.length == 0) return;
        try {
            CertificateFactory factory = CertificateFactory.getInstance("X.509");
            X509Certificate cert = (X509Certificate) factory.generateCertificate(
                    new ByteArrayInputStream(signatures[0].toByteArray()));
            String subject = cert.getSubjectX500Principal().getName();
            if (subject.contains("CN=Android Debug")) {
                risk.add(14, R.string.sec_r_debugcert);
                return;
            }
            PublicKey key = cert.getPublicKey();
            if (key instanceof RSAPublicKey) {
                int bits = ((RSAPublicKey) key).getModulus().bitLength();
                if (bits < 2048) risk.add(8, R.string.sec_r_weakkey, bits);
            }
            String algorithm = cert.getSigAlgName();
            if (algorithm != null) {
                String upper = algorithm.toUpperCase(java.util.Locale.ROOT);
                if (upper.startsWith("MD5") || upper.startsWith("SHA1")) risk.add(4, R.string.sec_r_weakhash, algorithm);
            }
        } catch (Exception ignored) {
        }
    }

    private String installer(String pkg) {
        try {
            if (Build.VERSION.SDK_INT >= 30) return pm.getInstallSourceInfo(pkg).getInstallingPackageName();
            return pm.getInstallerPackageName(pkg);
        } catch (Exception e) {
            return null;
        }
    }

    @SuppressWarnings("deprecation")
    private boolean opAllowed(String op, int uid, String pkg) {
        if (appOps == null) return false;
        try {
            int mode = Build.VERSION.SDK_INT >= 29
                    ? appOps.unsafeCheckOpNoThrow(op, uid, pkg)
                    : appOps.checkOpNoThrow(op, uid, pkg);
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean containsAny(Set<String> source, Set<String> wanted) {
        for (String item : wanted) if (source.contains(item)) return true;
        return false;
    }
}
