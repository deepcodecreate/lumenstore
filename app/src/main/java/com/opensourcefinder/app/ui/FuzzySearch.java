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

import com.opensourcefinder.app.model.ExploreApp;

import java.util.ArrayList;
import java.util.List;

public final class FuzzySearch {
    private ExploreApp[] indexed = new ExploreApp[0];
    private long handle;

    public synchronized List<ExploreApp> search(List<ExploreApp> base, String rawQuery) {
        List<ExploreApp> out = new ArrayList<>();
        if (base == null || rawQuery == null || rawQuery.trim().isEmpty()) return out;
        List<ExploreApp> apps = new ArrayList<>(base.size());
        for (ExploreApp app : base) {
            if (app != null) apps.add(app);
        }
        if (handle == 0 || !matches(apps)) index(apps);
        int[] hits = NativeSearch.search(handle, rawQuery);
        if (hits == null) return out;
        for (int i : hits) out.add(indexed[i]);
        return out;
    }

    private boolean matches(List<ExploreApp> apps) {
        if (apps.size() != indexed.length) return false;
        for (int i = 0; i < indexed.length; i++) {
            if (apps.get(i) != indexed[i]) return false;
        }
        return true;
    }

    private void index(List<ExploreApp> apps) {
        release();
        int size = apps.size();
        String[] names = new String[size];
        String[] packages = new String[size];
        String[] summaries = new String[size];
        String[] categories = new String[size];
        for (int i = 0; i < size; i++) {
            ExploreApp app = apps.get(i);
            names[i] = safe(app.getName());
            packages[i] = safe(app.getPackageName());
            String summary = safe(app.getSummary());
            summaries[i] = summary.length() > 240 ? summary.substring(0, 240) : summary;
            StringBuilder joined = new StringBuilder();
            if (app.getCategories() != null) {
                for (Object c : app.getCategories()) joined.append(c).append('\n');
            }
            categories[i] = joined.toString();
        }
        handle = NativeSearch.create(names, packages, summaries, categories);
        indexed = apps.toArray(new ExploreApp[0]);
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private void release() {
        if (handle != 0) NativeSearch.destroy(handle);
        handle = 0;
        indexed = new ExploreApp[0];
    }

    @Override
    protected synchronized void finalize() throws Throwable {
        try {
            release();
        } finally {
            super.finalize();
        }
    }
}
