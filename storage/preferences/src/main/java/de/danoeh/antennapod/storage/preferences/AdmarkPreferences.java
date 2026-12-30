package de.danoeh.antennapod.storage.preferences;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

public abstract class AdmarkPreferences {
    public static final String PREF_NAME = "admark";
    public static final String PREF_ENABLED = "prefAdmarkEnabled";
    public static final String PREF_BASE_URL = "prefAdmarkBaseUrl";
    public static final String PREF_TOKEN = "prefAdmarkToken";
    public static final String PREF_AUTO_SKIP = "prefAdmarkAutoSkip";
    public static final String PREF_SKIP_PING = "prefAdmarkSkipPing";
    public static final String PREF_SAME_SKIP_PING = "prefAdmarkSameSkipPing";
    public static final String PREF_AUTO_ENQUEUE = "prefAdmarkAutoEnqueue";
    public static final String PREF_PROXY_STATUS = "prefAdmarkProxyStatus";
    public static final String PREF_ROUTE_ALL = "prefAdmarkRouteAll";
    public static final String DEFAULT_BASE_URL = "https://admark.liland.xyz";

    public static final String STATUS_IDLE = "idle";
    public static final String STATUS_OK = "ok";
    public static final String STATUS_PENDING = "pending";
    public static final String STATUS_ERROR = "error";

    private static final String KEY_ORIGINAL_URL_PREFIX = "origUrl.";
    private static final String KEY_PODCAST_ID_PREFIX = "podcastId.";
    private static final String KEY_PROXIED_URL_PREFIX = "proxiedUrl.";
    private static final String KEY_MEDIA_SHA_PREFIX = "mediaSha.";
    private static final String KEY_INCLUDE_PREFIX = "include.";
    private static final String KEY_INCLUDE_SINCE_PREFIX = "includeSince.";
    private static final String KEY_INCLUDES_DEFAULTED_OFF = "includesDefaultedOff";
    private static final String KEY_SCAN_PREFIX = "scan.";
    /** Must not start with KEY_SCAN_PREFIX (getScanSummaryKeys matches by prefix). */
    private static final String KEY_SCAN_ERROR_PREFIX = "admarkErr.";
    private static final String KEY_PENDING_FEED_IDS = "pendingProxyFeedIds";
    /** Episode ids waiting to be retried after a successful Alto sign-in. */
    private static final String KEY_PENDING_AUTH_ITEM_IDS = "pendingAuthItemIds";
    private static final String KEY_PROXY_STATUS = "proxyStatus";
    private static final String KEY_PROXY_STATUS_DETAIL = "proxyStatusDetail";
    private static final String KEY_MIGRATION_DONE = "proxyMigrationDone";
    private static final String KEY_AUTH_ERROR = "authError";
    private static final String KEY_RECONCILE_VERSION = "reconcileVersion";
    private static final String KEY_RECONCILED_ACCOUNT = "reconciledAccount";
    private static final String KEY_REFRESH_FAIL_PREFIX = "refreshFail.";
    private static final String KEY_SHA_CACHE_PREFIX = "shaCache.";
    private static final String KEY_SHA_CACHE_ORDER = "shaCacheOrder";
    private static final String KEY_SCAN_ORDER = "scanOrder";
    private static final String KEY_SKIP_STATS = "skipStats";
    private static final int SHA_CACHE_MAX_ENTRIES = 24;

    private static SharedPreferences prefs;
    private static Context appContext;

    private AdmarkPreferences() {
    }

    public static void init(Context context) {
        appContext = context.getApplicationContext();
        prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        migrateIncludesDefaultOff();
    }

    /**
     * One-time migration: every existing per-podcast include is turned off.
     * New podcasts also default to off until the user enables them.
     */
    static void migrateIncludesDefaultOff() {
        if (!ready() || prefs.getBoolean(KEY_INCLUDES_DEFAULTED_OFF, false)) {
            return;
        }
        SharedPreferences.Editor edit = prefs.edit();
        for (String key : prefs.getAll().keySet()) {
            if (key.startsWith(KEY_INCLUDE_PREFIX)) {
                edit.putBoolean(key, false);
            } else if (key.startsWith(KEY_INCLUDE_SINCE_PREFIX)) {
                edit.remove(key);
            }
        }
        edit.putBoolean(KEY_INCLUDES_DEFAULTED_OFF, true).apply();
    }

