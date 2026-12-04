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

public final class LumenIndexSource {
    private static final String MIRROR_URL = "https://cdn.jsdelivr.net/gh/deepcodecreate/lumenrepo@main/index-v2.json";
    private static final String OFFLINE_COPY = "lumen-index-last.json";
    private static final long FRESH_MS = 45_000L;
    private static final int MAX_BYTES = 24 * 1024 * 1024;
    private static final Object LOCK = new Object();

    private static byte[] current;
    private static String currentEtag;
    private static long checkedAt;

    private LumenIndexSource() {}

    private static final class Fetched {
        final byte[] body;
        final String etag;
        final boolean notModified;

        Fetched(byte[] body, String etag, boolean notModified) {
            this.body = body;
            this.etag = etag;
            this.notModified = notModified;
        }
    }

    public static byte[] load(Context context, boolean force) throws IOException {
        synchronized (LOCK) {
            long now = System.currentTimeMillis();
            if (!force && current != null && now - checkedAt < FRESH_MS) return current;
            if (current == null) {
                current = readOfflineCopy(context);
                currentEtag = null;
            }
            String primary = FdroidIndexManager.LUMEN_INDEX_URL;
            String[] urls = {primary + "?cb=" + (now / 60_000L), MIRROR_URL};
            IOException last = null;
            for (int i = 0; i < urls.length; i++) {
                try {
                    boolean isPrimary = i == 0;
                    String etag = !force && isPrimary && current != null ? currentEtag : null;
                    Fetched fetched = fetch(urls[i], etag);
                    if (fetched.notModified && current != null) {
                        checkedAt = System.currentTimeMillis();
                        return current;
                    }
                    if (fetched.body == null) continue;
                    boolean changed = current == null || !Arrays.equals(current, fetched.body);
                    current = fetched.body;
                    currentEtag = isPrimary ? fetched.etag : null;
                    checkedAt = System.currentTimeMillis();
                    if (changed) writeOfflineCopy(context, fetched.body);
                    return current;
                } catch (IOException e) {
                    last = e;
                }
            }
            if (current != null) return current;
            throw last != null ? last : new IOException("Lumen index unavailable");
        }
    }

    private static Fetched fetch(String url, String etag) throws IOException {
        HttpURLConnection connection = HttpClients.open(new URL(url));
        connection.setConnectTimeout(8000);
        connection.setReadTimeout(20000);
        connection.setUseCaches(false);
        connection.setRequestProperty("User-Agent", "OpenSourceFinder/1.0");
        connection.setRequestProperty("Accept", "application/json");
        if (etag != null) connection.setRequestProperty("If-None-Match", etag);
        try {
            int code = connection.getResponseCode();
            if (code == HttpURLConnection.HTTP_NOT_MODIFIED) return new Fetched(null, etag, true);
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
                return new Fetched(body, connection.getHeaderField("ETag"), false);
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
