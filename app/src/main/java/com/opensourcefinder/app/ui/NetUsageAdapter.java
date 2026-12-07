package com.opensourcefinder.app.ui;

import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.text.format.Formatter;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.color.MaterialColors;
import com.opensourcefinder.app.R;
import com.opensourcefinder.app.security.NetUsageMonitor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class NetUsageAdapter extends RecyclerView.Adapter<NetUsageAdapter.Holder> {
    private final Context context;
    private final PackageManager pm;
    private final Map<String, Drawable> icons = new HashMap<>();
    private List<NetUsageMonitor.Row> rows = new ArrayList<>();
    private long maxToday = 1L;

    public NetUsageAdapter(Context context) {
        this.context = context;
        this.pm = context.getPackageManager();
        setHasStableIds(true);
    }

    public void submit(List<NetUsageMonitor.Row> next) {
        final List<NetUsageMonitor.Row> old = rows;
        long max = 1L;
        for (NetUsageMonitor.Row row : next) max = Math.max(max, row.todayBytes);
        maxToday = max;
        DiffUtil.DiffResult diff = DiffUtil.calculateDiff(new DiffUtil.Callback() {
            @Override public int getOldListSize() { return old.size(); }
            @Override public int getNewListSize() { return next.size(); }
            @Override public boolean areItemsTheSame(int o, int n) { return old.get(o).uid == next.get(n).uid; }
            @Override public boolean areContentsTheSame(int o, int n) { return old.get(o).sameAs(next.get(n)); }
        });
        rows = next;
        diff.dispatchUpdatesTo(this);
    }

    @Override
    public long getItemId(int position) {
        return rows.get(position).uid;
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new Holder(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_net_usage, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull Holder h, int position) {
        NetUsageMonitor.Row row = rows.get(position);
        h.label.setText(row.label);
        h.icon.setImageDrawable(iconFor(row));
        h.total.setText(Formatter.formatShortFileSize(context, row.todayBytes));
        int down = MaterialColors.getColor(h.itemView, androidx.appcompat.R.attr.colorPrimary);
        int up = MaterialColors.getColor(h.itemView, com.google.android.material.R.attr.colorTertiary);
        int idle = MaterialColors.getColor(h.itemView, com.google.android.material.R.attr.colorOnSurfaceVariant);
        bindSpeed(h.down, "\u2193 ", row.rxBps, down, idle);
        bindSpeed(h.up, "\u2191 ", row.txBps, up, idle);
        float fraction = Math.min(1f, row.todayBytes / (float) maxToday);
        h.bar.setPivotX(0f);
        if (AppPreferences.isReduceMotion(context)) {
            h.bar.setScaleX(fraction);
        } else {
            h.bar.animate().cancel();
            h.bar.animate().scaleX(fraction).setDuration(MotionHelper.getDuration(context, 300, 450)).start();
        }
    }

    private void bindSpeed(TextView view, String arrow, long bps, int active, int idle) {
        if (bps <= 0) {
            view.setText(arrow + "0");
            view.setTextColor(idle);
            view.setAlpha(0.6f);
        } else {
            view.setText(arrow + Formatter.formatShortFileSize(context, bps) + "/s");
            view.setTextColor(active);
            view.setAlpha(1f);
        }
    }

    private Drawable iconFor(NetUsageMonitor.Row row) {
        String key = row.packageName == null ? "#" + row.uid : row.packageName;
        Drawable cached = icons.get(key);
        if (cached != null) return cached;
        Drawable icon = null;
        if (row.packageName != null) {
            try {
                icon = pm.getApplicationIcon(row.packageName);
            } catch (PackageManager.NameNotFoundException ignored) {
            }
        }
        if (icon == null) icon = pm.getDefaultActivityIcon();
        icons.put(key, icon);
        return icon;
    }

    @Override
    public int getItemCount() {
        return rows.size();
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final ImageView icon;
        final TextView label;
        final TextView down;
        final TextView up;
        final TextView total;
        final View bar;

        Holder(@NonNull View itemView) {
            super(itemView);
            icon = itemView.findViewById(R.id.netIcon);
            label = itemView.findViewById(R.id.netLabel);
            down = itemView.findViewById(R.id.netDown);
            up = itemView.findViewById(R.id.netUp);
            total = itemView.findViewById(R.id.netTotal);
            bar = itemView.findViewById(R.id.netBar);
        }
    }
}