    public static Context getContext() {
        return appContext;
    }

    private static boolean ready() {
        return prefs != null;
    }

    public static boolean isEnabled() {
        return ready() && prefs.getBoolean(PREF_ENABLED, false) && !TextUtils.isEmpty(getBaseUrl());
    }

    public static void setEnabled(boolean enabled) {
        if (!ready()) {
            return;
        }
        prefs.edit().putBoolean(PREF_ENABLED, enabled).apply();
    }

    public static String getBaseUrl() {
        if (!ready()) {
            return DEFAULT_BASE_URL;
        }
        String url = prefs.getString(PREF_BASE_URL, DEFAULT_BASE_URL);
        if (TextUtils.isEmpty(url)) {
            url = DEFAULT_BASE_URL;
        }
        while (url.endsWith("/")) {
            url = url.substring(0, url.length() - 1);
        }
        return url;
    }

    public static void setBaseUrl(String baseUrl) {
        if (!ready()) {
            return;
        }
        prefs.edit().putString(PREF_BASE_URL, baseUrl == null ? "" : baseUrl.trim()).apply();
    }

    public static String getToken() {
        if (!ready()) {
            return "";
        }
        String token = prefs.getString(PREF_TOKEN, "");
        return token == null ? "" : token;
    }

    public static void setToken(String token) {
        if (!ready()) {
            return;
        }
        prefs.edit().putString(PREF_TOKEN, token == null ? "" : token.trim()).apply();
    }

    public static boolean isAutoSkipEnabled() {
        return !ready() || prefs.getBoolean(PREF_AUTO_SKIP, true);
    }

    public static boolean isSkipPingEnabled() {
        return !ready() || prefs.getBoolean(PREF_SKIP_PING, true);
    }

    public static boolean isSameSkipPing() {
        return ready() && prefs.getBoolean(PREF_SAME_SKIP_PING, false);
    }

    public static void setAutoSkipEnabled(boolean enabled) {
        if (!ready()) {
            return;
        }
        prefs.edit().putBoolean(PREF_AUTO_SKIP, enabled).apply();
    }

    public static boolean isAutoEnqueueEnabled() {
        return !ready() || prefs.getBoolean(PREF_AUTO_ENQUEUE, true);
    }

    public static void setAutoEnqueueEnabled(boolean enabled) {
        if (!ready()) {
            return;
        }
        prefs.edit().putBoolean(PREF_AUTO_ENQUEUE, enabled).apply();
    }

    public static void putOriginalFeedUrl(long feedId, @Nullable String originalUrl) {
        if (!ready() || feedId <= 0 || TextUtils.isEmpty(originalUrl)) {
            return;
        }
        prefs.edit().putString(KEY_ORIGINAL_URL_PREFIX + feedId, originalUrl).apply();
    }

    @Nullable
    public static String getOriginalFeedUrl(long feedId) {
        if (!ready() || feedId <= 0) {
            return null;
        }
        String value = prefs.getString(KEY_ORIGINAL_URL_PREFIX + feedId, null);
        return TextUtils.isEmpty(value) ? null : value;
    }

    public static void putPodcastId(long feedId, @Nullable String podcastId) {
        if (!ready() || feedId <= 0 || TextUtils.isEmpty(podcastId)) {
            return;
        }
        prefs.edit().putString(KEY_PODCAST_ID_PREFIX + feedId, podcastId).apply();
    }

    @Nullable
    public static String getPodcastId(long feedId) {
        if (!ready() || feedId <= 0) {
            return null;
        }
        String value = prefs.getString(KEY_PODCAST_ID_PREFIX + feedId, null);
        return TextUtils.isEmpty(value) ? null : value;
    }

