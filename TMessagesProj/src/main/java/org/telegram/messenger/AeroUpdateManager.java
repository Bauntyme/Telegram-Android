package org.telegram.messenger;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

public final class AeroUpdateManager {

    private static final String RELEASES_API = "https://api.github.com/repos/Bauntyme/AeroGram/releases?per_page=10";
    private static final String FALLBACK_RELEASE_URL = "https://github.com/Bauntyme/AeroGram/releases/latest";
    private static final String PREF_DISMISSED_TAG = "aero_dismissed_update_tag";
    private static final String PREF_LAST_CHECK_MS = "aero_last_update_check_ms";
    private static final long CHECK_INTERVAL_MS = 4L * 60L * 60L * 1000L;

    public static final class UpdateInfo {
        public final String tagName;
        public final String versionLabel;
        public final String downloadUrl;
        public final String releaseUrl;
        public final String notes;
        public final long sizeBytes;
        public final boolean hasUpdate;
        public final boolean dismissed;

        UpdateInfo(String tagName, String versionLabel, String downloadUrl, String releaseUrl,
                   String notes, long sizeBytes, boolean hasUpdate, boolean dismissed) {
            this.tagName = tagName;
            this.versionLabel = versionLabel;
            this.downloadUrl = downloadUrl;
            this.releaseUrl = releaseUrl;
            this.notes = notes;
            this.sizeBytes = sizeBytes;
            this.hasUpdate = hasUpdate;
            this.dismissed = dismissed;
        }
    }

    public interface UpdateCallback {
        void onResult(UpdateInfo info);
    }

    private static final Object LOCK = new Object();
    private static boolean checking = false;
    private static final java.util.ArrayList<UpdateCallback> pendingCallbacks = new java.util.ArrayList<>();
    private static volatile UpdateInfo cachedInfo = null;

    private AeroUpdateManager() {}

    public static String getInstalledVersionName() {
        Context ctx = ApplicationLoader.applicationContext;
        if (ctx != null) {
            try {
                PackageInfo info = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
                if (info != null && !TextUtils.isEmpty(info.versionName)) {
                    return info.versionName;
                }
            } catch (Throwable ignore) {}
        }
        return "1.5.1";
    }

    private static SharedPreferences getPrefs() {
        Context ctx = ApplicationLoader.applicationContext;
        if (ctx == null) return null;
        return ctx.getSharedPreferences("aerogram_config", Context.MODE_PRIVATE);
    }

    public static boolean isDismissed(String tag) {
        if (TextUtils.isEmpty(tag)) return false;
        SharedPreferences p = getPrefs();
        return p != null && tag.equals(p.getString(PREF_DISMISSED_TAG, ""));
    }

    public static void dismissUpdate(String tag) {
        SharedPreferences p = getPrefs();
        if (p != null && !TextUtils.isEmpty(tag)) {
            p.edit().putString(PREF_DISMISSED_TAG, tag).apply();
        }
        UpdateInfo cur = cachedInfo;
        if (cur != null && TextUtils.equals(cur.tagName, tag)) {
            cachedInfo = new UpdateInfo(cur.tagName, cur.versionLabel, cur.downloadUrl, cur.releaseUrl,
                    cur.notes, cur.sizeBytes, cur.hasUpdate, true);
        }
    }

    public static UpdateInfo getCachedInfo() {
        return cachedInfo;
    }

    public static void checkForUpdate(boolean force, UpdateCallback callback) {
        UpdateInfo existing = cachedInfo;
        if (!force && existing != null) {
            if (callback != null) {
                AndroidUtilities.runOnUIThread(() -> callback.onResult(existing));
            }
            return;
        }

        SharedPreferences p = getPrefs();
        long now = System.currentTimeMillis();
        if (!force && p != null && (now - p.getLong(PREF_LAST_CHECK_MS, 0L)) < CHECK_INTERVAL_MS && existing != null) {
            if (callback != null) {
                AndroidUtilities.runOnUIThread(() -> callback.onResult(existing));
            }
            return;
        }

        synchronized (LOCK) {
            if (callback != null) {
                pendingCallbacks.add(callback);
            }
            if (checking) return;
            checking = true;
        }

        Utilities.globalQueue.postRunnable(() -> {
            UpdateInfo result = null;
            HttpURLConnection conn = null;
            try {
                URL url = new URL(RELEASES_API);
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(12000);
                conn.setRequestProperty("Accept", "application/vnd.github+json");
                conn.setRequestProperty("User-Agent", "AeroGram-Android/" + getInstalledVersionName());

                int code = conn.getResponseCode();
                if (code >= 200 && code < 300) {
                    StringBuilder sb = new StringBuilder();
                    try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = br.readLine()) != null) {
                            sb.append(line);
                        }
                    }
                    result = parseReleasesJson(sb.toString());
                    if (p != null) {
                        p.edit().putLong(PREF_LAST_CHECK_MS, System.currentTimeMillis()).apply();
                    }
                }
            } catch (Throwable e) {
                FileLog.e(e);
            } finally {
                if (conn != null) conn.disconnect();
            }

