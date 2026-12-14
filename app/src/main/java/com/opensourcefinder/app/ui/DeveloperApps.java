package com.opensourcefinder.app.ui;

import com.opensourcefinder.app.model.ExploreApp;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class DeveloperApps {
    private static final Pattern GITHUB_OWNER = Pattern.compile("github\\.com/([^/\\s]+)/", Pattern.CASE_INSENSITIVE);

    static final class Developer {
        final Set<String> keys;
        final String label;

        Developer(Set<String> keys, String label) {
            this.keys = keys;
            this.label = label;
        }
    }

    private DeveloperApps() {}

    static Developer of(String authorName, String githubSlug, String sourceUrl) {
        Set<String> keys = new HashSet<>();
        String label = null;
        String owner = null;
        if (githubSlug != null && githubSlug.contains("/")) owner = githubSlug.substring(0, githubSlug.indexOf('/'));
        if ((owner == null || owner.isEmpty()) && sourceUrl != null) {
            Matcher matcher = GITHUB_OWNER.matcher(sourceUrl);
            if (matcher.find()) owner = matcher.group(1);
        }
        if (owner != null && !owner.trim().isEmpty()) {
            keys.add("github:" + owner.trim().toLowerCase(Locale.ROOT));
            label = owner.trim();
        }
        String author = authorName == null ? "" : authorName.trim();
        if (author.length() > 1 && !"unknown".equalsIgnoreCase(author)) {
            keys.add("author:" + author.toLowerCase(Locale.ROOT));
            label = author;
        }
        if (keys.isEmpty() || label == null) return null;
        return new Developer(keys, label);
    }

    static List<ExploreApp> find(List<ExploreApp> catalog, Developer developer, String excludePackage) {
        List<ExploreApp> result = new ArrayList<>();
        if (catalog == null || developer == null) return result;
        Set<String> seen = new HashSet<>();
        for (ExploreApp app : catalog) {
            if (app == null || app.getPackageName() == null) continue;
            if (app.getPackageName().equals(excludePackage) || !seen.add(app.getPackageName())) continue;
            Developer other = of(app.getAuthorName(), app.getGithubSlug(), app.getSourceUrl());
            if (other == null) continue;
            for (String key : other.keys) {
                if (developer.keys.contains(key)) {
                    result.add(app);
                    break;
                }
            }
        }
        Collections.sort(result, (a, b) -> String.valueOf(a.getName()).compareToIgnoreCase(String.valueOf(b.getName())));
        return result;
    }
}