    public static void putProxiedFeedUrl(long feedId, @Nullable String proxiedUrl) {
        if (!ready() || feedId <= 0 || TextUtils.isEmpty(proxiedUrl)) {
            return;
        }
        prefs.edit().putString(KEY_PROXIED_URL_PREFIX + feedId, proxiedUrl).apply();
    }

    @Nullable
    public static String getProxiedFeedUrl(long feedId) {
        if (!ready() || feedId <= 0) {
            return null;
        }
        String value = prefs.getString(KEY_PROXIED_URL_PREFIX + feedId, null);
        return TextUtils.isEmpty(value) ? null : value;
    }

    public static boolean isProxied(long feedId) {
        return getProxiedFeedUrl(feedId) != null && getOriginalFeedUrl(feedId) != null;
    }

    public static void clearProxiedFeedUrl(long feedId) {
        if (!ready() || feedId <= 0) {
            return;
        }
        prefs.edit().remove(KEY_PROXIED_URL_PREFIX + feedId).apply();
    }

    public static void clearProxyMapping(long feedId) {
        if (!ready() || feedId <= 0) {
            return;
        }
        prefs.edit()
                .remove(KEY_ORIGINAL_URL_PREFIX + feedId)
                .remove(KEY_PODCAST_ID_PREFIX + feedId)
                .remove(KEY_PROXIED_URL_PREFIX + feedId)
                .apply();
        removePendingFeedId(feedId);
    }

    @NonNull
    public static String getDisplayFeedUrl(long feedId, @Nullable String downloadUrl) {
        String original = getOriginalFeedUrl(feedId);
        if (!TextUtils.isEmpty(original)) {
            return original;
        }
        return downloadUrl == null ? "" : downloadUrl;
    }

    /**
     * If {@code url} is a stored AdMark proxy download URL, returns the matching original
     * feed URL. Otherwise returns null.
     */
    @Nullable
    public static String getOriginalUrlForProxied(@Nullable String url) {
        if (!ready() || TextUtils.isEmpty(url)) {
            return null;
        }
        for (String key : prefs.getAll().keySet()) {
            if (!key.startsWith(KEY_PROXIED_URL_PREFIX)) {
                continue;
            }
            String proxied = prefs.getString(key, null);
            if (!url.equals(proxied)) {
                continue;
            }
            String feedId = key.substring(KEY_PROXIED_URL_PREFIX.length());
            String original = prefs.getString(KEY_ORIGINAL_URL_PREFIX + feedId, null);
            return TextUtils.isEmpty(original) ? null : original;
        }
        return null;
    }

    public static void addPendingFeedId(long feedId) {
        if (!ready() || feedId <= 0) {
            return;
        }
        Set<String> pending = new HashSet<>(prefs.getStringSet(KEY_PENDING_FEED_IDS, Collections.emptySet()));
        pending.add(String.valueOf(feedId));
        prefs.edit().putStringSet(KEY_PENDING_FEED_IDS, pending).apply();
    }

    public static void removePendingFeedId(long feedId) {
        if (!ready() || feedId <= 0) {
            return;
        }
        Set<String> pending = new HashSet<>(prefs.getStringSet(KEY_PENDING_FEED_IDS, Collections.emptySet()));
        if (pending.remove(String.valueOf(feedId))) {
            prefs.edit().putStringSet(KEY_PENDING_FEED_IDS, pending).apply();
        }
    }

    @NonNull
    public static Set<Long> getPendingFeedIds() {
        if (!ready()) {
            return Collections.emptySet();
        }
        Set<String> pending = prefs.getStringSet(KEY_PENDING_FEED_IDS, Collections.emptySet());
        Set<Long> ids = new HashSet<>();
        for (String value : pending) {
            try {
                ids.add(Long.parseLong(value));
            } catch (NumberFormatException ignored) {
                // skip
            }
        }
        return ids;
    }

    public static boolean hasPendingProxies() {
        return !getPendingFeedIds().isEmpty();
    }