            final UpdateInfo finalResult = result;
            final java.util.ArrayList<UpdateCallback> listeners;
            synchronized (LOCK) {
                if (finalResult != null) {
                    cachedInfo = finalResult;
                }
                checking = false;
                listeners = new java.util.ArrayList<>(pendingCallbacks);
                pendingCallbacks.clear();
            }
            if (!listeners.isEmpty()) {
                AndroidUtilities.runOnUIThread(() -> {
                    for (int i = 0; i < listeners.size(); i++) {
                        listeners.get(i).onResult(finalResult);
                    }
                });
            }
        });
    }

    private static UpdateInfo parseReleasesJson(String body) {
        if (TextUtils.isEmpty(body)) return null;
        try {
            JSONArray releases = new JSONArray(body);
            String localVer = getInstalledVersionName();
            for (int i = 0; i < releases.length(); i++) {
                JSONObject rel = releases.optJSONObject(i);
                if (rel == null || rel.optBoolean("draft", false) || rel.optBoolean("prerelease", false)) {
                    continue;
                }
                JSONArray assets = rel.optJSONArray("assets");
                if (assets == null) continue;

                String apkUrl = "";
                long apkSize = 0L;
                for (int j = 0; j < assets.length(); j++) {
                    JSONObject asset = assets.optJSONObject(j);
                    if (asset == null) continue;
                    String name = asset.optString("name", "");
                    String dl = asset.optString("browser_download_url", "");
                    if (!TextUtils.isEmpty(dl) && name.toLowerCase(java.util.Locale.US).endsWith(".apk")) {
                        if (TextUtils.isEmpty(apkUrl) || name.toLowerCase(java.util.Locale.US).contains("aerogram")) {
                            apkUrl = dl;
                            apkSize = asset.optLong("size", 0L);
                        }
                    }
                }
                if (TextUtils.isEmpty(apkUrl)) {
                    continue;
                }

                String tagName = rel.optString("tag_name", "").trim();
                String htmlUrl = rel.optString("html_url", FALLBACK_RELEASE_URL).trim();
                String notes = rel.optString("body", "").trim();
                String cleanVer = normalizeVersionLabel(tagName);
                boolean newer = isNewerVersion(cleanVer, localVer);
                boolean dismissed = newer && isDismissed(tagName);

                return new UpdateInfo(
                        tagName,
                        cleanVer,
                        apkUrl,
                        TextUtils.isEmpty(htmlUrl) ? FALLBACK_RELEASE_URL : htmlUrl,
                        notes,
                        apkSize,
                        newer,
                        dismissed
                );
            }
        } catch (Throwable e) {
            FileLog.e(e);
        }
        return null;
    }

    private static String normalizeVersionLabel(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.startsWith("android-")) s = s.substring("android-".length());
        if (s.startsWith("v") || s.startsWith("V")) s = s.substring(1);
        int dash = s.indexOf('-');
        if (dash > 0) s = s.substring(0, dash);
        return s.trim();
    }

    public static boolean isNewerVersion(String remote, String local) {
        int[] r = parseParts(remote);
        int[] l = parseParts(local);
        int max = Math.max(r.length, l.length);
        for (int i = 0; i < max; i++) {
            int rv = i < r.length ? r[i] : 0;
            int lv = i < l.length ? l[i] : 0;
            if (rv != lv) return rv > lv;
        }
        return false;
    }

    private static int[] parseParts(String version) {
        String clean = normalizeVersionLabel(version);
        if (TextUtils.isEmpty(clean)) return new int[]{0};
        String[] raw = clean.split("\\.");
        int[] nums = new int[raw.length];
        for (int i = 0; i < raw.length; i++) {
            String digits = raw[i].replaceAll("[^0-9]", "");
            try {
                nums[i] = TextUtils.isEmpty(digits) ? 0 : Integer.parseInt(digits);
            } catch (NumberFormatException ignore) {
                nums[i] = 0;
            }
        }
        return nums;
    }
}
