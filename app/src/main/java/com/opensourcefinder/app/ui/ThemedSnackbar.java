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

import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.view.View;

import com.google.android.material.color.MaterialColors;
import com.google.android.material.snackbar.Snackbar;

final class ThemedSnackbar {
    private ThemedSnackbar() {}

    static Snackbar make(View anchor, CharSequence message, int duration) {
        Snackbar bar = Snackbar.make(anchor, message, duration);
        style(bar, anchor);
        return bar;
    }

    static Snackbar make(View anchor, int messageRes, int duration) {
        return make(anchor, anchor.getContext().getText(messageRes), duration);
    }

    private static void style(Snackbar bar, View themeSource) {
        float density = themeSource.getResources().getDisplayMetrics().density;
        int surface = MaterialColors.getColor(themeSource, com.google.android.material.R.attr.colorSurfaceContainerHigh);
        int onSurface = MaterialColors.getColor(themeSource, com.google.android.material.R.attr.colorOnSurface);
        int primary = MaterialColors.getColor(themeSource, androidx.appcompat.R.attr.colorPrimary);
        int outline = MaterialColors.getColor(themeSource, com.google.android.material.R.attr.colorOutlineVariant);
        GradientDrawable background = new GradientDrawable();
        background.setColor(surface);
        background.setCornerRadius(18f * density);
        background.setStroke(Math.max(1, Math.round(density)), outline);
        bar.getView().setBackground(background);
        bar.setTextColor(onSurface);
        bar.setActionTextColor(ColorStateList.valueOf(primary));
    }
}
