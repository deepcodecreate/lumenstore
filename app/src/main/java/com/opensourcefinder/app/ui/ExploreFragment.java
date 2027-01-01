/*
 * This file is part of OpenSourceFinder.
 *
 * Copyright (C) 2026 deepcodecreate
 *
 * OpenSourceFinder is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * OpenSourceFinder is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with OpenSourceFinder. If not, see <https://www.gnu.org/licenses/>.
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.opensourcefinder.app.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.request.RequestOptions;
import com.bumptech.glide.request.target.CustomTarget;
import com.bumptech.glide.request.transition.Transition;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.opensourcefinder.app.R;
import com.opensourcefinder.app.download.DownloadTracker;
import com.opensourcefinder.app.model.ExploreApp;
import com.opensourcefinder.app.model.InstalledAppInfo;
import com.opensourcefinder.app.model.MatchedApp;
import com.opensourcefinder.app.scanner.AppScanner;
import com.opensourcefinder.app.scanner.FdroidIndexManager;
import com.opensourcefinder.app.scanner.MatchStore;
import android.animation.ObjectAnimator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class ExploreFragment extends Fragment {
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final List<ExploreApp> all = new ArrayList<>();
    private final List<ExploreApp> newest = new ArrayList<>();
    private final List<ExploreApp> updated = new ArrayList<>();
    private final List<ExploreApp> popular = new ArrayList<>();
    private final List<ExploreApp> lumenApps = new ArrayList<>();
    private final Map<String, Integer> heroColors = new HashMap<>();
    private androidx.viewpager2.widget.ViewPager2 heroPager;
    private HeroAdapter heroAdapter;
    private LinearLayout heroDots;
    private androidx.viewpager2.widget.ViewPager2.OnPageChangeCallback heroPageCallback;
    private ValueAnimator heroScroll;
    private ValueAnimator heroDotProgress;
    private int heroSelected;
    private final android.os.Handler heroHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable heroAuto = new Runnable() {
        @Override public void run() {
            if (heroPager == null || heroAdapter == null || !isAdded() || isHidden()) return;
            int count = heroAdapter.getItemCount();
            if (count < 2) return;
            scrollHeroTo((heroPager.getCurrentItem() + 1) % count);
            heroHandler.postDelayed(this, HERO_INTERVAL_MS);
        }
    };
    private static final long HERO_INTERVAL_MS = 4000L;
    private static final long HERO_SCROLL_MS = 600L;
    private ExploreAdapter searchAdapter;
    private View exploreScroll;
    private View loadingPanel;
    private RecyclerView searchRecycler;
    private LinearLayout categoriesContainer;
    private TextView empty;
    private MaterialToolbar toolbar;
    private TextView storeTitle;
    private androidx.activity.OnBackPressedCallback categoryBackCallback;
    private String lastQuery = "";
    private MaterialRefreshLayout exploreRefresh;
    private List<ExploreApp> activeCategoryApps;
    private volatile boolean destroyed = false;
    private volatile boolean catalogLoading = false;
    private long filterGeneration = 0L;
    private int catalogGeneration = 0;
    private RecyclerView.ItemAnimator searchItemAnimator;

    private RequestOptions iconOptions;
    private final FuzzySearch fuzzy = new FuzzySearch();
    private final android.os.Handler searchHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private Runnable pendingFilter;
    private android.widget.EditText searchInput;
    private ImageView searchClear;
    private ImageView searchIcon;
    private com.google.android.material.card.MaterialCardView searchCard;
    private android.animation.ValueAnimator searchStrokeAnimator;
    private static final String SEARCH_PREFS = "explore_search";
    private static final int MAX_RECENT = 8;
    private View searchPanel;
    private LinearLayout panelContent;
    private boolean panelShown;
    private long suggestGeneration;
    private Runnable pendingSuggest;
    private final List<CategoryEntry> flatCategories = new ArrayList<>();
    private boolean entrancePlayed = false;

    private View root;

    private final DownloadTracker.Listener downloadSyncListener = new DownloadTracker.Listener() {
        @Override public void onProgress(DownloadTracker.Entry entry) { ui(ExploreFragment.this::refreshDownloadButtons); }
        @Override public void onCompleted(DownloadTracker.Entry entry) { ui(ExploreFragment.this::refreshDownloadButtons); }
        @Override public void onFailed(DownloadTracker.Entry entry) { ui(ExploreFragment.this::refreshDownloadButtons); }
        @Override public void onCancelled(DownloadTracker.Entry entry) { ui(ExploreFragment.this::refreshDownloadButtons); }
    };

    private void refreshDownloadButtons() {
        if (searchAdapter != null) searchAdapter.notifyDataSetChanged();
    }

    @Nullable @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_explore, container, false);
    }

    @Override public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        root = view;
        int circleIcon = com.opensourcefinder.app.ui.TablerIconRes.get(requireContext(), "ic_circle");
        iconOptions = new RequestOptions()
                .diskCacheStrategy(DiskCacheStrategy.RESOURCE)
                .centerCrop()
                .dontAnimate()
                .override(112, 112)
                .placeholder(circleIcon)
                .error(circleIcon);
        toolbar = view.findViewById(R.id.toolbar);
        toolbar.setTitle("");
        toolbar.setNavigationIcon(null);

        storeTitle = view.findViewById(R.id.storeTitle);
        if (storeTitle != null) storeTitle.setText(getString(R.string.open_store_title));

        empty = view.findViewById(R.id.emptyView);
        exploreScroll = view.findViewById(R.id.exploreScroll);
        loadingPanel = view.findViewById(R.id.loadingPanel);
        exploreRefresh = view.findViewById(R.id.exploreRefresh);
        if (exploreRefresh != null) {
            exploreRefresh.setOnChildScrollUpCallback((parent, child) -> {
                if (searchRecycler != null && searchRecycler.getVisibility() == View.VISIBLE) {
                    return searchRecycler.canScrollVertically(-1);
                }
                return exploreScroll != null && exploreScroll.canScrollVertically(-1);
            });
            exploreRefresh.setOnRefreshListener(() -> {
                loadCatalog(true);
            });
        }
        categoriesContainer = view.findViewById(R.id.categoriesContainer);
        setupHero(view);

        ((TextView) view.findViewById(R.id.sectionNew).findViewById(R.id.sectionNewTitle)).setText(getString(R.string.new_apps));
        ((TextView) view.findViewById(R.id.sectionUpdated).findViewById(R.id.sectionUpdatedTitle)).setText(getString(R.string.recently_updated));
        ((TextView) view.findViewById(R.id.sectionPopular).findViewById(R.id.sectionPopularTitle)).setText(getString(R.string.popular));
        ((TextView) view.findViewById(R.id.sectionGames).findViewById(R.id.sectionGamesTitle)).setText(getString(R.string.lumen_apps));

        setupHorizontal(R.id.sectionNew);
        setupHorizontal(R.id.sectionUpdated);
        setupHorizontal(R.id.sectionPopular);
        setupHorizontal(R.id.sectionGames);

        searchRecycler = view.findViewById(R.id.recyclerView);
        LinearLayoutManager glm = new LinearLayoutManager(requireContext());
        glm.setInitialPrefetchItemCount(8);
        searchRecycler.setLayoutManager(glm);
        searchRecycler.setHasFixedSize(true);
        searchRecycler.setItemViewCacheSize(10);
        MotionHelper.setupListAnimator(searchRecycler);
        searchItemAnimator = searchRecycler.getItemAnimator();
        searchAdapter = new ExploreAdapter();
        searchRecycler.setAdapter(searchAdapter);

        searchRecycler.setVisibility(View.INVISIBLE);
        searchRecycler.post(() -> {
            if (isAdded() && searchRecycler != null) searchRecycler.setVisibility(View.GONE);
        });

         loadCatalog(false);

        categoryBackCallback = new androidx.activity.OnBackPressedCallback(false) {
            @Override public void handleOnBackPressed() {
                if (panelShown) {
                    clearSearch();
                    return;
                }
                if (activeCategoryApps == null && searchInput != null) clearSearch();
                else exitCategory();
            }
        };
        requireActivity().getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(), categoryBackCallback);
        setupSearch(view);

        DownloadTracker.get().addGlobalListener(downloadSyncListener);
    }

    @Override public void onDestroyView() {
        if (pendingFilter != null) searchHandler.removeCallbacks(pendingFilter);
        if (pendingSuggest != null) searchHandler.removeCallbacks(pendingSuggest);
        panelShown = false;
        searchPanel = null;
        panelContent = null;
        if (searchStrokeAnimator != null) searchStrokeAnimator.cancel();
        DownloadTracker.get().removeGlobalListener(downloadSyncListener);
        stopHeroAuto();
        if (heroPager != null && heroPageCallback != null) heroPager.unregisterOnPageChangeCallback(heroPageCallback);
        heroPager = null;
        heroAdapter = null;
        heroDots = null;
        entrancePlayed = false;
        super.onDestroyView();
    }

    private void setupSearch(View view) {
        searchCard = view.findViewById(R.id.exploreSearchCard);
        searchInput = view.findViewById(R.id.exploreSearchInput);
        searchClear = view.findViewById(R.id.exploreSearchClear);
        searchIcon = view.findViewById(R.id.exploreSearchIcon);
        if (searchInput == null) return;
        searchClear.setImageResource(TablerIconRes.get(requireContext(), "ic_x"));
        searchInput.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                final String value = s == null ? "" : s.toString();
                setSearchClearVisible(!value.isEmpty());
                if (pendingFilter != null) searchHandler.removeCallbacks(pendingFilter);
                if (panelShown) {
                    if (value.trim().isEmpty()) renderPanel("");
                    else scheduleSuggestions(value.trim(), 70L);
                    if (!value.isEmpty()) return;
                }
                pendingFilter = () -> applyFilter(value);
                searchHandler.postDelayed(pendingFilter, value.isEmpty() ? 0L : 140L);
            }
            @Override public void afterTextChanged(android.text.Editable s) {
                updateBackState();
            }
        });
        searchInput.setOnFocusChangeListener((v, hasFocus) -> {
            animateSearchFocus(hasFocus);
            if (hasFocus) showSearchPanel();
            updateBackState();
        });
        searchInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) {
                submitSearch(currentQuery());
                return true;
            }
            return false;
        });
        searchClear.setOnClickListener(v -> {
            AppPreferences.performHaptic(v);
            searchInput.setText("");
            searchInput.requestFocus();
        });
        setupSearchPanel(view);
        if (searchRecycler != null) {
            searchRecycler.addOnScrollListener(new RecyclerView.OnScrollListener() {
                @Override public void onScrollStateChanged(@NonNull RecyclerView rv, int newState) {
                    if (newState == RecyclerView.SCROLL_STATE_DRAGGING) hideKeyboard();
                }
            });
        }
    }

    private void setupSearchPanel(View view) {
        searchPanel = view.findViewById(R.id.exploreSearchPanel);
        panelContent = view.findViewById(R.id.searchPanelContent);
        if (searchPanel instanceof androidx.core.widget.NestedScrollView) {
            ((androidx.core.widget.NestedScrollView) searchPanel).setOnScrollChangeListener(
                    (androidx.core.widget.NestedScrollView.OnScrollChangeListener) (v, x, y, ox, oy) -> {
                        if (Math.abs(y - oy) > 6) hideKeyboard();
                    });
        }
    }

    private String currentQuery() {
        return searchInput == null || searchInput.getText() == null ? "" : searchInput.getText().toString();
    }

    private void showSearchPanel() {
        setBottomNavHidden(true);
        if (panelShown || searchPanel == null || panelContent == null || !isAdded()) return;
        panelShown = true;
        renderPanel(currentQuery());
        searchPanel.animate().cancel();
        searchPanel.setAlpha(0f);
        searchPanel.setVisibility(View.VISIBLE);
        searchPanel.scrollTo(0, 0);
        final long duration = MotionHelper.getDuration(requireContext(), 320, 460);
        searchPanel.post(() -> {
            if (!panelShown || searchPanel == null || !isAdded()) return;
            searchPanel.setAlpha(1f);
            if (duration > 0 && searchCard != null && searchPanel.getWidth() > 0) {
                try {
                    int[] card = new int[2];
                    int[] panel = new int[2];
                    searchCard.getLocationOnScreen(card);
                    searchPanel.getLocationOnScreen(panel);
                    int cx = card[0] - panel[0] + searchCard.getWidth() / 2;
                    int cy = card[1] - panel[1] + searchCard.getHeight() / 2;
                    float end = (float) Math.hypot(Math.max(cx, searchPanel.getWidth() - cx),
                            Math.max(cy, searchPanel.getHeight() - cy));
                    android.animation.Animator reveal = android.view.ViewAnimationUtils.createCircularReveal(searchPanel, cx, cy, 0f, end);
                    reveal.setDuration(duration);
                    reveal.setInterpolator(new android.view.animation.DecelerateInterpolator(1.4f));
                    reveal.start();
                } catch (IllegalStateException ignored) {
                }
            }
            animatePanelChildren();
        });
    }

    private void hideSearchPanel(boolean animate) {
        setBottomNavHidden(false);
        if (!panelShown || searchPanel == null) return;
        panelShown = false;
        suggestGeneration++;
        if (pendingSuggest != null) searchHandler.removeCallbacks(pendingSuggest);
        final View panel = searchPanel;
        panel.animate().cancel();
        long duration = animate && isAdded() ? MotionHelper.getDuration(requireContext(), 160, 240) : 0L;
        if (duration <= 0L) {
            panel.setVisibility(View.GONE);
            panel.setAlpha(1f);
            return;
        }
        panel.animate().alpha(0f).setDuration(duration).withEndAction(() -> {
            if (!panelShown) panel.setVisibility(View.GONE);
            panel.setAlpha(1f);
        }).start();
    }

    private void animatePanelChildren() {
        if (panelContent == null) return;
        for (int i = 0; i < panelContent.getChildCount(); i++) {
            MotionHelper.animateEntrance(panelContent.getChildAt(i), i);
        }
    }

    private void renderPanel(String query) {
        if (panelContent == null) return;
        String trimmed = query == null ? "" : query.trim();
        if (trimmed.isEmpty()) {
            suggestGeneration++;
            renderInitialPanel();
        } else {
            scheduleSuggestions(trimmed, 0L);
        }
    }

    private void scheduleSuggestions(final String query, long delayMs) {
        if (pendingSuggest != null) searchHandler.removeCallbacks(pendingSuggest);
        final long generation = ++suggestGeneration;
        final List<ExploreApp> base = activeCategoryApps != null ? new ArrayList<>(activeCategoryApps) : new ArrayList<>(all);
        pendingSuggest = () -> executor.execute(() -> {
            List<ExploreApp> hits;
            try {
                hits = fuzzy.search(base, query);
            } catch (Throwable error) {
                return;
            }
            final List<ExploreApp> top = new ArrayList<>(hits.subList(0, Math.min(6, hits.size())));
            ui(() -> {
                if (generation != suggestGeneration || !panelShown) return;
                renderSuggestions(query, top);
            });
        });
        searchHandler.postDelayed(pendingSuggest, delayMs);
    }

    private void renderInitialPanel() {
        if (panelContent == null || !isAdded()) return;
        panelContent.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(requireContext());
        List<String> recent = loadRecent();
        if (!recent.isEmpty()) {
            addPanelHeader(inflater, getString(R.string.search_recent), getString(R.string.search_clear_recent), v -> {
                clearRecent();
                renderInitialPanel();
                animatePanelChildren();
            });
            for (final String item : recent) {
                addGlyphRow(inflater, "ic_history", item, null, v -> submitSearch(item));
            }
        }
        if (activeCategoryApps == null && !flatCategories.isEmpty()) {
            addPanelHeader(inflater, getString(R.string.search_browse_categories), null, null);
            com.google.android.material.chip.ChipGroup group = new com.google.android.material.chip.ChipGroup(requireContext());
            int gap = Math.round(8f * getResources().getDisplayMetrics().density);
            group.setChipSpacingHorizontal(gap);
            int shown = 0;
            for (final CategoryEntry entry : flatCategories) {
                if (shown++ >= 18) break;
                com.google.android.material.chip.Chip chip = (com.google.android.material.chip.Chip) inflater.inflate(R.layout.item_search_chip, group, false);
                chip.setText(entry.title);
                if (entry.icon != 0) {
                    chip.setChipIconResource(entry.icon);
                    chip.setChipIconVisible(true);
                }
                chip.setOnClickListener(v -> openCategoryFromSearch(entry));
                group.addView(chip);
            }
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            params.setMarginStart(gap);
            params.setMarginEnd(gap);
            panelContent.addView(group, params);
        }
        if (panelContent.getChildCount() == 0) {
            TextView hint = new TextView(requireContext());
            hint.setText(R.string.search_hint_start);
            hint.setGravity(android.view.Gravity.CENTER);
            hint.setPadding(0, Math.round(48f * getResources().getDisplayMetrics().density), 0, 0);
            hint.setTextColor(com.google.android.material.color.MaterialColors.getColor(hint,
                    com.google.android.material.R.attr.colorOnSurfaceVariant));
            panelContent.addView(hint, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
    }

    private void renderSuggestions(final String query, List<ExploreApp> apps) {
        if (panelContent == null || !isAdded()) return;
        panelContent.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(requireContext());
        addGlyphRow(inflater, "ic_search", getString(R.string.search_for_query, query), null, v -> submitSearch(query));
        String lower = query.toLowerCase(Locale.ROOT);
        int recents = 0;
        for (final String item : loadRecent()) {
            if (recents >= 2) break;
            if (item.toLowerCase(Locale.ROOT).startsWith(lower) && !item.equalsIgnoreCase(query)) {
                addGlyphRow(inflater, "ic_history", item, null, v -> submitSearch(item));
                recents++;
            }
        }
        if (activeCategoryApps == null) {
            int shown = 0;
            for (final CategoryEntry entry : flatCategories) {
                if (shown >= 3) break;
                if (entry.title != null && entry.title.toLowerCase(Locale.ROOT).contains(lower)) {
                    View row = inflater.inflate(R.layout.item_search_suggestion, panelContent, false);
                    ImageView icon = row.findViewById(R.id.suggestionIcon);
                    icon.setImageResource(entry.icon != 0 ? entry.icon : TablerIconRes.get(requireContext(), "ic_search"));
                    styleGlyph(icon);
                    ((TextView) row.findViewById(R.id.suggestionTitle)).setText(entry.title);
                    ((TextView) row.findViewById(R.id.suggestionSubtitle)).setText(
                            getString(R.string.search_category_count, entry.apps.size()));
                    ((ImageView) row.findViewById(R.id.suggestionAction)).setImageResource(TablerIconRes.get(requireContext(), "ic_chevron_right"));
                    row.setOnClickListener(v -> openCategoryFromSearch(entry));
                    panelContent.addView(row);
                    shown++;
                }
            }
        }
        if (apps.isEmpty()) {
            TextView none = new TextView(requireContext());
            none.setText(R.string.search_no_suggestions);
            none.setGravity(android.view.Gravity.CENTER);
            none.setPadding(0, Math.round(28f * getResources().getDisplayMetrics().density), 0, 0);
            none.setTextColor(com.google.android.material.color.MaterialColors.getColor(none,
                    com.google.android.material.R.attr.colorOnSurfaceVariant));
            panelContent.addView(none, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        } else {
            addPanelHeader(inflater, getString(R.string.search_suggestions), null, null);
            for (final ExploreApp app : apps) {
                View row = inflater.inflate(R.layout.item_search_suggestion, panelContent, false);
                ImageView icon = row.findViewById(R.id.suggestionIcon);
                androidx.core.widget.ImageViewCompat.setImageTintList(icon, null);
                icon.setPadding(0, 0, 0, 0);
                if (app.getIconUrl() != null) IconLoader.load(icon, app.getIconUrl());
                else icon.setImageDrawable(IconLoader.empty(requireContext()));
                ((TextView) row.findViewById(R.id.suggestionTitle)).setText(app.getName() != null ? app.getName() : app.getPackageName());
                String sub = app.getRepoName() != null ? app.getRepoName() : "";
                if (app.getSummary() != null && !app.getSummary().isEmpty()) sub += (sub.isEmpty() ? "" : " \u00b7 ") + app.getSummary();
                ((TextView) row.findViewById(R.id.suggestionSubtitle)).setText(sub);
                ((ImageView) row.findViewById(R.id.suggestionAction)).setImageResource(TablerIconRes.get(requireContext(), "ic_chevron_right"));
                row.setOnClickListener(v -> {
                    AppPreferences.performHaptic(v);
                    saveRecent(query);
                    hideKeyboard();
                    openDetail(app);
                });
                panelContent.addView(row);
            }
        }
        panelContent.setAlpha(0.35f);
        panelContent.animate().alpha(1f).setDuration(MotionHelper.getDuration(requireContext(), 140, 200)).start();
    }

    private void addPanelHeader(LayoutInflater inflater, String title, String action, View.OnClickListener listener) {
        View header = inflater.inflate(R.layout.item_search_panel_header, panelContent, false);
        ((TextView) header.findViewById(R.id.panelHeaderTitle)).setText(title);
        TextView actionView = header.findViewById(R.id.panelHeaderAction);
        if (action != null && listener != null) {
            actionView.setText(action);
            actionView.setVisibility(View.VISIBLE);
            actionView.setOnClickListener(listener);
        }
        panelContent.addView(header);
    }

    private void addGlyphRow(LayoutInflater inflater, String iconName, String title, String subtitle, View.OnClickListener listener) {
        View row = inflater.inflate(R.layout.item_search_suggestion, panelContent, false);
        ImageView icon = row.findViewById(R.id.suggestionIcon);
        icon.setImageResource(TablerIconRes.get(requireContext(), iconName));
        styleGlyph(icon);
        ((TextView) row.findViewById(R.id.suggestionTitle)).setText(title);
        TextView sub = row.findViewById(R.id.suggestionSubtitle);
        if (subtitle == null) sub.setVisibility(View.GONE);
        else sub.setText(subtitle);
        ((ImageView) row.findViewById(R.id.suggestionAction)).setImageResource(TablerIconRes.get(requireContext(), "ic_chevron_right"));
        row.setOnClickListener(v -> {
            AppPreferences.performHaptic(v);
            listener.onClick(v);
        });
        panelContent.addView(row);
    }

    private void styleGlyph(ImageView icon) {
        int pad = Math.round(11f * getResources().getDisplayMetrics().density);
        icon.setPadding(pad, pad, pad, pad);
        int tint = com.google.android.material.color.MaterialColors.getColor(icon,
                com.google.android.material.R.attr.colorOnSurfaceVariant);
        androidx.core.widget.ImageViewCompat.setImageTintList(icon, android.content.res.ColorStateList.valueOf(tint));
    }

    private void submitSearch(String text) {
        final String value = text == null ? "" : text.trim();
        hideSearchPanel(true);
        if (value.isEmpty()) {
            if (searchInput != null) releaseSearchFocus();
            hideKeyboard();
            updateBackState();
            return;
        }
        saveRecent(value);
        if (searchInput != null) {
            searchInput.setText(value);
            searchInput.setSelection(value.length());
            releaseSearchFocus();
        }
        if (pendingFilter != null) searchHandler.removeCallbacks(pendingFilter);
        applyFilter(value);
        hideKeyboard();
        updateBackState();
    }

    private void openCategoryFromSearch(CategoryEntry entry) {
        hideSearchPanel(true);
        if (searchInput != null) {
            searchInput.setText("");
            releaseSearchFocus();
        }
        if (pendingFilter != null) searchHandler.removeCallbacks(pendingFilter);
        hideKeyboard();
        showCategory(entry.title, entry.apps);
    }

    private List<String> loadRecent() {
        List<String> result = new ArrayList<>();
        if (!isAdded()) return result;
        String raw = requireContext().getSharedPreferences(SEARCH_PREFS, android.content.Context.MODE_PRIVATE).getString("recent", "");
        for (String item : raw.split("\n")) {
            if (!item.trim().isEmpty()) result.add(item.trim());
        }
        return result;
    }

    private void saveRecent(String query) {
        if (!isAdded() || query == null || query.trim().isEmpty()) return;
        String value = query.trim().replace("\n", " ");
        List<String> list = loadRecent();
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i).equalsIgnoreCase(value)) list.remove(i);
        }
        list.add(0, value);
        while (list.size() > MAX_RECENT) list.remove(list.size() - 1);
        requireContext().getSharedPreferences(SEARCH_PREFS, android.content.Context.MODE_PRIVATE)
                .edit().putString("recent", android.text.TextUtils.join("\n", list)).apply();
    }

    private void clearRecent() {
        if (!isAdded()) return;
        requireContext().getSharedPreferences(SEARCH_PREFS, android.content.Context.MODE_PRIVATE)
                .edit().remove("recent").apply();
    }

    private void updateBackState() {
        if (categoryBackCallback == null) return;
        boolean hasText = searchInput != null && searchInput.getText() != null && searchInput.getText().length() > 0;
        boolean focused = searchInput != null && searchInput.hasFocus();
        categoryBackCallback.setEnabled(panelShown || activeCategoryApps != null || hasText || focused);
    }

    private void clearSearch() {
        if (searchInput == null) return;
        hideSearchPanel(true);
        if (searchInput.getText() != null && searchInput.getText().length() > 0) searchInput.setText("");
        releaseSearchFocus();
        hideKeyboard();
        updateBackState();
    }

    private void releaseSearchFocus() {
        if (searchInput == null) return;
        searchInput.setFocusableInTouchMode(false);
        searchInput.clearFocus();
        searchInput.setFocusableInTouchMode(true);
    }

    private void setBottomNavHidden(boolean hidden) {
        if (getActivity() instanceof com.opensourcefinder.app.MainActivity) {
            ((com.opensourcefinder.app.MainActivity) getActivity()).setNavVisible(!hidden);
        }
    }

    private void hideKeyboard() {
        if (searchInput == null || !isAdded()) return;
        Object service = requireContext().getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
        if (service instanceof android.view.inputmethod.InputMethodManager) {
            ((android.view.inputmethod.InputMethodManager) service)
                    .hideSoftInputFromWindow(searchInput.getWindowToken(), 0);
        }
    }

    private void setSearchClearVisible(boolean visible) {
        if (searchClear == null) return;
        if (visible && searchClear.getVisibility() != View.VISIBLE) {
            searchClear.animate().cancel();
            searchClear.setVisibility(View.VISIBLE);
            searchClear.setAlpha(0f);
            searchClear.setScaleX(0.5f);
            searchClear.setScaleY(0.5f);
            searchClear.animate().alpha(1f).scaleX(1f).scaleY(1f)
                    .setDuration(MotionHelper.getDuration(requireContext(), 200, 320))
                    .setInterpolator(new android.view.animation.OvershootInterpolator(2f)).start();
        } else if (!visible && searchClear.getVisibility() == View.VISIBLE) {
            searchClear.animate().cancel();
            searchClear.animate().alpha(0f).scaleX(0.5f).scaleY(0.5f)
                    .setDuration(MotionHelper.getDuration(requireContext(), 120, 180))
                    .withEndAction(() -> {
                        if (searchClear != null) searchClear.setVisibility(View.GONE);
                    }).start();
        }
    }

    private void animateSearchFocus(boolean focused) {
        if (searchCard == null) return;
        float density = getResources().getDisplayMetrics().density;
        int from = searchCard.getStrokeWidth();
        int to = focused ? Math.round(2f * density) : 0;
        if (searchStrokeAnimator != null) searchStrokeAnimator.cancel();
        long duration = MotionHelper.getDuration(requireContext(), 200, 320);
        if (duration == 0L) {
            searchCard.setStrokeWidth(to);
        } else {
            searchStrokeAnimator = android.animation.ValueAnimator.ofInt(from, to);
            searchStrokeAnimator.setDuration(duration);
            searchStrokeAnimator.addUpdateListener(a -> {
                if (searchCard != null) searchCard.setStrokeWidth((int) a.getAnimatedValue());
            });
            searchStrokeAnimator.start();
        }
        int tint = com.google.android.material.color.MaterialColors.getColor(searchCard,
                focused ? androidx.appcompat.R.attr.colorPrimary
                        : com.google.android.material.R.attr.colorOnSurfaceVariant);
        if (searchIcon != null) {
            androidx.core.widget.ImageViewCompat.setImageTintList(searchIcon, android.content.res.ColorStateList.valueOf(tint));
            searchIcon.animate().cancel();
            searchIcon.setScaleX(0.8f);
            searchIcon.setScaleY(0.8f);
            searchIcon.animate().scaleX(1f).scaleY(1f).setDuration(duration)
                    .setInterpolator(new android.view.animation.OvershootInterpolator(3f)).start();
        }
    }

    private void playExploreEntrance() {
        if (entrancePlayed || !isAdded() || getView() == null) return;
        entrancePlayed = true;
        int index = 0;
        int[] ids = {R.id.exploreHero, R.id.sectionNew, R.id.sectionUpdated, R.id.sectionGames, R.id.sectionPopular};
        for (int id : ids) {
            View v = getView().findViewById(id);
            if (v != null && v.getVisibility() == View.VISIBLE) MotionHelper.animateEntrance(v, index++);
        }
        if (categoriesContainer != null) {
            for (int i = 0; i < categoriesContainer.getChildCount(); i++) {
                MotionHelper.animateEntrance(categoriesContainer.getChildAt(i), index++);
            }
        }
    }

    private void setupHorizontal(int sectionId) {
        RecyclerView rv = requireView().findViewById(sectionId).findViewById(sectionRecyclerId(sectionId));
        rv.setLayoutManager(new LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false));
        rv.setNestedScrollingEnabled(false);
        rv.setHasFixedSize(true);
        rv.setItemViewCacheSize(8);
        MotionHelper.setupListAnimator(rv);
        rv.setAdapter(new TileAdapter());
    }

    private void loadCatalog() {
        loadCatalog(false);
    }

    private final Runnable installEventsListener = () -> { refreshInstalledStatesOnly(); refreshDownloadButtons(); };

    @Override public void onPause() {
        com.opensourcefinder.app.install.InstallEvents.removeListener(installEventsListener);
        stopHeroAuto();
        super.onPause();
    }

    @Override public void onResume() {
        super.onResume();
        com.opensourcefinder.app.install.InstallEvents.addListener(installEventsListener);
        refreshInstalledStatesOnly();
        refreshDownloadButtons();
        startHeroAuto();
    }

    @Override public void onHiddenChanged(boolean hidden) {
        super.onHiddenChanged(hidden);
        if (hidden && panelShown) clearSearch();
        if (hidden) stopHeroAuto();
        else startHeroAuto();
        if (!hidden) {
            refreshInstalledStatesOnly();
            refreshDownloadButtons();
        }
    }

    private void refreshInstalledStatesOnly() {
        if (!isAdded() || all.isEmpty()) return;
        final android.content.Context context = requireContext().getApplicationContext();
        executor.execute(() -> {
            java.util.Map<String, com.opensourcefinder.app.install.InstallState.Info> live = com.opensourcefinder.app.install.InstallState.readAll(context);
            boolean changed = false;
            for (ExploreApp app : all) {
                com.opensourcefinder.app.install.InstallState.Info info = live.get(app.getPackageName());
                boolean isInstalled = info != null;
                long newVersionCode = isInstalled ? info.versionCode : 0L;
                if (isInstalled != app.isInstalled() || newVersionCode != app.getInstalledVersionCode()) changed = true;
                com.opensourcefinder.app.install.InstallState.refresh(app, info);
            }
            if (!changed) return;
            ui(() -> {
                if (destroyed) return;
                if (searchAdapter != null) searchAdapter.notifyDataSetChanged();
            });
        });
    }

    private void loadCatalog(boolean refresh) {
        if (catalogLoading) {
            if (exploreRefresh != null) exploreRefresh.setRefreshing(false);
            return;
        }
        catalogLoading = true;
        final int request = ++catalogGeneration;
        if (exploreRefresh != null) exploreRefresh.setRefreshing(refresh);
        boolean firstLoad = all.isEmpty();
        if (loadingPanel != null) loadingPanel.setVisibility(firstLoad ? View.VISIBLE : View.GONE);
        if (firstLoad && exploreScroll != null) exploreScroll.setVisibility(View.INVISIBLE);
        final android.content.Context context = getContext();
        if (context == null) {
            if (exploreRefresh != null) exploreRefresh.setRefreshing(false);
            catalogLoading = false;
            return;
        }
        if (refresh) FdroidIndexManager.clearExploreCatalogCache(context);
        executor.execute(() -> {
            try {
                List<InstalledAppInfo> installed = AppScanner.listUserInstalledApps(context);
                Set<String> pkgs = new HashSet<>();
                Map<String, Long> installedVersions = new HashMap<>();
                for (InstalledAppInfo a : installed) {
                    pkgs.add(a.getPackageName());
                    installedVersions.put(a.getPackageName(), a.getVersionCode());
                }
                List<ExploreApp> catalog = new FdroidIndexManager(context).loadExploreCatalog(pkgs, null);
                for (ExploreApp app : catalog) {
                    Long versionCode = installedVersions.get(app.getPackageName());
                    boolean isInstalled = versionCode != null;
                    app.setInstalled(isInstalled);
                    app.setInstalledVersionCode(isInstalled ? versionCode : 0L);
                }
                java.util.Map<String, com.opensourcefinder.app.install.InstallState.Info> liveAll = com.opensourcefinder.app.install.InstallState.readAll(context);
                for (ExploreApp app : catalog) com.opensourcefinder.app.install.InstallState.refresh(app, liveAll.get(app.getPackageName()));
                ui(() -> {
                    catalogLoading = false;
                    if (destroyed || request != catalogGeneration) return;
                    all.clear();
                    all.addAll(stableCatalog(catalog));
                    buildExploreSections();
                    bindHomeSections();
                    if (exploreScroll != null) exploreScroll.setVisibility(View.VISIBLE);
                    if (loadingPanel != null) loadingPanel.setVisibility(View.GONE);
                    if (exploreRefresh != null) exploreRefresh.setRefreshing(false);
                    if (searchRecycler != null) searchRecycler.setVisibility(View.GONE);
                    if (catalog.isEmpty() && empty != null) {
                        empty.setText(getString(R.string.catalog_error));
                        empty.setVisibility(View.VISIBLE);
                    } else if (empty != null) {
                        empty.setVisibility(View.GONE);
                    }
                    applyFilter(lastQuery);
                });
            } catch (Exception e) {
                ui(() -> {
                    catalogLoading = false;
                    if (destroyed || request != catalogGeneration) return;
                    if (loadingPanel != null) loadingPanel.setVisibility(View.GONE);
                    if (exploreRefresh != null) exploreRefresh.setRefreshing(false);
                    if (exploreScroll != null) exploreScroll.setVisibility(View.VISIBLE);
                    Toast.makeText(requireContext(), getString(R.string.catalog_error), Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private List<ExploreApp> stableCatalog(List<ExploreApp> catalog) {
        List<ExploreApp> stable = new ArrayList<>(catalog == null
                ? Collections.emptyList() : catalog);
        stable.sort((a, b) -> {
            String an = a.getName() == null ? "" : a.getName();
            String bn = b.getName() == null ? "" : b.getName();
            int byName = an.compareToIgnoreCase(bn);
            if (byName != 0) return byName;
            String ap = a.getPackageName() == null ? "" : a.getPackageName();
            String bp = b.getPackageName() == null ? "" : b.getPackageName();
            return ap.compareToIgnoreCase(bp);
        });
        return stable;
    }

    private void buildExploreSections() {
        newest.clear();
        updated.clear();
        popular.clear();
        lumenApps.clear();
        long now = System.currentTimeMillis();
        long newestCutoff = now - 180L * 24 * 60 * 60 * 1000;
        long updatedCutoff = now - 365L * 24 * 60 * 60 * 1000;
        java.util.Calendar recentWindow = java.util.Calendar.getInstance();
        recentWindow.setTimeInMillis(now);
        recentWindow.add(java.util.Calendar.MONTH, -12);
        long recentCutoff = recentWindow.getTimeInMillis();
        for (ExploreApp app : all) {
            if (app.getAdded() >= newestCutoff) newest.add(app);
            if (app.getLastUpdated() >= updatedCutoff) updated.add(app);
            if (app.getPopularRank() != Integer.MAX_VALUE) popular.add(app);
            if (isLumenApp(app)) lumenApps.add(app);
        }
        Collections.sort(newest, (a, b) -> Long.compare(b.getAdded(), a.getAdded()));
        Collections.sort(updated, (a, b) -> Long.compare(b.getLastUpdated(), a.getLastUpdated()));
        Collections.sort(popular, (a, b) -> Integer.compare(a.getPopularRank(), b.getPopularRank()));
        Collections.sort(lumenApps, (a, b) -> {
            boolean recentA = a.getLastUpdated() > 0 && a.getLastUpdated() >= recentCutoff;
            boolean recentB = b.getLastUpdated() > 0 && b.getLastUpdated() >= recentCutoff;
            if (recentA != recentB) return recentA ? -1 : 1;
            if (recentA) {
                int byUpdateDate = Long.compare(b.getLastUpdated(), a.getLastUpdated());
                if (byUpdateDate != 0) return byUpdateDate;
            }
            int byName = String.valueOf(a.getName()).compareToIgnoreCase(String.valueOf(b.getName()));
            return byName != 0 ? byName : String.valueOf(a.getPackageName()).compareToIgnoreCase(String.valueOf(b.getPackageName()));
        });
    }

    private void bindHomeSections() {
        bindSection(R.id.sectionNew, newest);
        bindSection(R.id.sectionUpdated, updated);
        bindSection(R.id.sectionPopular, popular);
        bindSection(R.id.sectionGames, lumenApps);
        View lumenSection = requireView().findViewById(R.id.sectionGames);
        if (lumenSection != null) lumenSection.setVisibility(lumenApps.isEmpty() ? View.GONE : View.VISIBLE);
        bindCategories();
        updateHeroSlides();
        playExploreEntrance();
    }

    private boolean isLumenApp(ExploreApp app) {
        if (app == null || app.getCategories() == null) return false;
        for (String category : app.getCategories()) {
            if (category != null && category.trim().equalsIgnoreCase("lumen")) return true;
        }
        return false;
    }

    private void bindSection(int sectionId, List<ExploreApp> apps) {
        bindTiles(sectionId, slice(apps, 0, 16));
        View header = requireView().findViewById(sectionId);
        View arrow = header.findViewById(sectionArrowId(sectionId));
        if (arrow != null) {
            CharSequence title = ((TextView) header.findViewById(sectionTitleId(sectionId))).getText();
            List<ExploreApp> full = new ArrayList<>(apps);
            arrow.setOnClickListener(v -> showCategory(title.toString(), full));
        }
    }

    private List<ExploreApp> slice(List<ExploreApp> src, int start, int count) {
        List<ExploreApp> out = new ArrayList<>();
        if (src.isEmpty()) return out;
        int from = Math.min(start, src.size());
        int to = Math.min(from + count, src.size());
        if (from >= to) {
            from = 0;
            to = Math.min(count, src.size());
        }
        out.addAll(src.subList(from, to));
        return out;
    }

    @SuppressWarnings("unchecked")
    private void bindTiles(int sectionId, List<ExploreApp> apps) {
        RecyclerView rv = requireView().findViewById(sectionId).findViewById(sectionRecyclerId(sectionId));
        TileAdapter adapter = (TileAdapter) rv.getAdapter();
        if (adapter != null) adapter.submit(apps);
    }

    private int expandedGroup = -1;
    private final List<View> groupCards = new ArrayList<>();

    private static final class CategoryEntry {
        final int key;
        final String title;
        final int icon;
        final List<ExploreApp> apps = new ArrayList<>();
        CategoryEntry(int key, String title, int icon) {
            this.key = key;
            this.title = title;
            this.icon = icon;
        }
    }

    private static final class CategoryGroup {
        final int titleRes;
        final String icon;
        final int[] keys;
        final List<CategoryEntry> entries = new ArrayList<>();
        CategoryGroup(int titleRes, String icon, int... keys) {
            this.titleRes = titleRes;
            this.icon = icon;
            this.keys = keys;
        }
        boolean owns(int key) {
            for (int k : keys) if (k == key) return true;
            return false;
        }
    }

    private List<CategoryGroup> createGroups() {
        List<CategoryGroup> groups = new ArrayList<>();
        groups.add(new CategoryGroup(R.string.category_group_games, "ic_device_gamepad_2",
                R.string.search_category_action_game, R.string.search_category_board_game,
                R.string.search_category_card_game, R.string.search_category_casual_game,
                R.string.search_category_dice, R.string.search_category_educational_game,
                R.string.search_category_emulator, R.string.search_category_game_helper));
        groups.add(new CategoryGroup(R.string.category_group_social, "ic_message_circle",
                R.string.category_chats, R.string.search_category_email,
                R.string.search_category_contact, R.string.search_category_forum,
                R.string.search_category_browser, R.string.search_category_internet,
                R.string.search_category_connectivity, R.string.search_category_cast));
        groups.add(new CategoryGroup(R.string.category_group_tools, "ic_tool",
                R.string.category_stores, R.string.search_category_app_manager,
                R.string.search_category_battery, R.string.search_category_calculator,
                R.string.search_category_alarm_clock, R.string.search_category_clock,
                R.string.search_category_flashlight, R.string.search_category_file_manager,
                R.string.search_category_download));
        groups.add(new CategoryGroup(R.string.category_group_media, "ic_palette",
                R.string.search_category_camera, R.string.search_category_gallery,
                R.string.search_category_graphics, R.string.search_category_draw,
                R.string.search_category_icon_pack, R.string.search_category_ebook_reader));
        groups.add(new CategoryGroup(R.string.category_group_life, "ic_target",
                R.string.search_category_bookmark, R.string.search_category_calendar,
                R.string.search_category_diet, R.string.search_category_habit_tracker,
                R.string.search_category_health_manager, R.string.search_category_finance_manager));
        groups.add(new CategoryGroup(R.string.category_group_security_dev, "ic_shield",
                R.string.category_ai, R.string.search_category_development,
                R.string.search_category_code_forge, R.string.search_category_firewall,
                R.string.search_category_dns_hosts, R.string.search_category_file_encryption,
                R.string.search_category_file_transfer, R.string.search_category_cloud_storage));
        return groups;
    }

    private void bindCategories() {
        if (categoriesContainer == null) return;
        categoriesContainer.removeAllViews();
        groupCards.clear();

        Context ctx = requireContext();
        List<CategoryEntry> primary = new ArrayList<>();
        CategoryEntry ai = new CategoryEntry(R.string.category_ai, getString(R.string.category_ai), TablerIconRes.get(ctx, "ic_sparkles"));
        CategoryEntry chats = new CategoryEntry(R.string.category_chats, getString(R.string.category_chats), TablerIconRes.get(ctx, "ic_message"));
        CategoryEntry stores = new CategoryEntry(R.string.category_stores, getString(R.string.category_stores), TablerIconRes.get(ctx, "ic_building_store"));
        primary.add(ai);
        primary.add(chats);
        primary.add(stores);

        List<CategoryEntry> extra = new ArrayList<>();
        List<String[]> extraKeywords = new ArrayList<>();
        for (SearchActivity.SearchCategory category : SearchActivity.SEARCH_CATEGORIES) {
            if (category.titleRes == R.string.search_category_ai_chat
                    || category.titleRes == R.string.search_category_app_store) continue;
            extra.add(new CategoryEntry(category.titleRes, getString(category.titleRes), TablerIconRes.get(ctx, category.icon)));
            extraKeywords.add(category.keywords);
        }

        for (ExploreApp app : all) {
            String text = appSearchText(app);
            if (isAiApp(app)) ai.apps.add(app);
            if (isChatApp(app)) chats.apps.add(app);
            if (isStoreApp(app)) stores.apps.add(app);
            for (int i = 0; i < extra.size(); i++) {
                if (matchesAny(text, extraKeywords.get(i))) extra.get(i).apps.add(app);
            }
        }

        List<CategoryEntry> entries = new ArrayList<>();
        for (CategoryEntry entry : primary) if (!entry.apps.isEmpty()) entries.add(entry);
        for (CategoryEntry entry : extra) if (!entry.apps.isEmpty()) entries.add(entry);
        Collections.sort(entries, (x, y) -> Integer.compare(y.apps.size(), x.apps.size()));
        flatCategories.clear();
        flatCategories.addAll(entries);

        List<CategoryGroup> groups = createGroups();
        CategoryGroup fallbackGroup = groups.get(groups.size() - 1);
        for (CategoryEntry entry : entries) {
            CategoryGroup target = fallbackGroup;
            for (CategoryGroup group : groups) {
                if (group.owns(entry.key)) {
                    target = group;
                    break;
                }
            }
            target.entries.add(entry);
        }

        LayoutInflater inflater = LayoutInflater.from(ctx);
        for (CategoryGroup group : groups) {
            if (group.entries.isEmpty()) continue;
            final int index = groupCards.size();
            View card = inflater.inflate(R.layout.item_category_group, categoriesContainer, false);
            ((ImageView) card.findViewById(R.id.groupIcon)).setImageResource(TablerIconRes.get(ctx, group.icon));
            ((TextView) card.findViewById(R.id.groupTitle)).setText(getString(group.titleRes));
            Set<ExploreApp> unique = new HashSet<>();
            for (CategoryEntry entry : group.entries) unique.addAll(entry.apps);
            ((TextView) card.findViewById(R.id.groupMeta)).setText(
                    getString(R.string.category_group_meta, group.entries.size(), unique.size()));

            ViewGroup content = card.findViewById(R.id.groupContent);
            ImageView chevron = card.findViewById(R.id.groupChevron);
            for (CategoryEntry entry : group.entries) {
                View row = inflater.inflate(R.layout.item_category_sub, content, false);
                if (entry.icon != 0) ((ImageView) row.findViewById(R.id.subIcon)).setImageResource(entry.icon);
                ((TextView) row.findViewById(R.id.subTitle)).setText(entry.title);
                ((TextView) row.findViewById(R.id.subCount)).setText(String.valueOf(entry.apps.size()));
                MotionHelper.attachPressScale(row);
                row.setOnClickListener(v -> showCategory(entry.title, entry.apps));
                content.addView(row);
            }

            boolean open = index == expandedGroup;
            content.setVisibility(open ? View.VISIBLE : View.GONE);
            chevron.setRotation(open ? 180f : 0f);
            View header = card.findViewById(R.id.groupHeader);
            MotionHelper.attachPressScale(header);
            header.setOnClickListener(v -> toggleGroup(index));
            groupCards.add(card);
            categoriesContainer.addView(card);
        }
        if (expandedGroup >= groupCards.size()) expandedGroup = -1;
    }

    private void toggleGroup(int index) {
        if (index < 0 || index >= groupCards.size()) return;
        int previous = expandedGroup;
        boolean expand = previous != index;
        expandedGroup = expand ? index : -1;
        if (previous >= 0 && previous != index) setGroupExpanded(previous, false);
        setGroupExpanded(index, expand);
        if (expand) {
            final View card = groupCards.get(index);
            long delay = MotionHelper.getDuration(requireContext(), 220, 320) + 40L;
            card.postDelayed(() -> {
                if (!isAdded() || expandedGroup != index) return;
                card.requestRectangleOnScreen(new android.graphics.Rect(0, 0, card.getWidth(), card.getHeight()), false);
            }, delay);
        }
    }

    private void setGroupExpanded(int index, boolean expand) {
        if (index < 0 || index >= groupCards.size()) return;
        View card = groupCards.get(index);
        AccordionHelper.setExpanded(categoriesContainer, card.findViewById(R.id.groupContent),
                (ImageView) card.findViewById(R.id.groupChevron), expand, true);
    }

    private boolean matchesAny(String value, String... keywords) {
        if (value == null || value.isEmpty()) return false;
        String normalized = value.toLowerCase(Locale.ROOT);
        for (String keyword : keywords) {
            if (normalized.contains(keyword)) return true;
        }
        return false;
    }

    private String appSearchText(ExploreApp app) {
        if (app == null) return "";
        StringBuilder text = new StringBuilder();
        text.append(' ').append(String.valueOf(app.getName()));
        text.append(' ').append(String.valueOf(app.getPackageName()));
        text.append(' ').append(String.valueOf(app.getSummary()));
        if (app.getCategories() != null) {
            for (String category : app.getCategories()) text.append(' ').append(String.valueOf(category));
        }
        return text.toString().toLowerCase(Locale.ROOT);
    }

    private boolean isAiApp(ExploreApp app) {
        String text = appSearchText(app);
        return matchesAny(text,
                "artificial intelligence", "machine learning", "ai assistant", "ai chat",
                "large language model", "language model", "llm", "chatgpt", "openai",
                "ollama", "stable diffusion", "generative ai", "generative artificial intelligence");
    }

    private boolean isChatApp(ExploreApp app) {
        String text = appSearchText(app);
        return matchesAny(text,
                "chat", "messaging", "instant messaging", "matrix", "xmpp", "irc",
                "signal", "telegram", "element", "conversations", "messenger", "jabber");
    }

    private boolean isStoreApp(ExploreApp app) {
        String text = appSearchText(app);
        return matchesAny(text,
                "app store", "apps store", "software store", "package manager",
                "application manager", "f-droid", "fdroid", "aurora store", "droid-ify",
                "droidify", "obtainium", "app manager", "repository manager");
    }

    private void showCategory(String title, List<ExploreApp> apps) {
        filterGeneration++;
        activeCategoryApps = apps == null ? new ArrayList<>() : new ArrayList<>(apps);
        lastQuery = "";
        setCategoryHeader(title);
        toolbar.setTitle("");
        toolbar.setNavigationIcon(com.opensourcefinder.app.ui.TablerIconRes.get(requireContext(), "ic_arrow_back"));
        toolbar.setNavigationIconTint(com.google.android.material.color.MaterialColors.getColor(toolbar, com.google.android.material.R.attr.colorOnSurface));
        toolbar.setNavigationOnClickListener(v -> exitCategory());
        categoryBackCallback.setEnabled(true);
        showSearchResults(activeCategoryApps, true);
    }

    private void setCategoryHeader(@Nullable String categoryTitle) {
        if (toolbar == null) return;
        View logo = toolbar.findViewById(R.id.exploreLogo);
        View row = toolbar.findViewById(R.id.exploreHeaderRow);
        float density = getResources().getDisplayMetrics().density;
        boolean category = categoryTitle != null;
        if (logo != null) logo.setVisibility(category ? View.GONE : View.VISIBLE);
        if (storeTitle != null) {
            storeTitle.setText(category ? categoryTitle : getString(R.string.open_store_title));
            storeTitle.setVisibility(View.VISIBLE);
            ViewGroup.MarginLayoutParams titleParams = (ViewGroup.MarginLayoutParams) storeTitle.getLayoutParams();
            titleParams.setMarginStart(Math.round((category ? 0f : 10f) * density));
            storeTitle.setLayoutParams(titleParams);
            storeTitle.setMaxWidth(Math.round((category ? 176f : 150f) * density));
        }
        if (row != null && row.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) row.getLayoutParams();
            params.setMarginStart(Math.round((category ? 0f : 12f) * density));
            row.setLayoutParams(params);
        }
    }

    public void resetToInitialState() {
        if (!isAdded() || root == null) return;
        hideSearchPanel(false);
        if (searchRecycler != null && searchRecycler.getVisibility() == View.VISIBLE
                || activeCategoryApps != null) {
            exitCategory();
        }
        if (exploreScroll instanceof androidx.core.widget.NestedScrollView) ((androidx.core.widget.NestedScrollView) exploreScroll).smoothScrollTo(0, 0);
        if (categoriesContainer != null) categoriesContainer.requestFocus();
    }

    private void exitCategory() {
        filterGeneration++;
        hideCategoryLoading();
        activeCategoryApps = null;
        toolbar.setTitle("");
        toolbar.setNavigationIcon(null);
        toolbar.setNavigationOnClickListener(null);
        setCategoryHeader(null);
        if (searchInput != null && searchInput.getText() != null && searchInput.getText().length() > 0) searchInput.setText("");
        updateBackState();
        clearSearchList();
        showHomeContent();
    }

    private void showHomeContent() {
        crossfade(searchRecycler, exploreScroll);
        empty.setVisibility(View.GONE);
    }

    private void showSearchResults(List<ExploreApp> results, boolean resetPosition) {
        if (resetPosition) {
            clearSearchList();
        }
        if (resetPosition && searchRecycler != null) {
            searchRecycler.scrollToPosition(0);
        }
        List<ExploreApp> snapshot = results == null ? new ArrayList<>() : new ArrayList<>(results);
        final long submitGeneration = filterGeneration;
        searchAdapter.submitList(snapshot, () -> {
            if (destroyed || submitGeneration != filterGeneration) return;
            if (!resetPosition && searchRecycler != null) {
                searchRecycler.stopScroll();
                searchRecycler.scrollToPosition(0);
            }
            if (resetPosition && searchRecycler != null) {
                searchRecycler.stopScroll();
                searchRecycler.scrollToPosition(0);
                searchRecycler.post(() -> {
                    if (destroyed || submitGeneration != filterGeneration) return;
                    searchRecycler.scrollToPosition(0);
                    searchRecycler.setAlpha(1f);
                    searchRecycler.setItemAnimator(searchItemAnimator);
                    hideCategoryLoading();
                });
            }
        });
        crossfade(exploreScroll, searchRecycler);
        empty.bringToFront();
        empty.setVisibility(snapshot.isEmpty() ? View.VISIBLE : View.GONE);
        if (resetPosition) showCategoryLoading();
    }

    private void clearSearchList() {
        if (searchRecycler == null) return;
        searchRecycler.stopScroll();
        searchRecycler.setItemAnimator(null);
        searchAdapter = new ExploreAdapter();
        searchRecycler.setAdapter(searchAdapter);
        searchRecycler.scrollToPosition(0);
        searchRecycler.setAlpha(1f);
        searchRecycler.setItemAnimator(searchItemAnimator);
        searchRecycler.setVisibility(View.GONE);
    }

    private void showCategoryLoading() {
        if (loadingPanel == null) return;
        loadingPanel.setVisibility(View.VISIBLE);
        loadingPanel.bringToFront();
        View indicator = loadingPanel.findViewById(R.id.exploreLoadingIndicator);
        if (indicator instanceof com.google.android.material.loadingindicator.LoadingIndicator) {
            ((com.google.android.material.loadingindicator.LoadingIndicator) indicator).show();
        }
    }

    private void hideCategoryLoading() {
        if (loadingPanel == null) return;
        View indicator = loadingPanel.findViewById(R.id.exploreLoadingIndicator);
        if (indicator instanceof com.google.android.material.loadingindicator.LoadingIndicator) {
            ((com.google.android.material.loadingindicator.LoadingIndicator) indicator).hide();
        }
        loadingPanel.setVisibility(View.GONE);
    }

    private void crossfade(View outView, View inView) {
        if (inView.getVisibility() == View.VISIBLE && outView.getVisibility() != View.VISIBLE) {
            return;
        }

        ViewGroup parent = outView.getParent() instanceof ViewGroup
                ? (ViewGroup) outView.getParent() : null;
        if (parent != null) {
            android.transition.TransitionManager.endTransitions(parent);
            com.google.android.material.transition.platform.MaterialFadeThrough transition =
                    new com.google.android.material.transition.platform.MaterialFadeThrough();
            transition.setDuration(MotionHelper.getDuration(requireContext(), 160, 220));
            transition.setInterpolator(MotionHelper.getInterpolator(requireContext()));
            android.transition.TransitionManager.beginDelayedTransition(parent, transition);
        }
        outView.setVisibility(View.GONE);
        inView.setVisibility(View.VISIBLE);
        inView.bringToFront();
    }

    private void applyFilter(String q) {
        if (destroyed) return;
        if (activeCategoryApps != null) {
            searchRecycler.setAlpha(1f);
            searchRecycler.setItemAnimator(searchItemAnimator);
        }
        hideCategoryLoading();
        final long requestGeneration = ++filterGeneration;
        lastQuery = q == null ? "" : q;
        final String query = lastQuery.trim().toLowerCase(Locale.ROOT);
        final List<ExploreApp> base = activeCategoryApps != null ? new ArrayList<>(activeCategoryApps) : new ArrayList<>(all);
        if (query.isEmpty()) {
            if (activeCategoryApps != null) {
                showSearchResults(base, false);
            } else {
                showHomeContent();
            }
            return;
        }
        final String searchText = lastQuery;
        executor.execute(() -> {
            List<ExploreApp> next;
            try {
                next = fuzzy.search(base, searchText);
            } catch (Throwable error) {
                next = new ArrayList<>();
                for (ExploreApp app : base) {
                    if (app != null && matches(app, query)) next.add(app);
                }
            }
            final List<ExploreApp> results = next;
            ui(() -> {
                if (requestGeneration != filterGeneration || !query.equals(lastQuery.trim().toLowerCase(Locale.ROOT))) return;
                showSearchResults(results, false);
            });
        });
    }

    private static boolean matches(ExploreApp app, String query) {
        return (app.getName() != null && app.getName().toLowerCase(Locale.ROOT).contains(query))
                || (app.getPackageName() != null && app.getPackageName().toLowerCase(Locale.ROOT).contains(query))
                || (app.getSummary() != null && app.getSummary().toLowerCase(Locale.ROOT).contains(query));
    }

    private void openDetail(ExploreApp app) {
        Intent i = new Intent(requireContext(), ExploreDetailActivity.class);
        i.putExtra(ExploreDetailActivity.EXTRA_EXPLORE_APP, app);
        startActivity(i);
    }

    private void startDownload(ExploreApp app) {
        if (app.isGithubRelease() && app.getDownloadUrl() == null) {
            openDetail(app);
            return;
        }
        if (app.getDownloadUrl() == null) {
            Toast.makeText(requireContext(), getString(R.string.download_link_missing), Toast.LENGTH_SHORT).show();
            return;
        }
        boolean alreadyTracked = false;
        for (MatchedApp existing : MatchStore.get(requireContext())) {
            if (app.getPackageName().equals(existing.getPackageName())) { alreadyTracked = true; break; }
        }
        MatchedApp match = new MatchedApp();
        match.setPackageName(app.getPackageName());
        match.setAppLabel(app.getName() != null ? app.getName() : app.getPackageName());
        match.setLatestTag(app.getLatestVersionName());
        match.setLatestVersionCode(app.getLatestVersionCode());
        match.setDownloadUrl(app.getDownloadUrl());
        match.setIconUrl(app.getIconUrl());
        match.setSourceUrl(app.getSourceUrl());
        match.setSourceType("fdroid");
        match.setOrigin("manual");
        match.setDescription(app.getDescription() != null ? app.getDescription() : app.getSummary());
        match.setNotInstalled(!app.isInstalled());
        match.setUpdateAvailable(com.opensourcefinder.app.install.InstallState.ui(app) != com.opensourcefinder.app.install.InstallState.Ui.UP_TO_DATE);
        MatchStore.upsert(requireContext(), match);
        String fileName = (app.getName() != null ? app.getName() : app.getPackageName())
                + "-" + (app.getLatestVersionName() != null ? app.getLatestVersionName() : "latest") + ".apk";
        DownloadTracker.get().start(requireContext(), app.getPackageName(), app.getDownloadUrl(), fileName, new DownloadTracker.Listener() {
            @Override public void onProgress(DownloadTracker.Entry entry) {
                        ui(() -> { if (searchAdapter != null) searchAdapter.notifyDataSetChanged(); });
                    }
            @Override public void onCompleted(DownloadTracker.Entry entry) {
                ui(() -> {
                    Toast.makeText(requireContext(), R.string.download_complete, Toast.LENGTH_SHORT).show();
                    if (searchAdapter != null) searchAdapter.notifyDataSetChanged();
                });
            }
            @Override public void onFailed(DownloadTracker.Entry entry) {
                ui(() -> {
                    Toast.makeText(requireContext(), R.string.download_failed, Toast.LENGTH_LONG).show();
                    if (searchAdapter != null) searchAdapter.notifyDataSetChanged();
                });
            }
            @Override public void onCancelled(DownloadTracker.Entry entry) {
                ui(() -> { if (searchAdapter != null) searchAdapter.notifyDataSetChanged(); });
            }
        }, app.getIconUrl(), app.getApkSize());
        if (!alreadyTracked) DownloadTracker.get().markHomePlaceholderOwned(app.getPackageName());
        Toast.makeText(requireContext(), getString(R.string.added_to_main_download_started), Toast.LENGTH_SHORT).show();
    }

    private void applyTileSize(ViewGroup parent, View tile) {
        android.content.res.Resources res = parent.getResources();
        float density = res.getDisplayMetrics().density;
        int width = parent.getMeasuredWidth() > 0 ? parent.getMeasuredWidth()
                : res.getDisplayMetrics().widthPixels - Math.round(24f * density);
        int available = width - parent.getPaddingLeft();
        int minWidth = res.getDimensionPixelSize(R.dimen.explore_tile_min_width);
        int count = Math.max(2, (int) Math.floor(available / (float) minWidth - 0.5f));
        int tileWidth = Math.round(available / (count + 0.5f));
        int iconMin = res.getDimensionPixelSize(R.dimen.explore_tile_icon_min);
        int iconMax = res.getDimensionPixelSize(R.dimen.explore_tile_icon_max);
        int icon = Math.max(iconMin, Math.min(iconMax, tileWidth - Math.round(20f * density)));
        ViewGroup.LayoutParams params = tile.getLayoutParams();
        params.width = tileWidth;
        tile.setLayoutParams(params);
        View iconView = tile.findViewById(R.id.tileIcon);
        View frame = (View) iconView.getParent();
        ViewGroup.LayoutParams frameParams = frame.getLayoutParams();
        frameParams.width = icon;
        frameParams.height = icon;
        frame.setLayoutParams(frameParams);
    }

    private static final class HeroSlide {
        final ExploreApp app;
        final String title;
        final String subtitle;
        HeroSlide(ExploreApp app, String title, String subtitle) {
            this.app = app;
            this.title = title;
            this.subtitle = subtitle;
        }
    }

    private void setupHero(View view) {
        heroPager = view.findViewById(R.id.exploreHeroPager);
        heroDots = view.findViewById(R.id.exploreHeroDots);
        if (heroPager == null) return;
        heroAdapter = new HeroAdapter();
        heroPager.setAdapter(heroAdapter);
        heroPager.setOffscreenPageLimit(1);
        heroPager.setClipChildren(false);
        View pagerList = heroPager.getChildAt(0);
        if (pagerList instanceof RecyclerView) {
            ((RecyclerView) pagerList).setClipChildren(false);
            ((RecyclerView) pagerList).setClipToPadding(false);
        }
        if (AppPreferences.isReduceMotion(requireContext())) {
            heroPager.setPageTransformer((page, position) -> page.setAlpha(1f - Math.min(1f, Math.abs(position))));
        } else {
            heroPager.setPageTransformer(this::transformHeroPage);
        }
        heroPageCallback = new androidx.viewpager2.widget.ViewPager2.OnPageChangeCallback() {
            @Override public void onPageSelected(int position) {
                updateHeroDots(position);
            }

            @Override public void onPageScrollStateChanged(int state) {
                if (state == androidx.viewpager2.widget.ViewPager2.SCROLL_STATE_DRAGGING && !heroPager.isFakeDragging()) stopHeroAuto();
                else if (state == androidx.viewpager2.widget.ViewPager2.SCROLL_STATE_IDLE) startHeroAuto();
            }
        };
        heroPager.registerOnPageChangeCallback(heroPageCallback);
        updateHeroSlides();
    }

    private void startHeroAuto() {
        heroHandler.removeCallbacks(heroAuto);
        if (heroDotProgress != null) heroDotProgress.cancel();
        if (heroPager == null || heroAdapter == null || !isAdded() || isHidden()) return;
        if (AppPreferences.isReduceMotion(requireContext()) || heroAdapter.getItemCount() < 2) return;
        heroHandler.postDelayed(heroAuto, HERO_INTERVAL_MS);
        runHeroDotProgress();
    }

    private void stopHeroAuto() {
        heroHandler.removeCallbacks(heroAuto);
        if (heroScroll != null) heroScroll.cancel();
        if (heroDotProgress != null) heroDotProgress.cancel();
        HeroDot dot = heroDotAt(heroSelected);
        if (dot != null) dot.setProgress(1f);
    }

    @Nullable
    private HeroDot heroDotAt(int index) {
        if (heroDots == null || index < 0 || index >= heroDots.getChildCount()) return null;
        View child = heroDots.getChildAt(index);
        return child instanceof HeroDot ? (HeroDot) child : null;
    }

    private void runHeroDotProgress() {
        HeroDot dot = heroDotAt(heroSelected);
        if (dot == null) return;
        dot.setProgress(0f);
        heroDotProgress = ValueAnimator.ofFloat(0f, 1f);
        heroDotProgress.setDuration(HERO_INTERVAL_MS);
        heroDotProgress.setInterpolator(new android.view.animation.LinearInterpolator());
        heroDotProgress.addUpdateListener(a -> dot.setProgress((float) a.getAnimatedValue()));
        heroDotProgress.start();
    }

    private static boolean heroFakeDragFlipped;

    private static android.view.animation.Interpolator heroInterpolator() {
        return new android.view.animation.PathInterpolator(0.3f, 0f, 0f, 1f);
    }

    private void scrollHeroTo(final int target) {
        if (heroPager == null) return;
        final int current = heroPager.getCurrentItem();
        int pageSize = heroPager.getWidth();
        if (target == current || pageSize <= 0) return;
        if (!heroPager.beginFakeDrag()) {
            heroPager.setCurrentItem(target, true);
            return;
        }
        boolean rtl = heroPager.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        float sign = (rtl ^ heroFakeDragFlipped) ? -1f : 1f;
        final float total = sign * (current - target) * (float) pageSize;
        updateHeroDots(target);
        final float[] applied = {0f};
        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(Math.min(1400L, HERO_SCROLL_MS + 220L * (Math.abs(target - current) - 1)));
        animator.setInterpolator(heroInterpolator());
        animator.addUpdateListener(a -> {
            if (heroPager == null || !heroPager.isFakeDragging()) return;
            float now = total * (float) a.getAnimatedValue();
            heroPager.fakeDragBy(now - applied[0]);
            applied[0] = now;
        });
        final boolean[] cancelled = {false};
        animator.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationCancel(Animator a) {
                cancelled[0] = true;
            }

            @Override public void onAnimationEnd(Animator a) {
                if (heroPager != null && heroPager.isFakeDragging()) heroPager.endFakeDrag();
                if (heroScroll == a) heroScroll = null;
                if (!cancelled[0]) verifyHeroScroll(target);
            }
        });
        heroScroll = animator;
        animator.start();
    }

    private void verifyHeroScroll(final int target) {
        heroHandler.postDelayed(() -> {
            if (heroPager == null || !isAdded() || isHidden()) return;
            if (heroPager.getCurrentItem() == target || heroPager.isFakeDragging()) return;
            if (heroPager.getScrollState() != androidx.viewpager2.widget.ViewPager2.SCROLL_STATE_IDLE) return;
            heroFakeDragFlipped = !heroFakeDragFlipped;
            heroPager.setCurrentItem(target, true);
        }, 700L);
    }

    private void transformHeroPage(@NonNull View page, float position) {
        float abs = Math.min(1f, Math.abs(position));
        float width = page.getWidth();
        page.setRotationY(0f);
        page.setScaleX(1f);
        page.setScaleY(1f);
        page.setPivotX(width / 2f);
        page.setPivotY(page.getHeight() / 2f);
        page.setAlpha(1f - 0.45f * abs);
        View icon = page.findViewById(R.id.heroSlideIcon);
        View title = page.findViewById(R.id.heroSlideTitle);
        View subtitle = page.findViewById(R.id.heroSlideSubtitle);
        View circleA = page.findViewById(R.id.heroSlideCircleA);
        View circleB = page.findViewById(R.id.heroSlideCircleB);
        if (icon != null) {
            icon.setTranslationX(-position * width * 0.12f);
            icon.setRotation(0f);
            icon.setScaleX(1f - 0.18f * abs);
            icon.setScaleY(1f - 0.18f * abs);
        }
        if (title != null) {
            title.setTranslationX(position * width * 0.1f);
            title.setAlpha(1f - 0.6f * abs);
        }
        if (subtitle != null) {
            subtitle.setTranslationX(position * width * 0.16f);
            subtitle.setAlpha((1f - 0.6f * abs) * 0.9f);
        }
        if (circleA != null) {
            circleA.setTranslationX(position * width * 0.25f);
            circleA.setRotation(0f);
            circleA.setScaleX(1f + 0.15f * abs);
            circleA.setScaleY(1f + 0.15f * abs);
        }
        if (circleB != null) {
            circleB.setTranslationX(-position * width * 0.15f);
            circleB.setTranslationY(0f);
            circleB.setScaleX(1f + 0.2f * abs);
            circleB.setScaleY(1f + 0.2f * abs);
        }
    }

    @Nullable
    private ExploreApp findLumenApp(String token) {
        ExploreApp match = findAppByToken(lumenApps, token);
        if (match != null) return match;
        // Some Lumen apps (for example GhostIde) are published without the "Lumen" category,
        // so fall back to the whole catalog instead of silently dropping their slide.
        List<ExploreApp> own = new ArrayList<>();
        for (ExploreApp app : all) {
            String source = app.getSourceUrl() == null ? "" : app.getSourceUrl().toLowerCase(Locale.ROOT);
            if (source.contains("github.com/deepcodecreate/")) own.add(app);
        }
        return findAppByToken(own, token);
    }

    @Nullable
    private static ExploreApp findAppByToken(List<ExploreApp> apps, String token) {
        for (ExploreApp app : apps) {
            String name = app.getName() == null ? "" : app.getName().toLowerCase(Locale.ROOT);
            String pkg = app.getPackageName() == null ? "" : app.getPackageName().toLowerCase(Locale.ROOT);
            if (name.contains(token) || pkg.contains(token)) return app;
        }
        return null;
    }

    private void updateHeroSlides() {
        if (heroAdapter == null || !isAdded()) return;
        List<HeroSlide> slides = new ArrayList<>();
        String count = all.isEmpty() ? "" : getString(R.string.apps_found, all.size());
        slides.add(new HeroSlide(null, getString(R.string.lumen_store_tagline), count));
        String[] tokens = {"terbian", "kernel", "ghostide"};
        int[] summaries = {R.string.hero_terbian_summary, R.string.hero_kernel_summary, R.string.hero_ghostide_summary};
        for (int i = 0; i < tokens.length; i++) {
            ExploreApp match = findLumenApp(tokens[i]);
            if (match != null) slides.add(new HeroSlide(match, match.getName(), getString(summaries[i])));
        }
        heroAdapter.submit(slides);
        buildHeroDots(slides.size());
        startHeroAuto();
    }

    private static final class HeroDot extends View {
        private final android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.RectF rect = new android.graphics.RectF();
        private int color;
        private float progress;

        HeroDot(android.content.Context context, int color) {
            super(context);
            this.color = color;
        }

        void setProgress(float value) {
            progress = value;
            invalidate();
        }

        float getProgress() {
            return progress;
        }

        @Override protected void onDraw(android.graphics.Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            float r = h / 2f;
            paint.setColor(androidx.core.graphics.ColorUtils.setAlphaComponent(color, 80));
            rect.set(0f, 0f, w, h);
            canvas.drawRoundRect(rect, r, r, paint);
            if (progress <= 0f) return;
            float fill = Math.max(h, w * Math.min(1f, progress));
            boolean rtl = getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
            paint.setColor(androidx.core.graphics.ColorUtils.setAlphaComponent(color, 235));
            rect.set(rtl ? w - fill : 0f, 0f, rtl ? w : fill, h);
            canvas.drawRoundRect(rect, r, r, paint);
        }
    }

    private void buildHeroDots(int count) {
        if (heroDots == null) return;
        heroDots.removeAllViews();
        heroDots.setVisibility(count > 1 ? View.VISIBLE : View.GONE);
        float density = getResources().getDisplayMetrics().density;
        int base = com.google.android.material.color.MaterialColors.getColor(heroDots,
                com.google.android.material.R.attr.colorOnSurface, android.graphics.Color.GRAY);
        heroSelected = heroPager == null ? 0 : Math.min(heroPager.getCurrentItem(), Math.max(0, count - 1));
        for (int i = 0; i < count; i++) {
            HeroDot dot = new HeroDot(requireContext(), base);
            boolean on = i == heroSelected;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Math.round((on ? 24 : 6) * density), Math.round(6 * density));
            lp.setMarginStart(Math.round(3 * density));
            lp.setMarginEnd(Math.round(3 * density));
            dot.setLayoutParams(lp);
            dot.setProgress(on ? 1f : 0f);
            heroDots.addView(dot);
        }
    }

    private void updateHeroDots(int selected) {
        if (heroDots == null) return;
        float density = getResources().getDisplayMetrics().density;
        boolean animate = !AppPreferences.isReduceMotion(requireContext());
        boolean filling = animate && heroDots.getChildCount() > 1;
        heroSelected = selected;
        for (int i = 0; i < heroDots.getChildCount(); i++) {
            View child = heroDots.getChildAt(i);
            if (!(child instanceof HeroDot)) continue;
            final HeroDot dot = (HeroDot) child;
            final boolean on = i == selected;
            final float from = dot.getProgress();
            if (on) dot.setProgress(filling ? 0f : 1f);
            final int to = Math.round((on ? 24 : 6) * density);
            final ViewGroup.LayoutParams lp = dot.getLayoutParams();
            if (lp.width == to) {
                if (!on) dot.setProgress(0f);
                continue;
            }
            Object running = dot.getTag();
            if (running instanceof ValueAnimator) ((ValueAnimator) running).cancel();
            if (!animate) {
                lp.width = to;
                dot.setLayoutParams(lp);
                if (!on) dot.setProgress(0f);
                continue;
            }
            ValueAnimator widthAnim = ValueAnimator.ofInt(lp.width, to);
            widthAnim.setDuration(HERO_SCROLL_MS);
            widthAnim.setInterpolator(heroInterpolator());
            widthAnim.addUpdateListener(a -> {
                lp.width = Math.max(Math.round(4 * density), (int) a.getAnimatedValue());
                dot.setLayoutParams(lp);
                if (!on) dot.setProgress(from * (1f - a.getAnimatedFraction()));
            });
            dot.setTag(widthAnim);
            widthAnim.start();
        }
    }

    private static int dominantColor(android.graphics.Bitmap bitmap) {
        int w = bitmap.getWidth();
        int h = bitmap.getHeight();
        if (w <= 0 || h <= 0) return 0;
        int[] pixels = new int[w * h];
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h);
        float[] score = new float[12];
        long[] r = new long[12];
        long[] g = new long[12];
        long[] b = new long[12];
        int[] n = new int[12];
        float[] hsv = new float[3];
        long ar = 0, ag = 0, ab = 0;
        int an = 0;
        for (int px : pixels) {
            if (android.graphics.Color.alpha(px) < 128) continue;
            int pr = android.graphics.Color.red(px);
            int pg = android.graphics.Color.green(px);
            int pb = android.graphics.Color.blue(px);
            ar += pr;
            ag += pg;
            ab += pb;
            an++;
            android.graphics.Color.RGBToHSV(pr, pg, pb, hsv);
            if (hsv[1] < 0.15f || hsv[2] < 0.15f) continue;
            int bucket = Math.min(11, (int) (hsv[0] / 30f));
            score[bucket] += hsv[1] * hsv[2];
            r[bucket] += pr;
            g[bucket] += pg;
            b[bucket] += pb;
            n[bucket]++;
        }
        int best = -1;
        for (int i = 0; i < 12; i++) {
            if (n[i] > 0 && (best < 0 || score[i] > score[best])) best = i;
        }
        if (best >= 0) return android.graphics.Color.rgb((int) (r[best] / n[best]), (int) (g[best] / n[best]), (int) (b[best] / n[best]));
        if (an > 0) return android.graphics.Color.rgb((int) (ar / an), (int) (ag / an), (int) (ab / an));
        return 0;
    }

    private class HeroAdapter extends RecyclerView.Adapter<HeroAdapter.VH> {
        private final List<HeroSlide> items = new ArrayList<>();

        void submit(List<HeroSlide> next) {
            items.clear();
            items.addAll(next);
            notifyDataSetChanged();
        }

        @NonNull @Override public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_explore_hero_slide, parent, false);
            return new VH(v);
        }

        @Override public void onBindViewHolder(@NonNull VH h, int position) {
            HeroSlide slide = items.get(position);
            h.title.setText(slide.title);
            h.subtitle.setText(slide.subtitle);
            h.subtitle.setVisibility(slide.subtitle == null || slide.subtitle.isEmpty() ? View.GONE : View.VISIBLE);
            float density = getResources().getDisplayMetrics().density;
            if (slide.app == null) {
                h.card.setTag(null);
                h.card.setOnClickListener(null);
                h.card.setClickable(false);
                int container = com.google.android.material.color.MaterialColors.getColor(h.card,
                        com.google.android.material.R.attr.colorPrimaryContainer, android.graphics.Color.GRAY);
                int onContainer = com.google.android.material.color.MaterialColors.getColor(h.card,
                        com.google.android.material.R.attr.colorOnPrimaryContainer, android.graphics.Color.WHITE);
                paint(h, container, onContainer);
                int pad = Math.round(16 * density);
                h.icon.setPadding(pad, pad, pad, pad);
                h.icon.setImageResource(R.drawable.ic_compass);
                h.icon.setImageTintList(android.content.res.ColorStateList.valueOf(onContainer));
                android.graphics.drawable.GradientDrawable ring = new android.graphics.drawable.GradientDrawable();
                ring.setShape(android.graphics.drawable.GradientDrawable.OVAL);
                ring.setColor(androidx.core.graphics.ColorUtils.setAlphaComponent(onContainer, 36));
                h.icon.setBackground(ring);
                return;
            }
            final String url = slide.app.getIconUrl();
            h.card.setTag(url);
            h.card.setClickable(true);
            h.card.setOnClickListener(v -> openDetail(slide.app));
            h.icon.setPadding(0, 0, 0, 0);
            h.icon.setImageTintList(null);
            h.icon.setBackground(null);
            IconShapeHelper.apply(h.icon);
            if (url != null) IconLoader.load(h.icon, url, iconOptions);
            else h.icon.setImageDrawable(IconLoader.empty(requireContext()));
            Integer cached = url == null ? null : heroColors.get(url);
            if (cached != null) {
                applyDominant(h, cached);
                return;
            }
            int container = com.google.android.material.color.MaterialColors.getColor(h.card,
                    com.google.android.material.R.attr.colorPrimaryContainer, android.graphics.Color.GRAY);
            int onContainer = com.google.android.material.color.MaterialColors.getColor(h.card,
                    com.google.android.material.R.attr.colorOnPrimaryContainer, android.graphics.Color.WHITE);
            paint(h, container, onContainer);
            if (url == null) return;
            Glide.with(h.icon).asBitmap().load(url).disallowHardwareConfig().override(48, 48)
                    .into(new CustomTarget<android.graphics.Bitmap>() {
                        @Override public void onResourceReady(@NonNull android.graphics.Bitmap resource,
                                                              @Nullable Transition<? super android.graphics.Bitmap> transition) {
                            int color = dominantColor(resource);
                            if (color == 0) return;
                            heroColors.put(url, color);
                            if (url.equals(h.card.getTag())) applyDominant(h, color);
                        }

                        @Override public void onLoadCleared(@Nullable android.graphics.drawable.Drawable placeholder) {}
                    });
        }

        private void applyDominant(VH h, int dominant) {
            boolean night = (getResources().getConfiguration().uiMode
                    & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                    == android.content.res.Configuration.UI_MODE_NIGHT_YES;
            float[] hsl = new float[3];
            androidx.core.graphics.ColorUtils.colorToHSL(dominant, hsl);
            float hue = hsl[0];
            float sat = Math.min(hsl[1], 0.55f);
            int bg = androidx.core.graphics.ColorUtils.HSLToColor(new float[]{hue, sat, night ? 0.22f : 0.88f});
            int fg = androidx.core.graphics.ColorUtils.HSLToColor(new float[]{hue, Math.min(sat, 0.35f), night ? 0.92f : 0.12f});
            paint(h, bg, fg);
        }

        private void paint(VH h, int bg, int fg) {
            h.card.setCardBackgroundColor(bg);
            h.title.setTextColor(fg);
            h.subtitle.setTextColor(fg);
            int soft = androidx.core.graphics.ColorUtils.setAlphaComponent(fg, 26);
            h.circleA.setBackground(circle(soft));
            h.circleB.setBackground(circle(soft));
        }

        private android.graphics.drawable.GradientDrawable circle(int color) {
            android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
            d.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            d.setColor(color);
            return d;
        }

        @Override public int getItemCount() { return items.size(); }

        class VH extends RecyclerView.ViewHolder {
            final com.google.android.material.card.MaterialCardView card;
            final TextView title;
            final TextView subtitle;
            final ImageView icon;
            final View circleA;
            final View circleB;
            VH(View v) {
                super(v);
                card = v.findViewById(R.id.heroSlideCard);
                title = v.findViewById(R.id.heroSlideTitle);
                subtitle = v.findViewById(R.id.heroSlideSubtitle);
                icon = v.findViewById(R.id.heroSlideIcon);
                circleA = v.findViewById(R.id.heroSlideCircleA);
                circleB = v.findViewById(R.id.heroSlideCircleB);
            }
        }
    }

    private class TileAdapter extends RecyclerView.Adapter<TileAdapter.VH> {
        private final List<ExploreApp> items = new ArrayList<>();
        void submit(List<ExploreApp> next) {
            items.clear();
            if (next != null) items.addAll(next);
            notifyDataSetChanged();
        }
        @NonNull @Override public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_explore_tile, parent, false);
            applyTileSize(parent, v);
            return new VH(v);
        }
        @Override public void onBindViewHolder(@NonNull VH h, int position) {
            ExploreApp app = items.get(position);
            h.name.setText(app.getName());
            IconShapeHelper.apply(h.icon);
            if (app.getIconUrl() != null) IconLoader.load(h.icon, app.getIconUrl(), iconOptions);
            else h.icon.setImageDrawable(com.opensourcefinder.app.ui.IconLoader.empty(requireContext()));
            if (!h.entered) {
                h.entered = true;
                MotionHelper.animateEntrance(h.itemView, position);
            }
        }
        @Override public int getItemCount() { return items.size(); }
        class VH extends RecyclerView.ViewHolder {
            final ImageView icon; final TextView name;
            boolean entered = false;
            VH(View v) {
                super(v);
                icon = v.findViewById(R.id.tileIcon);
                IconShapeHelper.apply(icon);
                name = v.findViewById(R.id.tileName);
                IconShapeHelper.apply(icon);
                MotionHelper.attachPressScale(v);
                itemView.setOnClickListener(view -> {
                    int pos = getBindingAdapterPosition();
                    if (pos != RecyclerView.NO_POSITION) openDetail(items.get(pos));
                });
            }
        }
    }

    private class ExploreAdapter extends ListAdapter<ExploreApp, ExploreAdapter.VH> {
        ExploreAdapter() {
            super(new DiffUtil.ItemCallback<ExploreApp>() {
                @Override public boolean areItemsTheSame(@NonNull ExploreApp a, @NonNull ExploreApp b) {
                    return Objects.equals(a.getPackageName(), b.getPackageName());
                }

                @Override public boolean areContentsTheSame(@NonNull ExploreApp a, @NonNull ExploreApp b) {
                    return Objects.equals(a.getName(), b.getName())
                            && Objects.equals(a.getLatestVersionName(), b.getLatestVersionName())
                            && Objects.equals(a.getIconUrl(), b.getIconUrl())
                            && a.isInstalled() == b.isInstalled()
                            && a.getInstalledVersionCode() == b.getInstalledVersionCode();
                }
            });
        }

        @NonNull @Override public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_explore, parent, false);
            return new VH(v);
        }

        @Override public void onBindViewHolder(@NonNull VH h, int position) {
            ExploreApp app = getItem(position);
            h.name.setText(app.getName());
            String sub = app.getLatestVersionName() != null ? ("v" + app.getLatestVersionName()) : "";
            if (app.getRepoName() != null) sub += (sub.isEmpty() ? "" : " · ") + app.getRepoName();
            h.summary.setText(sub);
            boolean upToDate = com.opensourcefinder.app.install.InstallState.ui(app) == com.opensourcefinder.app.install.InstallState.Ui.UP_TO_DATE;
            h.install.setEnabled(!upToDate);
            h.install.setText(!app.isInstalled() ? getString(R.string.install) : (upToDate ? getString(R.string.up_to_date) : getString(R.string.update)));
            h.install.setAlpha(1f);
            DownloadTracker.Entry dl = DownloadTracker.get().getEntry(app.getPackageName());
            if (dl != null && dl.state == DownloadTracker.State.DOWNLOADING) {
                h.install.setEnabled(false);
                h.install.setAlpha(0.6f);
                h.install.setText(getString(R.string.downloading_percent, dl.progress));
            } else if (dl != null && dl.state == DownloadTracker.State.COMPLETED) {
                h.install.setEnabled(false);
                h.install.setAlpha(0.6f);
                h.install.setText(getString(R.string.waiting_for_install));
            } else if (dl != null && dl.state == DownloadTracker.State.INSTALLED) {
                h.install.setEnabled(false);
                h.install.setAlpha(1f);
                h.install.setText(getString(R.string.up_to_date));
            }
            IconShapeHelper.apply(h.icon);
            if (app.getIconUrl() != null) IconLoader.load(h.icon, app.getIconUrl(), iconOptions);
            else h.icon.setImageDrawable(com.opensourcefinder.app.ui.IconLoader.empty(requireContext()));
            h.itemView.animate().cancel();
            h.itemView.setAlpha(1f);
            h.itemView.setTranslationY(0f);
        }


        class VH extends RecyclerView.ViewHolder {
            final TextView name, summary;
            final MaterialButton install;
            final ImageView icon;
            VH(View v) {
                super(v);
                name = v.findViewById(R.id.exploreName);
                summary = v.findViewById(R.id.exploreSummary);
                install = v.findViewById(R.id.exploreInstall);
                icon = v.findViewById(R.id.exploreIcon);
                IconShapeHelper.apply(icon);
                install.setOnClickListener(view -> {
                    int pos = getBindingAdapterPosition();
                    if (pos == RecyclerView.NO_POSITION) return;
                    startDownload(getItem(pos));
                    install.setEnabled(false);
                    install.setAlpha(0.6f);
                    install.setText(getString(R.string.downloading_percent, 0));
                });
                itemView.setOnClickListener(view -> {
                    int pos = getBindingAdapterPosition();
                    if (pos != RecyclerView.NO_POSITION) openDetail(getItem(pos));
                });
            }
        }
    }

    private void ui(Runnable r) {
        final androidx.fragment.app.FragmentActivity activity = getActivity();
        if (activity == null) return;
        activity.runOnUiThread(() -> { if (isAdded() && getView() != null) r.run(); });
    }

    @Override public void onDestroy() {
        super.onDestroy();
        destroyed = true;
        catalogLoading = false;
        executor.shutdownNow();
    }
    private int sectionTitleId(int sectionId) {
        if (sectionId == R.id.sectionNew) return R.id.sectionNewTitle;
        if (sectionId == R.id.sectionUpdated) return R.id.sectionUpdatedTitle;
        if (sectionId == R.id.sectionPopular) return R.id.sectionPopularTitle;
        return R.id.sectionGamesTitle;
    }

    private int sectionArrowId(int sectionId) {
        if (sectionId == R.id.sectionNew) return R.id.sectionNewArrow;
        if (sectionId == R.id.sectionUpdated) return R.id.sectionUpdatedArrow;
        if (sectionId == R.id.sectionPopular) return R.id.sectionPopularArrow;
        return R.id.sectionGamesArrow;
    }

    private int sectionRecyclerId(int sectionId) {
        if (sectionId == R.id.sectionNew) return R.id.sectionNewRecycler;
        if (sectionId == R.id.sectionUpdated) return R.id.sectionUpdatedRecycler;
        if (sectionId == R.id.sectionPopular) return R.id.sectionPopularRecycler;
        return R.id.sectionGamesRecycler;
    }

}
