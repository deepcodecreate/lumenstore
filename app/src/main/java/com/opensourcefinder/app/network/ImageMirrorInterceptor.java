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

package com.opensourcefinder.app.network;

import java.io.IOException;
import java.util.Locale;

import okhttp3.HttpUrl;
import okhttp3.Interceptor;
import okhttp3.Request;
import okhttp3.Response;

/**
 * F-Droid icons and screenshots are linked straight to f-droid.org, which is slow or unreachable on
 * many networks. The F-Droid client copes by switching mirrors, so do the same for images: when the
 * official host fails, the same file is requested from the official mirrors.
 */
public final class ImageMirrorInterceptor implements Interceptor {
    private static final String OFFICIAL_HOST = "f-droid.org";
    private static final String REPO_PATH = "/repo/";
    private static final String RAW_HOST = "raw.githubusercontent.com";
    private static final String IZZY_HOST = "apt.izzysoft.de";
    private static final String IZZY_PATH = "/fdroid/repo/";
    private static final String IZZY_ALT = "https://android.izzysoft.de/frepo/";
    private static final String[] MIRRORS = {
            "https://cloudflare.f-droid.org/repo/",
            "https://ftp.fau.de/fdroid/repo/",
            "https://mirror.cyberbits.eu/fdroid/repo/",
            "https://mirrors.tuna.tsinghua.edu.cn/fdroid/repo/"
    };

    private static volatile int lastGood = 0;

    @Override
    public Response intercept(Chain chain) throws IOException {
        Request request = chain.request();
        if (isRawGithubImage(request)) return proceedWithCdnFallback(chain, request);
        if (isIzzyImage(request)) return proceedWithIzzyFallback(chain, request);
        if (!isOfficialImage(request)) return chain.proceed(request);

        Response failed = null;
        IOException error = null;
        try {
            Response response = chain.proceed(request);
            if (response.isSuccessful()) return response;
            failed = response;
        } catch (IOException e) {
            error = e;
        }
        if (chain.call().isCanceled()) {
            if (failed != null) return failed;
            throw error;
        }

        String tail = request.url().encodedPath().substring(REPO_PATH.length());
        int start = lastGood;
        for (int n = 0; n < MIRRORS.length; n++) {
            if (chain.call().isCanceled()) break;
            int index = (start + n) % MIRRORS.length;
            HttpUrl mirror = HttpUrl.parse(MIRRORS[index] + tail);
            if (mirror == null) continue;
            try {
                Response response = chain.proceed(request.newBuilder().url(mirror).build());
                if (response.isSuccessful()) {
                    lastGood = index;
                    if (failed != null) failed.close();
                    return response;
                }
                response.close();
            } catch (IOException e) {
                if (error == null) error = e;
            }
        }
        if (failed != null) return failed;
        throw error != null ? error : new IOException("image mirrors unavailable");
    }

    private static Response proceedWithCdnFallback(Chain chain, Request request) throws IOException {
        Response failed = null;
        IOException error = null;
        try {
            Response response = chain.proceed(request);
            if (response.isSuccessful()) return response;
            failed = response;
        } catch (IOException e) {
            error = e;
        }
        if (chain.call().isCanceled()) {
            if (failed != null) return failed;
            throw error;
        }
        // raw.githubusercontent.com/<owner>/<repo>/<ref>/<path> -> cdn.jsdelivr.net/gh/<owner>/<repo>@<ref>/<path>
        java.util.List<String> segments = request.url().encodedPathSegments();
        if (segments.size() >= 4) {
            StringBuilder path = new StringBuilder();
            for (int i = 3; i < segments.size(); i++) path.append('/').append(segments.get(i));
            HttpUrl cdn = HttpUrl.parse("https://cdn.jsdelivr.net/gh/" + segments.get(0) + "/" + segments.get(1)
                    + "@" + segments.get(2) + path);
            if (cdn != null) {
                try {
                    Response response = chain.proceed(request.newBuilder().url(cdn).build());
                    if (response.isSuccessful()) {
                        if (failed != null) failed.close();
                        return response;
                    }
                    response.close();
                } catch (IOException e) {
                    if (error == null) error = e;
                }
            }
        }
        if (failed != null) return failed;
        throw error != null ? error : new IOException("image CDN unavailable");
    }

    private static Response proceedWithIzzyFallback(Chain chain, Request request) throws IOException {
        Response failed = null;
        IOException error = null;
        try {
            Response response = chain.proceed(request);
            if (response.isSuccessful()) return response;
            failed = response;
        } catch (IOException e) {
            error = e;
        }
        if (chain.call().isCanceled()) {
            if (failed != null) return failed;
            throw error;
        }
        HttpUrl alt = HttpUrl.parse(IZZY_ALT + request.url().encodedPath().substring(IZZY_PATH.length()));
        if (alt != null) {
            try {
                Response response = chain.proceed(request.newBuilder().url(alt).build());
                if (response.isSuccessful()) {
                    if (failed != null) failed.close();
                    return response;
                }
                response.close();
            } catch (IOException e) {
                if (error == null) error = e;
            }
        }
        if (failed != null) return failed;
        throw error != null ? error : new IOException("Izzy image mirror unavailable");
    }

    private static boolean isIzzyImage(Request request) {
        return "GET".equals(request.method())
                && IZZY_HOST.equalsIgnoreCase(request.url().host())
                && request.url().encodedPath().startsWith(IZZY_PATH)
                && isImagePath(request.url().encodedPath());
    }

    private static boolean isImagePath(String path) {
        String lower = path.toLowerCase(Locale.ROOT);
        return lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg")
                || lower.endsWith(".webp") || lower.endsWith(".gif");
    }

    private static boolean isRawGithubImage(Request request) {
        return "GET".equals(request.method())
                && RAW_HOST.equalsIgnoreCase(request.url().host())
                && isImagePath(request.url().encodedPath());
    }

    private static boolean isOfficialImage(Request request) {
        if (!"GET".equals(request.method())) return false;
        HttpUrl url = request.url();
        if (!OFFICIAL_HOST.equalsIgnoreCase(url.host())) return false;
        String path = url.encodedPath();
        if (!path.startsWith(REPO_PATH)) return false;
        String lower = path.toLowerCase(Locale.ROOT);
        return lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg")
                || lower.endsWith(".webp") || lower.endsWith(".gif") || lower.endsWith(".svg");
    }
}