    public static void addPendingAuthItemId(long itemId) {
        if (!ready() || itemId <= 0) {
            return;
        }
        Set<String> pending = new HashSet<>(prefs.getStringSet(KEY_PENDING_AUTH_ITEM_IDS, Collections.emptySet()));
        pending.add(String.valueOf(itemId));
        prefs.edit().putStringSet(KEY_PENDING_AUTH_ITEM_IDS, pending).apply();
    }

    public static void removePendingAuthItemId(long itemId) {
        if (!ready() || itemId <= 0) {
            return;
        }
        Set<String> pending = new HashSet<>(prefs.getStringSet(KEY_PENDING_AUTH_ITEM_IDS, Collections.emptySet()));
        if (pending.remove(String.valueOf(itemId))) {
            prefs.edit().putStringSet(KEY_PENDING_AUTH_ITEM_IDS, pending).apply();
        }
    }

    public static void clearPendingAuthItemIds() {
        if (!ready()) {
            return;
        }
        prefs.edit().remove(KEY_PENDING_AUTH_ITEM_IDS).apply();
    }

    @NonNull
    public static Set<Long> getPendingAuthItemIds() {
        if (!ready()) {
            return Collections.emptySet();
        }
        Set<String> pending = prefs.getStringSet(KEY_PENDING_AUTH_ITEM_IDS, Collections.emptySet());
        Set<Long> ids = new HashSet<>();
        for (String value : pending) {
            try {
                ids.add(Long.parseLong(value));
            } catch (NumberFormatException ignored) {
                // skip
            }
        }
        return ids;
    }

    public static void setProxyStatus(@NonNull String status, @Nullable String detail) {
        if (!ready()) {
            return;
        }
        prefs.edit()
                .putString(KEY_PROXY_STATUS, status)
                .putString(KEY_PROXY_STATUS_DETAIL, detail == null ? "" : detail)
                .apply();
    }

    @NonNull
    public static String getProxyStatus() {
        if (!ready()) {
            return STATUS_IDLE;
        }
        String status = prefs.getString(KEY_PROXY_STATUS, STATUS_IDLE);
        return status == null ? STATUS_IDLE : status;
    }

    @NonNull
    public static String getProxyStatusDetail() {
        if (!ready()) {
            return "";
        }
        String detail = prefs.getString(KEY_PROXY_STATUS_DETAIL, "");
        return detail == null ? "" : detail;
    }

    public static boolean isMigrationDone() {
        return ready() && prefs.getBoolean(KEY_MIGRATION_DONE, false);
    }

    public static void setMigrationDone(boolean done) {
        if (!ready()) {
            return;
        }
        prefs.edit().putBoolean(KEY_MIGRATION_DONE, done).apply();
    }

    public static void putExpectedAudioSha256(@NonNull String key, @Nullable String sha256) {
        if (!ready() || TextUtils.isEmpty(key) || TextUtils.isEmpty(sha256)) {
            return;
        }
        prefs.edit().putString(KEY_MEDIA_SHA_PREFIX + key, sha256.trim().toLowerCase(Locale.ROOT)).apply();
    }

    @Nullable
    public static String getExpectedAudioSha256(@Nullable String key) {
        if (!ready() || TextUtils.isEmpty(key)) {
            return null;
        }
        String value = prefs.getString(KEY_MEDIA_SHA_PREFIX + key, null);
        return TextUtils.isEmpty(value) ? null : value;
    }

    public static void clearExpectedAudioSha256(@Nullable String key) {
        if (!ready() || TextUtils.isEmpty(key)) {
            return;
        }
        prefs.edit().remove(KEY_MEDIA_SHA_PREFIX + key).apply();
    }

    public static boolean isFeedIncluded(long feedId) {
        if (!ready() || feedId <= 0) {
            return false;
        }
        return prefs.getBoolean(KEY_INCLUDE_PREFIX + feedId, false);
    }

