package com.opensourcefinder.app.ui;

final class NativeSearch {
    static {
        System.loadLibrary("lumensearch");
    }

    private NativeSearch() {
    }

    static native long create(String[] names, String[] packages, String[] summaries, String[] categories);

    static native int[] search(long handle, String query);

    static native void destroy(long handle);
}
