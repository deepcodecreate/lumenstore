package com.opensourcefinder.app.ui;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.appbar.MaterialToolbar;
import com.opensourcefinder.app.R;
import com.opensourcefinder.app.model.ExploreApp;
import com.opensourcefinder.app.model.InstalledAppInfo;
import com.opensourcefinder.app.scanner.AppScanner;
import com.opensourcefinder.app.scanner.FdroidIndexManager;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class DeveloperAppsActivity extends BaseActivity {
    static final String EXTRA_KEYS = "developer_keys";
    static final String EXTRA_LABEL = "developer_label";
    static final String EXTRA_EXCLUDE = "developer_exclude";

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final List<ExploreApp> items = new ArrayList<>();
    private RecyclerView list;
    private View loading;
    private TextView empty;

    @Override protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.apply(this);
        super.onCreate(savedInstanceState);
        MotionHelper.applyDistinctActivityTransition(this);
        setContentView(R.layout.activity_developer_apps);
        MotionHelper.animateActivityContent(this);
        ThemeManager.applyWindow(this);

        final String label = getIntent().getStringExtra(EXTRA_LABEL);
        final String exclude = getIntent().getStringExtra(EXTRA_EXCLUDE);
        String[] keyArray = getIntent().getStringArrayExtra(EXTRA_KEYS);
        final Set<String> keys = new HashSet<>(keyArray == null ? new ArrayList<String>() : Arrays.asList(keyArray));

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setTitle(getString(R.string.developer_apps_title, label == null ? "" : label));
        setSupportActionBar(toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        list = findViewById(R.id.developerList);
        loading = findViewById(R.id.developerLoading);
        empty = findViewById(R.id.developerEmpty);
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setAdapter(new Adapter());
        MotionHelper.setupListAnimator(list);

        executor.execute(() -> {
            List<ExploreApp> found = new ArrayList<>();
            try {
                Set<String> installedPackages = new HashSet<>();
                for (InstalledAppInfo info : AppScanner.listUserInstalledApps(this)) installedPackages.add(info.getPackageName());
                List<ExploreApp> catalog = new FdroidIndexManager(this).loadExploreCatalog(installedPackages, null);
                found = DeveloperApps.find(catalog, new DeveloperApps.Developer(keys, label), exclude);
            } catch (Exception ignored) {
            }
            final List<ExploreApp> result = found;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                items.clear();
                items.addAll(result);
                loading.setVisibility(View.GONE);
                empty.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
                list.setVisibility(items.isEmpty() ? View.GONE : View.VISIBLE);
                list.getAdapter().notifyDataSetChanged();
            });
        });
    }

    @Override protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }

    private final class Adapter extends RecyclerView.Adapter<Adapter.Holder> {
        @NonNull @Override public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new Holder(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_explore, parent, false));
        }

        @Override public void onBindViewHolder(@NonNull Holder holder, int position) {
            final ExploreApp app = items.get(position);
            holder.name.setText(app.getName());
            String sub = app.getLatestVersionName() != null ? "v" + app.getLatestVersionName() : "";
            if (app.getRepoName() != null) sub += (sub.isEmpty() ? "" : " \u00b7 ") + app.getRepoName();
            holder.summary.setText(sub);
            if (app.getIconUrl() != null) IconLoader.load(holder.icon, app.getIconUrl());
            else holder.icon.setImageDrawable(IconLoader.empty(DeveloperAppsActivity.this));
            holder.install.setVisibility(View.GONE);
            holder.favorite.setVisibility(View.GONE);
            holder.itemView.setOnClickListener(v -> {
                AppPreferences.performHaptic(v);
                Intent intent = new Intent(DeveloperAppsActivity.this, ExploreDetailActivity.class);
                intent.putExtra(ExploreDetailActivity.EXTRA_EXPLORE_APP, app);
                startActivity(intent);
            });
        }

        @Override public int getItemCount() {
            return items.size();
        }

        final class Holder extends RecyclerView.ViewHolder {
            final TextView name;
            final TextView summary;
            final ImageView icon;
            final View install;
            final View favorite;

            Holder(@NonNull View view) {
                super(view);
                name = view.findViewById(R.id.exploreName);
                summary = view.findViewById(R.id.exploreSummary);
                icon = view.findViewById(R.id.exploreIcon);
                install = view.findViewById(R.id.exploreInstall);
                favorite = view.findViewById(R.id.exploreFavorite);
            }
        }
    }
}