    public static long getFeedIncludeSinceMillis(long feedId) {
        if (!ready() || feedId <= 0) {
            return 0L;
        }
        return prefs.getLong(KEY_INCLUDE_SINCE_PREFIX + feedId, 0L);
    }

    public static void setFeedIncluded(long feedId, boolean included) {
        if (!ready() || feedId <= 0) {
            return;
        }
        SharedPreferences.Editor edit = prefs.edit();
        if (included) {
            boolean wasIncluded = prefs.getBoolean(KEY_INCLUDE_PREFIX + feedId, false);
            edit.putBoolean(KEY_INCLUDE_PREFIX + feedId, true);
            if (!wasIncluded || prefs.getLong(KEY_INCLUDE_SINCE_PREFIX + feedId, 0L) <= 0L) {
                edit.putLong(KEY_INCLUDE_SINCE_PREFIX + feedId, System.currentTimeMillis());
            }
        } else {
            edit.putBoolean(KEY_INCLUDE_PREFIX + feedId, false);
            edit.remove(KEY_INCLUDE_SINCE_PREFIX + feedId);
        }
        edit.apply();
    }

    public static void putScanSummary(@NonNull String key, @Nullable String summary) {
        if (!ready() || TextUtils.isEmpty(key) || TextUtils.isEmpty(summary)) {
            return;
        }
        prefs.edit().putString(KEY_SCAN_PREFIX + key, summary).apply();
    }

    @Nullable
    public static String getScanSummary(@Nullable String key) {
        if (!ready() || TextUtils.isEmpty(key)) {
            return null;
        }
        String value = prefs.getString(KEY_SCAN_PREFIX + key, null);
        return TextUtils.isEmpty(value) ? null : value;
    }

    public static void removeScanSummary(@NonNull String key) {
        if (!ready() || TextUtils.isEmpty(key)) {
            return;
        }
        prefs.edit().remove(KEY_SCAN_PREFIX + key).remove(KEY_SCAN_ERROR_PREFIX + key).apply();
    }

    /** Technical error report of the last failed scan ("short\n\ndetails"). */
    public static void putScanError(@NonNull String key, @Nullable String error) {
        if (!ready() || TextUtils.isEmpty(key)) {
            return;
        }
        if (TextUtils.isEmpty(error)) {
            prefs.edit().remove(KEY_SCAN_ERROR_PREFIX + key).apply();
        } else {
            prefs.edit().putString(KEY_SCAN_ERROR_PREFIX + key,
                    error.length() > 8000 ? error.substring(0, 8000) : error).apply();
        }
    }

    @Nullable
    public static String getScanError(@Nullable String key) {
        if (!ready() || TextUtils.isEmpty(key)) {
            return null;
        }
        String value = prefs.getString(KEY_SCAN_ERROR_PREFIX + key, null);
        return TextUtils.isEmpty(value) ? null : value;
    }

    /** Keys of all stored scan summaries, without the prefix. */
    @NonNull
    public static java.util.List<String> getScanSummaryKeys() {
        java.util.List<String> keys = new java.util.ArrayList<>();
        if (!ready()) {
            return keys;
        }
        for (String key : prefs.getAll().keySet()) {
            if (key.startsWith(KEY_SCAN_PREFIX)) {
                keys.add(key.substring(KEY_SCAN_PREFIX.length()));
            }
        }
        return keys;
    }

    /** Most-recently-updated ordering of scan summary keys (CSV). */
    @NonNull
    public static String getScanOrder() {
        String order = ready() ? prefs.getString(KEY_SCAN_ORDER, null) : null;
        return order == null ? "" : order;
    }

    public static void putScanOrder(@NonNull String order) {
        if (!ready()) {
            return;
        }
        prefs.edit().putString(KEY_SCAN_ORDER, order).apply();
    }

    /** Raw "count|savedMs" totals of skipped ads; parsed by net:admark. */
    public static void setSkipStats(@Nullable String encoded) {
        if (!ready()) {
            return;
        }
        prefs.edit().putString(KEY_SKIP_STATS, encoded == null ? "" : encoded).apply();
    }

