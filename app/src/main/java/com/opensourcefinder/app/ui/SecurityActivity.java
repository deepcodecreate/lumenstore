package com.opensourcefinder.app.ui;

import android.animation.ValueAnimator;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.format.DateUtils;
import android.text.format.Formatter;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.opensourcefinder.app.R;
import com.opensourcefinder.app.security.AppRisk;
import com.opensourcefinder.app.security.NetUsageMonitor;
import com.opensourcefinder.app.security.SecurityFinding;
import com.opensourcefinder.app.security.SecurityScanner;
import com.opensourcefinder.app.security.SecurityStore;
import com.opensourcefinder.app.security.VirusTotalClient;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class SecurityActivity extends BaseActivity {
    private static final int APPS_COLLAPSED = 6;
    private static final long TICK_MS = 1200L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService netExecutor = Executors.newSingleThreadExecutor();
    private final Set<String> expandedPackages = new HashSet<>();

    private SecurityScanner scanner;
    private NetUsageMonitor monitor;
    private NetUsageAdapter adapter;
    private SecurityScanner.Result result;
    private NetUsageMonitor.Snapshot lastSnapshot;
    private SecurityScanner.VirusTotalListener virusTotalListener;
    private boolean showAllApps;
    private boolean vtStarted;
    private boolean netTab;
    private boolean live;
    private int sortMode;
    private ValueAnimator dotAnimator;

    private View shieldPage;
    private View netPage;
    private ShieldGaugeView gauge;
    private TextView statusTitle;
    private TextView statusSub;
    private LinearProgressIndicator scanProgress;
    private TextView scanStage;
    private MaterialButton scanButton;
    private TextView statApps;
    private TextView statIssues;
    private TextView statRisky;
    private LinearLayout findingsContainer;
    private LinearLayout appsContainer;
    private TextView appsEmpty;
    private MaterialButton appsToggle;
    private TextView vtStatus;
    private MaterialButton vtButton;
    private View liveDot;
    private TextView liveDown;
    private TextView liveUp;
    private TextView todayTotals;
    private View netPermCard;
    private View netSortContainer;
    private RecyclerView netList;
    private View netEmpty;

    @Override protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.apply(this);
        super.onCreate(savedInstanceState);
        MotionHelper.applyDistinctActivityTransition(this);
        setContentView(R.layout.activity_security);
        MotionHelper.animateActivityContent(this);
        ThemeManager.applyWindow(this);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        shieldPage = findViewById(R.id.shieldPage);
        netPage = findViewById(R.id.netPage);
        gauge = findViewById(R.id.gauge);
        statusTitle = findViewById(R.id.statusTitle);
        statusSub = findViewById(R.id.statusSub);
        scanProgress = findViewById(R.id.scanProgress);
        scanStage = findViewById(R.id.scanStage);
        scanButton = findViewById(R.id.scanButton);
        statApps = findViewById(R.id.statApps);
        statIssues = findViewById(R.id.statIssues);
        statRisky = findViewById(R.id.statRisky);
        findingsContainer = findViewById(R.id.findingsContainer);
        appsContainer = findViewById(R.id.appsContainer);
        appsEmpty = findViewById(R.id.appsEmpty);
        appsToggle = findViewById(R.id.appsToggle);
        vtStatus = findViewById(R.id.vtStatus);
        vtButton = findViewById(R.id.vtButton);
        liveDot = findViewById(R.id.liveDot);
        liveDown = findViewById(R.id.liveDown);
        liveUp = findViewById(R.id.liveUp);
        todayTotals = findViewById(R.id.todayTotals);
        netPermCard = findViewById(R.id.netPermCard);
        netSortContainer = findViewById(R.id.netSortContainer);
        netList = findViewById(R.id.netList);
        netEmpty = findViewById(R.id.netEmpty);

        ((ImageView) findViewById(R.id.vtIcon)).setImageResource(TablerIconRes.get(this, "ic_af_shield"));
        gauge.setCaption(getString(R.string.sec_caption));
        statApps.setText(formatNumber(0));
        statIssues.setText(formatNumber(0));
        statRisky.setText(formatNumber(0));
        liveDown.setText(speedText(0));
        liveUp.setText(speedText(0));

        scanner = new SecurityScanner(this);
        monitor = new NetUsageMonitor(this);
        adapter = new NetUsageAdapter(this);
        netList.setLayoutManager(new LinearLayoutManager(this));
        netList.setAdapter(adapter);
        MotionHelper.setupListAnimator(netList);

        SegmentedOptions.bind(findViewById(R.id.segmentContainer),
                new String[]{getString(R.string.sec_tab_shield), getString(R.string.sec_tab_network)}, 0, this::selectTab);
        SegmentedOptions.bind(findViewById(R.id.netSortContainer),
                new String[]{getString(R.string.net_sort_speed), getString(R.string.net_sort_total)}, 0, index -> {
                    sortMode = index;
                    if (lastSnapshot != null) renderRows(lastSnapshot);
                });

        scanButton.setOnClickListener(v -> {
            AppPreferences.performHaptic(v);
            startScan();
        });
        vtButton.setOnClickListener(v -> {
            AppPreferences.performHaptic(v);
            showKeyDialog();
        });
        appsToggle.setOnClickListener(v -> {
            AppPreferences.performHaptic(v);
            showAllApps = !showAllApps;
            if (result != null) renderApps(result);
        });
        findViewById(R.id.netPermButton).setOnClickListener(v -> {
            AppPreferences.performHaptic(v);
            openUsageAccess();
        });
        MotionHelper.attachPressScale(scanButton);

        virusTotalListener = new SecurityScanner.VirusTotalListener() {
            @Override public void onProgress(int done, int total) {
                vtStatus.setTextColor(MaterialColors.getColor(vtStatus, androidx.appcompat.R.attr.colorPrimary));
                vtStatus.setVisibility(View.VISIBLE);
                vtStatus.setText(getString(R.string.sec_vt_progress, done + 1, total));
            }

            @Override public void onVerdict(AppRisk app, VirusTotalClient.Verdict verdict) {
                int before = app.score();
                app.applyVerdict(verdict);
                if (app.score() == before || result == null) return;
                result.sortApps();
                renderSummary(result, true);
                renderApps(result);
            }

            @Override public void onFinished(int status) {
                int message;
                boolean failed = true;
                if (status == VirusTotalClient.STATUS_RATE_LIMITED) message = R.string.sec_vt_rate;
                else if (status == VirusTotalClient.STATUS_BAD_KEY) message = R.string.sec_vt_badkey;
                else {
                    message = R.string.sec_vt_done;
                    failed = false;
                }
                vtStatus.setVisibility(View.VISIBLE);
                vtStatus.setText(message);
                vtStatus.setTextColor(MaterialColors.getColor(vtStatus, failed
                        ? com.google.android.material.R.attr.colorError : androidx.appcompat.R.attr.colorPrimary));
            }
        };

        updateVirusTotalCard();
        MotionHelper.animateEntrance(findViewById(R.id.heroCard), 0);
        MotionHelper.animateEntrance(findViewById(R.id.statsRow), 1);
        MotionHelper.animateEntrance(findViewById(R.id.deviceCard), 2);
        MotionHelper.animateEntrance(findViewById(R.id.appsCard), 3);
        MotionHelper.animateEntrance(findViewById(R.id.vtCard), 4);
        MotionHelper.animateEntrance(findViewById(R.id.noteCard), 5);

        SecurityScanner.Result cached = SecurityScanner.lastFresh();
        if (cached != null) {
            result = cached;
            finishScanUi();
            render(cached, true);
        } else {
            startScan();
        }
    }

    @Override protected void onResume() {
        super.onResume();
        if (netTab) {
            refreshPermissionCard();
            startLive();
        }
    }

    @Override protected void onPause() {
        stopLive();
        super.onPause();
    }

    @Override protected void onDestroy() {
        stopLive();
        scanner.cancel();
        netExecutor.shutdownNow();
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private void startScan() {
        if (scanner.isRunning()) return;
        vtStarted = false;
        gauge.clearScore();
        gauge.setScanning(true);
        statusTitle.setText(R.string.sec_status_scanning);
        statusTitle.setTextColor(MaterialColors.getColor(statusTitle, com.google.android.material.R.attr.colorOnSurface));
        statusSub.setText(R.string.sec_sub_scanning);
        scanButton.setEnabled(false);
        scanButton.setText(R.string.sec_scanning);
        scanProgress.setVisibility(View.VISIBLE);
        scanProgress.setProgressCompat(0, false);
        scanStage.setVisibility(View.VISIBLE);
        scanStage.setText(R.string.sec_stage_device);
        scanner.start(new SecurityScanner.Listener() {
            @Override public void onProgress(int percent, int stage, String detail) {
                scanProgress.setProgressCompat(percent, true);
                scanStage.setText(stageText(stage, detail));
            }

            @Override public void onFinished(SecurityScanner.Result r) {
                result = r;
                finishScanUi();
                render(r, true);
            }

            @Override public void onFailed() {
                finishScanUi();
                gauge.clearScore();
                statusTitle.setText(R.string.sec_status_idle);
                statusSub.setText(R.string.sec_sub_never);
                snack(R.string.sec_scan_failed);
            }
        });
    }

    private String stageText(int stage, String detail) {
        if (stage == SecurityScanner.STAGE_APPS) return getString(R.string.sec_stage_apps, detail);
        if (stage == SecurityScanner.STAGE_ONLINE) return getString(R.string.sec_stage_online);
        return getString(R.string.sec_stage_device);
    }

    private void finishScanUi() {
        gauge.setScanning(false);
        scanButton.setEnabled(true);
        scanButton.setText(R.string.sec_scan_again);
        scanProgress.setVisibility(View.GONE);
        scanStage.setVisibility(View.GONE);
    }

    private void render(SecurityScanner.Result r, boolean animate) {
        renderSummary(r, animate);
        renderFindings(r);
        renderApps(r);
        if (!vtStarted && SecurityStore.hasVirusTotalKey(this)) {
            vtStarted = true;
            scanner.checkVirusTotal(r, virusTotalListener);
        }
    }

    private void renderSummary(SecurityScanner.Result r, boolean animate) {
        int score = r.score();
        int color = scoreColor(score);
        gauge.setScore(score, color, animate);
        if (score >= 85) statusTitle.setText(R.string.sec_status_good);
        else if (score >= 60) statusTitle.setText(R.string.sec_status_attention);
        else statusTitle.setText(R.string.sec_status_risk);
        statusTitle.setTextColor(color);
        long age = System.currentTimeMillis() - r.time;
        if (age < DateUtils.MINUTE_IN_MILLIS) {
            statusSub.setText(R.string.sec_sub_now);
        } else {
            statusSub.setText(getString(R.string.sec_sub_last,
                    DateUtils.getRelativeTimeSpanString(r.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)));
        }
        countUp(statApps, r.scanned);
        countUp(statIssues, r.deviceIssues() + r.riskyApps());
        countUp(statRisky, r.riskyApps());
    }

    private void renderFindings(SecurityScanner.Result r) {
        findingsContainer.removeAllViews();
        int count = r.findings.size();
        for (int i = 0; i < count; i++) {
            final SecurityFinding finding = r.findings.get(i);
            View row = getLayoutInflater().inflate(R.layout.item_security_finding, findingsContainer, false);
            int color = levelColor(finding.level);
            ImageView icon = row.findViewById(R.id.findingIcon);
            icon.setImageResource(TablerIconRes.get(this, findingIcon(finding.level)));
            icon.setImageTintList(ColorStateList.valueOf(color));
            row.findViewById(R.id.findingIconHolder).setBackground(tintedOval(color));
            ((TextView) row.findViewById(R.id.findingTitle)).setText(finding.titleRes);
            ((TextView) row.findViewById(R.id.findingDesc)).setText(getString(finding.descRes, finding.args));
            if (finding.settingsAction != null) {
                ImageView chevron = row.findViewById(R.id.findingChevron);
                chevron.setImageResource(TablerIconRes.get(this, "ic_chevron_right"));
                chevron.setVisibility(View.VISIBLE);
                row.findViewById(R.id.findingRow).setOnClickListener(v -> {
                    AppPreferences.performHaptic(v);
                    openSettings(finding.settingsAction);
                });
            } else {
                row.findViewById(R.id.findingRow).setBackground(null);
            }
            if (i == count - 1) row.findViewById(R.id.findingDivider).setVisibility(View.GONE);
            findingsContainer.addView(row);
            MotionHelper.animateEntrance(row, i);
        }
    }

    private void renderApps(SecurityScanner.Result r) {
        appsContainer.removeAllViews();
        List<AppRisk> risky = new ArrayList<>();
        for (AppRisk app : r.apps) {
            if (app.level() >= AppRisk.MEDIUM) risky.add(app);
        }
        appsEmpty.setVisibility(risky.isEmpty() ? View.VISIBLE : View.GONE);
        int limit = showAllApps ? risky.size() : Math.min(APPS_COLLAPSED, risky.size());
        for (int i = 0; i < limit; i++) {
            addAppRow(risky.get(i), i, i == limit - 1);
        }
        if (risky.size() > APPS_COLLAPSED) {
            appsToggle.setVisibility(View.VISIBLE);
            appsToggle.setText(showAllApps ? getString(R.string.sec_show_less)
                    : getString(R.string.sec_show_all, risky.size()));
        } else {
            appsToggle.setVisibility(View.GONE);
        }
    }

    private void addAppRow(final AppRisk app, int index, boolean last) {
        final View row = getLayoutInflater().inflate(R.layout.item_security_app, appsContainer, false);
        ImageView icon = row.findViewById(R.id.appIcon);
        try {
            icon.setImageDrawable(getPackageManager().getApplicationIcon(app.packageName));
        } catch (PackageManager.NameNotFoundException e) {
            icon.setImageDrawable(getPackageManager().getDefaultActivityIcon());
        }
        ((TextView) row.findViewById(R.id.appLabel)).setText(app.label);
        ((TextView) row.findViewById(R.id.appSub)).setText(
                getString(R.string.sec_app_sub, levelLabel(app.level()), app.packageName));
        int color = appColor(app.level());
        TextView pill = row.findViewById(R.id.appScore);
        pill.setText(formatNumber(app.score()));
        pill.setTextColor(color);
        pill.setBackground(tintedPill(color));

        final ImageView chevron = row.findViewById(R.id.appChevron);
        chevron.setImageResource(TablerIconRes.get(this, "ic_chevron_down"));
        final View body = row.findViewById(R.id.appBody);
        LinearLayout reasons = row.findViewById(R.id.appReasons);
        int onSurface = MaterialColors.getColor(reasons, com.google.android.material.R.attr.colorOnSurface);
        for (AppRisk.Reason reason : app.reasons) {
            TextView line = new TextView(this);
            line.setText("\u2022  " + getString(reason.resId, reason.args));
            line.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall);
            line.setTextColor(onSurface);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(4);
            reasons.addView(line, lp);
        }
        if (expandedPackages.contains(app.packageName)) {
            body.setVisibility(View.VISIBLE);
            chevron.setRotation(180f);
        }
        row.findViewById(R.id.appHeader).setOnClickListener(v -> {
            AppPreferences.performHaptic(v);
            boolean expand = body.getVisibility() != View.VISIBLE;
            if (expand) expandedPackages.add(app.packageName);
            else expandedPackages.remove(app.packageName);
            AccordionHelper.setExpanded((ViewGroup) row, body, chevron, expand, true);
        });
        row.findViewById(R.id.appInfoButton).setOnClickListener(v -> {
            AppPreferences.performHaptic(v);
            try {
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + app.packageName)));
            } catch (Exception e) {
                snack(R.string.sec_open_failed);
            }
        });
        row.findViewById(R.id.appUninstallButton).setOnClickListener(v -> {
            AppPreferences.performHaptic(v);
            try {
                startActivity(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + app.packageName)));
            } catch (Exception e) {
                snack(R.string.sec_open_failed);
            }
        });
        if (last) row.findViewById(R.id.appDivider).setVisibility(View.GONE);
        appsContainer.addView(row);
        MotionHelper.animateEntrance(row, index);
    }

    private void updateVirusTotalCard() {
        boolean hasKey = SecurityStore.hasVirusTotalKey(this);
        vtButton.setText(hasKey ? R.string.sec_vt_change : R.string.sec_vt_set);
        if (!hasKey) vtStatus.setVisibility(View.GONE);
    }

    private void showKeyDialog() {
        TextInputLayout layout = new TextInputLayout(this);
        layout.setHint(getString(R.string.sec_vt_dialog_hint));
        TextInputEditText input = new TextInputEditText(layout.getContext());
        input.setSingleLine(true);
        input.setText(SecurityStore.getVirusTotalKey(this));
        layout.addView(input);
        FrameLayout holder = new FrameLayout(this);
        holder.setPadding(dp(20), dp(8), dp(20), 0);
        holder.addView(layout, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.sec_vt_dialog_title)
                .setView(holder)
                .setPositiveButton(R.string.sec_vt_save, (d, w) ->
                        saveKey(input.getText() == null ? "" : input.getText().toString()))
                .setNegativeButton(android.R.string.cancel, null);
        if (SecurityStore.hasVirusTotalKey(this)) {
            builder.setNeutralButton(R.string.sec_vt_remove, (d, w) -> saveKey(""));
        }
        builder.show();
    }

    private void saveKey(String key) {
        SecurityStore.setVirusTotalKey(this, key);
        boolean hasKey = SecurityStore.hasVirusTotalKey(this);
        updateVirusTotalCard();
        snack(hasKey ? R.string.sec_vt_saved : R.string.sec_vt_removed);
        if (hasKey && result != null && !scanner.isVirusTotalRunning()) {
            vtStarted = true;
            scanner.checkVirusTotal(result, virusTotalListener);
        }
    }

    private void selectTab(int index) {
        boolean toNet = index == 1;
        if (toNet == netTab) return;
        netTab = toNet;
        crossfade(toNet ? shieldPage : netPage, toNet ? netPage : shieldPage);
        if (toNet) {
            refreshPermissionCard();
            startLive();
        } else {
            stopLive();
        }
    }

    private void crossfade(final View out, View in) {
        out.animate().cancel();
        in.animate().cancel();
        if (AppPreferences.isReduceMotion(this)) {
            out.setVisibility(View.GONE);
            in.setAlpha(1f);
            in.setTranslationY(0f);
            in.setVisibility(View.VISIBLE);
            return;
        }
        long duration = MotionHelper.getDuration(this, 180, 260);
        in.setAlpha(0f);
        in.setTranslationY(dp(10));
        in.setVisibility(View.VISIBLE);
        in.animate().alpha(1f).translationY(0f).setStartDelay(duration / 2).setDuration(duration).start();
        out.animate().alpha(0f).setStartDelay(0).setDuration(duration).withEndAction(() -> {
            out.setVisibility(View.GONE);
            out.setAlpha(1f);
        }).start();
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!live) return;
            netExecutor.execute(() -> {
                NetUsageMonitor.Snapshot taken = null;
                try {
                    taken = monitor.sample();
                } catch (Exception ignored) {
                }
                final NetUsageMonitor.Snapshot snapshot = taken;
                runOnUiThread(() -> {
                    if (!live || isFinishing() || isDestroyed()) return;
                    if (snapshot != null) applySnapshot(snapshot);
                    handler.postDelayed(tick, TICK_MS);
                });
            });
        }
    };

    private void startLive() {
        if (live || !netTab) return;
        live = true;
        monitor.reset();
        handler.removeCallbacks(tick);
        handler.post(tick);
        if (!AppPreferences.isReduceMotion(this)) {
            dotAnimator = ValueAnimator.ofFloat(1f, 0.25f);
            dotAnimator.setDuration(700);
            dotAnimator.setRepeatMode(ValueAnimator.REVERSE);
            dotAnimator.setRepeatCount(ValueAnimator.INFINITE);
            dotAnimator.addUpdateListener(a -> liveDot.setAlpha((float) a.getAnimatedValue()));
            dotAnimator.start();
        }
    }

    private void stopLive() {
        live = false;
        handler.removeCallbacks(tick);
        if (dotAnimator != null) {
            dotAnimator.cancel();
            dotAnimator = null;
        }
        if (liveDot != null) liveDot.setAlpha(1f);
        if (monitor != null) monitor.reset();
    }

    private void applySnapshot(NetUsageMonitor.Snapshot snapshot) {
        liveDown.setText(speedText(snapshot.rxBps));
        liveUp.setText(speedText(snapshot.txBps));
        netPermCard.setVisibility(snapshot.perApp ? View.GONE : View.VISIBLE);
        if (snapshot.perApp) {
            todayTotals.setVisibility(View.VISIBLE);
            todayTotals.setText(getString(R.string.net_today,
                    Formatter.formatShortFileSize(this, snapshot.todayRx),
                    Formatter.formatShortFileSize(this, snapshot.todayTx)));
            netSortContainer.setVisibility(View.VISIBLE);
            lastSnapshot = snapshot;
            renderRows(snapshot);
        } else {
            todayTotals.setVisibility(View.GONE);
            netSortContainer.setVisibility(View.GONE);
            netList.setVisibility(View.GONE);
            netEmpty.setVisibility(View.GONE);
        }
    }

    private void renderRows(NetUsageMonitor.Snapshot snapshot) {
        List<NetUsageMonitor.Row> rows = new ArrayList<>(snapshot.rows);
        Comparator<NetUsageMonitor.Row> comparator;
        if (sortMode == 0) {
            comparator = (a, b) -> {
                int c = Long.compare(b.rxBps + b.txBps, a.rxBps + a.txBps);
                return c != 0 ? c : Long.compare(b.todayBytes, a.todayBytes);
            };
        } else {
            comparator = (a, b) -> Long.compare(b.todayBytes, a.todayBytes);
        }
        rows.sort(comparator);
        boolean empty = rows.isEmpty();
        netList.setVisibility(empty ? View.GONE : View.VISIBLE);
        netEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
        adapter.submit(rows);
    }

    private void refreshPermissionCard() {
        netPermCard.setVisibility(NetUsageMonitor.hasUsageAccess(this) ? View.GONE : View.VISIBLE);
    }

    private void openUsageAccess() {
        try {
            startActivity(NetUsageMonitor.usageAccessIntent(this));
        } catch (Exception e) {
            try {
                startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));
            } catch (Exception ignored) {
                snack(R.string.sec_open_failed);
            }
        }
    }

    private void openSettings(String action) {
        try {
            startActivity(new Intent(action));
        } catch (Exception e) {
            snack(R.string.sec_open_failed);
        }
    }

    private void snack(int message) {
        ThemedSnackbar.make(findViewById(android.R.id.content), message, Snackbar.LENGTH_SHORT).show();
    }

    private void countUp(final TextView view, int target) {
        if (AppPreferences.isReduceMotion(this) || target == 0) {
            view.setTag(target);
            view.setText(formatNumber(target));
            return;
        }
        Object previous = view.getTag();
        int from = previous instanceof Integer ? (Integer) previous : 0;
        view.setTag(target);
        ValueAnimator animator = ValueAnimator.ofInt(from, target);
        animator.setDuration(MotionHelper.getDuration(this, 600, 900));
        animator.addUpdateListener(a -> view.setText(formatNumber((int) a.getAnimatedValue())));
        animator.start();
    }

    private String formatNumber(int value) {
        return NumberFormat.getInstance().format(value);
    }

    private String speedText(long bytesPerSecond) {
        return Formatter.formatShortFileSize(this, Math.max(0, bytesPerSecond)) + "/s";
    }

    private int scoreColor(int score) {
        if (score >= 85) return MaterialColors.getColor(statusTitle, androidx.appcompat.R.attr.colorPrimary);
        if (score >= 60) return MaterialColors.getColor(statusTitle, com.google.android.material.R.attr.colorTertiary);
        return MaterialColors.getColor(statusTitle, com.google.android.material.R.attr.colorError);
    }

    private int levelColor(int level) {
        if (level == SecurityFinding.OK) return MaterialColors.getColor(statusTitle, androidx.appcompat.R.attr.colorPrimary);
        if (level == SecurityFinding.INFO) return MaterialColors.getColor(statusTitle, com.google.android.material.R.attr.colorOnSurfaceVariant);
        if (level == SecurityFinding.WARN) return MaterialColors.getColor(statusTitle, com.google.android.material.R.attr.colorTertiary);
        return MaterialColors.getColor(statusTitle, com.google.android.material.R.attr.colorError);
    }

    private int appColor(int level) {
        if (level == AppRisk.MEDIUM) return MaterialColors.getColor(statusTitle, com.google.android.material.R.attr.colorTertiary);
        if (level >= AppRisk.HIGH) return MaterialColors.getColor(statusTitle, com.google.android.material.R.attr.colorError);
        return MaterialColors.getColor(statusTitle, androidx.appcompat.R.attr.colorPrimary);
    }

    private String findingIcon(int level) {
        if (level == SecurityFinding.OK) return "ic_circle_check";
        if (level == SecurityFinding.INFO) return "ic_info_circle";
        return "ic_alert_triangle";
    }

    private String levelLabel(int level) {
        if (level == AppRisk.CRITICAL) return getString(R.string.sec_level_critical);
        if (level == AppRisk.HIGH) return getString(R.string.sec_level_high);
        if (level == AppRisk.MEDIUM) return getString(R.string.sec_level_medium);
        return getString(R.string.sec_level_low);
    }

    private GradientDrawable tintedOval(int color) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.OVAL);
        drawable.setColor(ColorUtils.setAlphaComponent(color, 40));
        return drawable;
    }

    private GradientDrawable tintedPill(int color) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setCornerRadius(dp(12));
        drawable.setColor(ColorUtils.setAlphaComponent(color, 40));
        return drawable;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
