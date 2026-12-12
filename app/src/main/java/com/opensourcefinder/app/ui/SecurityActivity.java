package com.opensourcefinder.app.ui;

import android.animation.ObjectAnimator;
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
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.snackbar.Snackbar;
import com.opensourcefinder.app.R;
import com.opensourcefinder.app.security.AppRisk;
import com.opensourcefinder.app.security.NetUsageMonitor;
import com.opensourcefinder.app.security.SecurityFinding;
import com.opensourcefinder.app.security.SecurityScanner;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class SecurityActivity extends BaseActivity {
    private static final int STAGE_COUNT = 5;
    private static final int STAGE_PENDING = 0;
    private static final int STAGE_ACTIVE = 1;
    private static final int STAGE_DONE = 2;
    private static final int STAGE_DONE_NONE = -1;
    private static final int[] STAGE_LABELS = {
            R.string.sec_stage_device, R.string.sec_step_apps, R.string.sec_stage_online,
            R.string.sec_stage_feed, R.string.sec_stage_exploits
    };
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
    private boolean showAllApps;
    private boolean netTab;
    private boolean live;
    private boolean resortPending = true;
    private final List<Integer> rowOrder = new ArrayList<>();
    private ValueAnimator dotAnimator;

    private View shieldPage;
    private View netPage;
    private ShieldGaugeView gauge;
    private TextView statusTitle;
    private TextView statusSub;
    private LinearLayout stageList;
    private LinearLayout resultsGroup;
    private final int[] stageStates = new int[STAGE_COUNT];
    private final ObjectAnimator[] stageSpinners = new ObjectAnimator[STAGE_COUNT];
    private final View[] stageRows = new View[STAGE_COUNT];
    private MaterialButton scanButton;
    private TextView statApps;
    private TextView statIssues;
    private TextView statRisky;
    private LinearLayout findingsContainer;
    private LinearLayout appsContainer;
    private TextView appsEmpty;
    private MaterialButton appsToggle;
    private View liveDot;
    private TextView liveDown;
    private TextView liveUp;
    private TextView todayTotals;
    private View netPermCard;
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
        stageList = findViewById(R.id.stageList);
        resultsGroup = findViewById(R.id.resultsGroup);
        scanButton = findViewById(R.id.scanButton);
        statApps = findViewById(R.id.statApps);
        statIssues = findViewById(R.id.statIssues);
        statRisky = findViewById(R.id.statRisky);
        findingsContainer = findViewById(R.id.findingsContainer);
        appsContainer = findViewById(R.id.appsContainer);
        appsEmpty = findViewById(R.id.appsEmpty);
        appsToggle = findViewById(R.id.appsToggle);
        liveDot = findViewById(R.id.liveDot);
        liveDown = findViewById(R.id.liveDown);
        liveUp = findViewById(R.id.liveUp);
        todayTotals = findViewById(R.id.todayTotals);
        netPermCard = findViewById(R.id.netPermCard);
        netList = findViewById(R.id.netList);
        netEmpty = findViewById(R.id.netEmpty);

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
        scanButton.setOnClickListener(v -> {
            AppPreferences.performHaptic(v);
            startScan();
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

        buildStageList();
        MotionHelper.animateEntrance(findViewById(R.id.heroCard), 0);

        SecurityScanner.Result cached = SecurityScanner.lastFresh();
        if (cached != null) {
            result = cached;
            finishScanUi();
            revealResults();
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
        stopStageSpinners();
        scanner.cancel();
        netExecutor.shutdownNow();
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private void startScan() {
        if (scanner.isRunning()) return;
        gauge.clearScore();
        gauge.setScanning(true);
        statusTitle.setText(R.string.sec_status_scanning);
        statusTitle.setTextColor(MaterialColors.getColor(statusTitle, com.google.android.material.R.attr.colorOnSurface));
        statusSub.setText(R.string.sec_sub_scanning);
        resultsGroup.setVisibility(View.GONE);
        scanButton.setVisibility(View.GONE);
        stageList.setVisibility(View.VISIBLE);
        stageList.setAlpha(0f);
        stageList.animate().alpha(1f).setDuration(MotionHelper.getDuration(this, 200, 320)).start();
        gauge.setScanProgress(0);
        setStageStates(STAGE_DONE_NONE);
        scanner.start(new SecurityScanner.Listener() {
            @Override public void onProgress(int percent, int stage, String detail) {
                gauge.setScanProgress(percent);
                setStageStates(stage);
                statusSub.setText(stageText(stage, detail));
            }

            @Override public void onFinished(SecurityScanner.Result r) {
                result = r;
                finishScanUi();
                revealResults();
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
        if (stage == SecurityScanner.STAGE_FEED) return getString(R.string.sec_stage_feed);
        if (stage == SecurityScanner.STAGE_EXPLOITS) return getString(R.string.sec_stage_exploits);
        return getString(R.string.sec_stage_device);
    }

    private void finishScanUi() {
        gauge.setScanning(false);
        stopStageSpinners();
        stageList.setVisibility(View.GONE);
        scanButton.setEnabled(true);
        scanButton.setText(R.string.sec_scan_again);
        scanButton.setVisibility(View.VISIBLE);
    }

    private void revealResults() {
        resultsGroup.setVisibility(View.VISIBLE);
        int count = resultsGroup.getChildCount();
        for (int i = 0; i < count; i++) {
            MotionHelper.animateEntrance(resultsGroup.getChildAt(i), i);
        }
    }

    private void buildStageList() {
        stageList.removeAllViews();
        for (int i = 0; i < STAGE_COUNT; i++) {
            View row = getLayoutInflater().inflate(R.layout.item_security_stage, stageList, false);
            ((TextView) row.findViewById(R.id.stageLabel)).setText(STAGE_LABELS[i]);
            stageRows[i] = row;
            stageStates[i] = -1;
            stageList.addView(row);
        }
        setStageStates(STAGE_DONE_NONE);
    }

    private void setStageStates(int active) {
        for (int i = 0; i < STAGE_COUNT; i++) {
            int state = active == STAGE_DONE_NONE ? STAGE_PENDING
                    : i < active ? STAGE_DONE : i == active ? STAGE_ACTIVE : STAGE_PENDING;
            if (active == STAGE_DONE_NONE && i == 0) state = STAGE_ACTIVE;
            applyStageState(i, state);
        }
    }

    private void applyStageState(int index, int state) {
        if (stageStates[index] == state) return;
        int previous = stageStates[index];
        stageStates[index] = state;
        View row = stageRows[index];
        ImageView icon = row.findViewById(R.id.stageIcon);
        TextView label = row.findViewById(R.id.stageLabel);
        if (stageSpinners[index] != null) {
            stageSpinners[index].cancel();
            stageSpinners[index] = null;
        }
        icon.animate().cancel();
        icon.setRotation(0f);
        icon.setScaleX(1f);
        icon.setScaleY(1f);
        int primary = MaterialColors.getColor(row, androidx.appcompat.R.attr.colorPrimary);
        int onSurface = MaterialColors.getColor(row, com.google.android.material.R.attr.colorOnSurface);
        int variant = MaterialColors.getColor(row, com.google.android.material.R.attr.colorOnSurfaceVariant);
        if (state == STAGE_PENDING) {
            icon.setImageResource(R.drawable.bg_stage_dot);
            icon.setImageTintList(null);
            icon.setAlpha(0.6f);
            label.setTextColor(variant);
            label.setAlpha(0.6f);
        } else if (state == STAGE_ACTIVE) {
            icon.setImageResource(TablerIconRes.get(this, "ic_refresh"));
            icon.setImageTintList(ColorStateList.valueOf(primary));
            icon.setAlpha(1f);
            label.setTextColor(onSurface);
            label.setAlpha(1f);
            if (!AppPreferences.isReduceMotion(this)) {
                ObjectAnimator spinner = ObjectAnimator.ofFloat(icon, View.ROTATION, 0f, 360f);
                spinner.setDuration(900);
                spinner.setInterpolator(new android.view.animation.LinearInterpolator());
                spinner.setRepeatCount(ValueAnimator.INFINITE);
                spinner.start();
                stageSpinners[index] = spinner;
            }
        } else {
            icon.setImageResource(TablerIconRes.get(this, "ic_circle_check"));
            icon.setImageTintList(ColorStateList.valueOf(primary));
            icon.setAlpha(1f);
            label.setTextColor(variant);
            label.setAlpha(0.9f);
            if (previous != -1 && !AppPreferences.isReduceMotion(this)) {
                icon.setScaleX(0.4f);
                icon.setScaleY(0.4f);
                icon.animate().scaleX(1f).scaleY(1f).setDuration(260)
                        .setInterpolator(new android.view.animation.OvershootInterpolator(2.2f)).start();
            }
        }
    }

    private void stopStageSpinners() {
        for (int i = 0; i < STAGE_COUNT; i++) {
            if (stageSpinners[i] != null) {
                stageSpinners[i].cancel();
                stageSpinners[i] = null;
            }
        }
    }

    private void render(SecurityScanner.Result r, boolean animate) {
        renderSummary(r, animate);
        renderFindings(r);
        renderApps(r);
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
        countUp(statIssues, r.deviceIssues() + r.threatCount());
        countUp(statRisky, r.threatCount());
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
        List<AppRisk> risky = r.threats;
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
        ((TextView) row.findViewById(R.id.appSub)).setText(getString(app.summaryRes, app.summaryArgs));
        int color = appColor(app.level());
        TextView pill = row.findViewById(R.id.appScore);
        pill.setText(levelLabel(app.level()));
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
        resortPending = true;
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
            lastSnapshot = snapshot;
            renderRows(snapshot);
        } else {
            todayTotals.setVisibility(View.GONE);
            netList.setVisibility(View.GONE);
            netEmpty.setVisibility(View.GONE);
        }
    }

    private void renderRows(NetUsageMonitor.Snapshot snapshot) {
        Map<Integer, NetUsageMonitor.Row> byUid = new HashMap<>();
        for (NetUsageMonitor.Row row : snapshot.rows) byUid.put(row.uid, row);
        if (resortPending && !snapshot.rows.isEmpty()) {
            List<NetUsageMonitor.Row> sorted = new ArrayList<>(snapshot.rows);
            sorted.sort((a, b) -> Long.compare(b.todayBytes, a.todayBytes));
            rowOrder.clear();
            for (NetUsageMonitor.Row row : sorted) rowOrder.add(row.uid);
            resortPending = false;
        } else {
            Set<Integer> known = new HashSet<>(rowOrder);
            List<NetUsageMonitor.Row> fresh = new ArrayList<>();
            for (NetUsageMonitor.Row row : snapshot.rows) {
                if (!known.contains(row.uid)) fresh.add(row);
            }
            fresh.sort((a, b) -> Long.compare(b.todayBytes, a.todayBytes));
            for (NetUsageMonitor.Row row : fresh) rowOrder.add(row.uid);
        }
        List<NetUsageMonitor.Row> rows = new ArrayList<>();
        for (Integer uid : rowOrder) {
            NetUsageMonitor.Row row = byUid.get(uid);
            if (row != null) rows.add(row);
        }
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
        return MaterialColors.getColor(statusTitle, androidx.appcompat.R.attr.colorError);
    }

    private int levelColor(int level) {
        if (level == SecurityFinding.OK) return MaterialColors.getColor(statusTitle, androidx.appcompat.R.attr.colorPrimary);
        if (level == SecurityFinding.INFO) return MaterialColors.getColor(statusTitle, com.google.android.material.R.attr.colorOnSurfaceVariant);
        if (level == SecurityFinding.WARN) return MaterialColors.getColor(statusTitle, com.google.android.material.R.attr.colorTertiary);
        return MaterialColors.getColor(statusTitle, androidx.appcompat.R.attr.colorError);
    }

    private int appColor(int level) {
        if (level == AppRisk.MEDIUM) return MaterialColors.getColor(statusTitle, com.google.android.material.R.attr.colorTertiary);
        if (level >= AppRisk.HIGH) return MaterialColors.getColor(statusTitle, androidx.appcompat.R.attr.colorError);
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
        return getString(R.string.sec_level_medium);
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
