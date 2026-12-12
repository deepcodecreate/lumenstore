package com.opensourcefinder.app.ui;

import android.content.Context;

import com.opensourcefinder.app.R;

import java.text.NumberFormat;

final class DownloadCountFormat {
    private DownloadCountFormat() {}

    static long round(long count) {
        if (count < 10L) return Math.max(0L, count);
        long unit = 1L;
        long probe = count;
        while (probe >= 10L) {
            probe /= 10L;
            unit *= 10L;
        }
        return Math.round((double) count / unit) * unit;
    }

    static String format(Context context, long count) {
        long rounded = round(count);
        NumberFormat numbers = NumberFormat.getInstance();
        if (rounded >= 1_000_000L) {
            return context.getString(R.string.count_millions, numbers.format(rounded / 1_000_000L));
        }
        if (rounded >= 1_000L) {
            return context.getString(R.string.count_thousands, numbers.format(rounded / 1_000L));
        }
        return numbers.format(rounded);
    }
}
