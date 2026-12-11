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

package com.opensourcefinder.app.scanner;

import android.content.Context;

import com.opensourcefinder.app.network.HttpClients;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Arrays;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

public final class LumenIndexSource {
    private static final String MIRROR_URL = "https://cdn.jsdelivr.net/gh/deepcodecreate/lumenrepo@main/index-v2.json";
    private static final String OFFLINE_COPY = "lumen-index-last.json";
    private static final long FRESH_MS = 45_000L;
    private static final int MAX_BYTES = 24 * 1024 * 1024;
    private static final Object LOCK = new Object();
    private static final AtomicBoolean REFRESHING = new AtomicBoolean(false);

    private static volatile byte[] current;
    private static volatile long checkedAt;

    private LumenIndexSource() {}

    public static byte[] load(Context context, boolean force) throws IOException {
        long now = System.currentTimeMillis();
        byte[] data = current;
        if (!force && data != null && now - checkedAt < FRESH_MS) return data;
        if (data == null) {
            synchronized (LOCK) {
                if (current == null) current = readOfflineCopy(context);
                data = current;
            }
        }
        if (!force && data != null) {
            refreshInBackground(context);
            return data;
        }
        return fetchNow(context, data);
    }

    private static void refreshInBackground(Context context) {
        if (!REFRESHING.compareAndSet(false, true)) return;
        checkedAt = System.currentTimeMillis();
        final Context app = context.getApplicationContext();
        Thread worker = new Thread(() -> {
            try {
                fetchNow(app, current);
            } catch (Exception ignored) {
            } finally {
                REFRESHING.set(false);
            }
        }, "lumen-index-refresh");
        worker.setDaemon(true);
        worker.start();
    }

    private static byte[] fetchNow(Context context, byte[] fallback) throws IOException {
        String primary = FdroidIndexManager.LUMEN_INDEX_URL + "?cb=" + (System.currentTimeMillis() / 60_000L);
        String[] urls = {primary, MIRROR_URL};
        ExecutorService pool = Executors.newFixedThreadPool(urls.length);
        ExecutorCompletionService<byte[]> completion = new ExecutorCompletionService<>(pool);
        try {
            for (String url : urls) completion.submit(() -> fetch(url));
            IOException last = null;
            for (int i = 0; i < urls.length; i++) {
                Future<byte[]> done = completion.take();
                try {
                    byte[] body = done.get();
                    store(context, body);
                    return body;
                } catch (ExecutionException e) {
                    Throwable cause = e.getCause();
                    last = cause instanceof IOException ? (IOException) cause : new IOException(cause);
                }
            }
            if (fallback != null) return fallback;
            throw last != null ? last : new IOException("Lumen index unavailable");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (fallback != null) return fallback;
            throw new java.io.InterruptedIOException("Lumen index load interrupted");
        } finally {
            pool.shutdownNow();
        }
    }

    private static void store(Context context, byte[] body) {
        synchronized (LOCK) {
            boolean changed = current == null || !Arrays.equals(current, body);
            current = body;
            checkedAt = System.currentTimeMillis();
            if (changed) writeOfflineCopy(context, body);
        }
    }

    private static byte[] fetch(String url) throws IOException {
        HttpURLConnection connection = HttpClients.open(new URL(url));
        connection.setConnectTimeout(8000);
        connection.setReadTimeout(20000);
        connection.setUseCaches(false);
        connection.setRequestProperty("User-Agent", "OpenSourceFinder/1.0");
        connection.setRequestProperty("Accept", "application/json");
        try {
            int code = connection.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) throw new IOException("HTTP " + code);
            long length = connection.getContentLengthLong();
            if (length > MAX_BYTES) throw new IOException("Lumen index is too large");
            try (InputStream in = connection.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream(length > 0 ? (int) length : 32768);
                byte[] buffer = new byte[16384];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    out.write(buffer, 0, read);
                    if (out.size() > MAX_BYTES) throw new IOException("Lumen index is too large");
                }
                byte[] body = out.toByteArray();
                if (!looksLikeIndex(body)) throw new IOException("Invalid Lumen index");
                return body;
            }
        } finally {
            connection.disconnect();
        }
    }

    private static boolean looksLikeIndex(byte[] data) {
        if (data == null || data.length < 2) return false;
        int start = 0;
        while (start < data.length && Character.isWhitespace((char) (data[start] & 0xff))) start++;
        int end = data.length - 1;
        while (end > start && Character.isWhitespace((char) (data[end] & 0xff))) end--;
        return start < data.length && data[start] == '{' && data[end] == '}';
    }

    private static byte[] readOfflineCopy(Context context) {
        File file = new File(context.getApplicationContext().getCacheDir(), OFFLINE_COPY);
        if (!file.isFile() || file.length() <= 0 || file.length() > MAX_BYTES) return null;
        try (InputStream in = new FileInputStream(file)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream((int) file.length());
            byte[] buffer = new byte[16384];
            int read;
            while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
            byte[] data = out.toByteArray();
            return looksLikeIndex(data) ? data : null;
        } catch (IOException e) {
            return null;
        }
    }

    private static void writeOfflineCopy(Context context, byte[] data) {
        File dir = context.getApplicationContext().getCacheDir();
        File temp = new File(dir, OFFLINE_COPY + ".tmp");
        File target = new File(dir, OFFLINE_COPY);
        try (FileOutputStream out = new FileOutputStream(temp)) {
            out.write(data);
        } catch (IOException e) {
            temp.delete();
            return;
        }
        if (target.exists() && !target.delete()) {
            temp.delete();
            return;
        }
        if (!temp.renameTo(target)) temp.delete();
    }
}