    @NonNull
    public static String getSkipStats() {
        String value = ready() ? prefs.getString(KEY_SKIP_STATS, null) : null;
        return value == null ? "" : value;
    }

    /** Last auth failure message, shown on the Admark settings screen. */
    public static void setAuthError(@Nullable String message) {
        if (!ready()) {
            return;
        }
        prefs.edit().putString(KEY_AUTH_ERROR, message == null ? "" : message).apply();
    }

    @NonNull
    public static String getAuthError() {
        if (!ready()) {
            return "";
        }
        String value = prefs.getString(KEY_AUTH_ERROR, "");
        return value == null ? "" : value;
    }

    public static void clearAuthError() {
        if (!ready()) {
            return;
        }
        prefs.edit().remove(KEY_AUTH_ERROR).apply();
    }

    /** Consecutive feed refresh failures, used to damp revert-to-original flapping. */
    public static int getRefreshFailureCount(long feedId) {
        return ready() && feedId > 0 ? prefs.getInt(KEY_REFRESH_FAIL_PREFIX + feedId, 0) : 0;
    }

    public static void setRefreshFailureCount(long feedId, int count) {
        if (!ready() || feedId <= 0) {
            return;
        }
        prefs.edit().putInt(KEY_REFRESH_FAIL_PREFIX + feedId, Math.max(0, count)).apply();
    }

    /** Memoized SHA-256 of a downloaded file, keyed by path|size|mtime signature. */
    @Nullable
    public static String getCachedAudioSha(@Nullable String signature) {
        if (!ready() || TextUtils.isEmpty(signature)) {
            return null;
        }
        String value = prefs.getString(KEY_SHA_CACHE_PREFIX + signature, null);
        return TextUtils.isEmpty(value) ? null : value;
    }

    public static void putCachedAudioSha(@Nullable String signature, @Nullable String hex) {
        if (!ready() || TextUtils.isEmpty(signature) || TextUtils.isEmpty(hex)) {
            return;
        }
        StringBuilder order = new StringBuilder(signature);
        for (String previous : prefs.getString(KEY_SHA_CACHE_ORDER, "").split(",", -1)) {
            if (!TextUtils.isEmpty(previous) && !previous.equals(signature)) {
                order.append(',').append(previous);
            }
        }
        SharedPreferences.Editor editor = prefs.edit();
        editor.putString(KEY_SHA_CACHE_PREFIX + signature, hex);
        String[] entries = order.toString().split(",", -1);
        if (entries.length > SHA_CACHE_MAX_ENTRIES) {
            StringBuilder kept = new StringBuilder();
            for (int i = 0; i < entries.length; i++) {
                if (i < SHA_CACHE_MAX_ENTRIES) {
                    if (kept.length() > 0) {
                        kept.append(',');
                    }
                    kept.append(entries[i]);
                } else if (!TextUtils.isEmpty(entries[i])) {
                    editor.remove(KEY_SHA_CACHE_PREFIX + entries[i]);
                }
            }
            editor.putString(KEY_SHA_CACHE_ORDER, kept.toString());
        } else {
            editor.putString(KEY_SHA_CACHE_ORDER, order.toString());
        }
        editor.apply();
    }

    /** Highest reconcile generation that completed successfully on this device. */
    public static int getReconcileVersion() {
        return ready() ? prefs.getInt(KEY_RECONCILE_VERSION, 0) : 0;
    }

    public static void setReconcileVersion(int version) {
        if (ready()) {
            prefs.edit().putInt(KEY_RECONCILE_VERSION, version).apply();
        }
    }

    /** Alto subject (or email) the last successful reconcile ran as. */
    @Nullable
    public static String getReconciledAccount() {
        return ready() ? prefs.getString(KEY_RECONCILED_ACCOUNT, null) : null;
    }

    public static void setReconciledAccount(@Nullable String account) {
        if (ready()) {
            prefs.edit().putString(KEY_RECONCILED_ACCOUNT, account).apply();
        }
    }
}
