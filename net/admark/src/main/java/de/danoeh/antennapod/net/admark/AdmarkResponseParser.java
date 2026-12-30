package de.danoeh.antennapod.net.admark;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class AdmarkResponseParser {
    private AdmarkResponseParser() {
    }

    public static AdmarkSubscriptionResult parseSubscription(String body) throws JSONException {
        if (body == null || body.trim().isEmpty()) {
            return new AdmarkSubscriptionResult(null, null, null, null);
        }
        JSONObject root = new JSONObject(body);
        return parseSubscriptionObject(root);
    }

    /**
     * Parses the GET /api/subscriptions listing, accepting both a bare array
     * and an object wrapping the array under "subscriptions".
     */
    @NonNull
    public static java.util.List<AdmarkSubscriptionResult> parseSubscriptions(String body)
            throws JSONException {
        java.util.List<AdmarkSubscriptionResult> result = new ArrayList<>();
        if (body == null || body.trim().isEmpty()) {
            return result;
        }
        String trimmed = body.trim();
        JSONArray array;
        if (trimmed.startsWith("[")) {
            array = new JSONArray(trimmed);
        } else {
            JSONObject root = new JSONObject(trimmed);
            array = root.optJSONArray("subscriptions");
            if (array == null) {
                return result;
            }
        }
        for (int i = 0; i < array.length(); i++) {
            JSONObject entry = array.optJSONObject(i);
            if (entry != null) {
                result.add(parseSubscriptionObject(entry));
            }
        }
        return result;
    }

    private static AdmarkSubscriptionResult parseSubscriptionObject(JSONObject root) throws JSONException {
        String id = firstString(root, AdmarkApiPaths.JSON_ID, "podcast_id", "podcastId");
        String proxied = firstString(root, AdmarkApiPaths.JSON_PROXIED_FEED_URL, "proxiedFeedUrl");
        String feedUrl = firstString(root, AdmarkApiPaths.JSON_FEED_URL, "original_feed_url", "originalFeedUrl");
        String accessToken = firstString(root, AdmarkApiPaths.JSON_ACCESS_TOKEN, "accessToken");
        String adMode = firstString(root, AdmarkApiPaths.JSON_AD_MODE, "adMode");
        int window = root.optInt(AdmarkApiPaths.JSON_EDGE_WINDOW_SECONDS, 600);
        AdmarkAdModeSuggestion suggestion = parseSuggestion(root.optJSONObject(AdmarkApiPaths.JSON_SUGGESTION));
        List<AdmarkAnalysisWindow> windows = parseWindows(root.optJSONArray(
                AdmarkApiPaths.JSON_ANALYSIS_WINDOWS));
        String windowsSource = firstString(root, AdmarkApiPaths.JSON_ANALYSIS_WINDOWS_SOURCE);
        AdmarkSubscriptionResult result = new AdmarkSubscriptionResult(id, proxied, feedUrl, accessToken,
                adMode, window, suggestion, windows, windowsSource);
        Object active = root.opt("active");
        if (active instanceof Boolean) {
            result.setActive((Boolean) active);
        }
        return result;
    }

    @Nullable
    public static AdmarkAdModeSuggestion parseSuggestion(JSONObject object) {
        if (object == null) {
            return null;
        }
        String mode = firstString(object, AdmarkApiPaths.JSON_AD_MODE, "adMode");
        if (mode == null || mode.isEmpty()) {
            return null;
        }
        int window = object.optInt(AdmarkApiPaths.JSON_EDGE_WINDOW_SECONDS, 600);
        double confidence = object.optDouble(AdmarkApiPaths.JSON_CONFIDENCE, 0);
        String reason = firstString(object, AdmarkApiPaths.JSON_REASON);
        int sample = object.optInt(AdmarkApiPaths.JSON_SAMPLE_SIZE, 0);
        List<AdmarkAnalysisWindow> windows = parseWindows(object.optJSONArray(AdmarkApiPaths.JSON_WINDOWS));
        return new AdmarkAdModeSuggestion(mode, window, confidence, reason, sample, windows);
    }

    @NonNull
    static List<AdmarkAnalysisWindow> parseWindows(@Nullable JSONArray array) {
        List<AdmarkAnalysisWindow> windows = new ArrayList<>();
        if (array == null) {
            return windows;
        }
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.optJSONObject(i);
            AdmarkAnalysisWindow window = AdmarkAnalysisWindow.fromJson(item);
            if (window != null) {
                windows.add(window);
            }
        }
        return windows;
    }

    public static AdmarkEpisodeMarks parse(String body) throws JSONException {
        if (body == null || body.trim().isEmpty()) {
            return AdmarkEpisodeMarks.missing();
        }
        JSONObject root = new JSONObject(body);
        String jobId = firstString(root, "job_id", "jobId");
        AdmarkEpisodeMarks.Status status = parseStatus(root.optString("status", ""));
        JSONArray segmentsArray = firstArray(root, "segments");
        List<AdmarkSkipRange> ranges = new ArrayList<>();
        if (segmentsArray != null) {
            for (int i = 0; i < segmentsArray.length(); i++) {
                JSONObject item = segmentsArray.getJSONObject(i);
                AdmarkSkipRange range = parseRange(item);
                if (range != null && range.isValid()) {
                    ranges.add(range);
                }
            }
        }
        if (status == AdmarkEpisodeMarks.Status.UNKNOWN && !ranges.isEmpty()) {
            status = AdmarkEpisodeMarks.Status.READY;
        }
        if (status == AdmarkEpisodeMarks.Status.UNKNOWN && jobId != null && !jobId.isEmpty()) {
            status = AdmarkEpisodeMarks.Status.PENDING;
        }
        if (status == AdmarkEpisodeMarks.Status.READY && ranges.isEmpty()
                && (root.has("start") || root.has("end"))) {
            AdmarkSkipRange single = parseRange(root);
            if (single != null && single.isValid()) {
                ranges.add(single);
            }
        }
        String audioSha256 = firstString(root, AdmarkApiPaths.JSON_AUDIO_SHA256, "audioSha256");
        String transcriptEngine = firstString(root, "transcript_engine", "transcriptEngine");
        String transcriptModel = firstString(root, "transcript_model", "transcriptModel");
        boolean deduped = root.optBoolean("deduped", false);
        boolean cachedFlag = root.optBoolean("cached", false);
        JSONObject progress = root.optJSONObject("progress");
        String stage = progress == null ? null : progress.optString("stage", null);
        int percent = progress == null || progress.isNull("percent") ? -1 : progress.optInt("percent", -1);
        if ("failed".equals(stage)) {
            status = AdmarkEpisodeMarks.Status.FAILED;
        }
        AdmarkEpisodeMarks marks = new AdmarkEpisodeMarks(status, ranges, jobId, audioSha256)
                .withProgress(stage, percent)
                .withAnalysisInfo(transcriptEngine, transcriptModel, deduped, cachedFlag);
        String errorCode = firstString(root, "error_code", "errorCode");
        String errorMessage = null;
        Object errorObj = root.opt("error");
        if (errorObj instanceof JSONObject) {
            JSONObject err = (JSONObject) errorObj;
            if (errorCode == null) {
                errorCode = firstString(err, "code");
            }
            errorMessage = firstString(err, "message");
        } else if (errorObj instanceof String && !((String) errorObj).isEmpty()) {
            errorMessage = (String) errorObj;
        }
        String description = firstString(root, "error_description", "errorDescription");
        if (description != null) {
            errorMessage = errorMessage == null ? description : errorMessage + " — " + description;
        }
        Object detail = root.opt("error_detail");
        String errorDetail = detail == null || detail == JSONObject.NULL ? null
                : (detail instanceof JSONObject ? ((JSONObject) detail).toString(2) : String.valueOf(detail));
        if (errorCode != null || errorMessage != null || errorDetail != null) {
            marks.withError(errorCode, errorMessage, errorDetail);
        }
        return marks;
    }

    private static AdmarkSkipRange parseRange(JSONObject item) {
        Double startSec = readSeconds(item, "start", "startTime", "start_time");
        Double endSec = readSeconds(item, "end", "endTime", "end_time");
        if (startSec == null || endSec == null) {
            return null;
        }
        long startMs = Math.round(startSec * 1000.0);
        long endMs = Math.round(endSec * 1000.0);
        String label = item.optString("label", item.optString("title", "ad"));
        return new AdmarkSkipRange(startMs, endMs, label);
    }

    private static Double readSeconds(JSONObject item, String... keys) {
        for (String key : keys) {
            if (item.has(key) && !item.isNull(key)) {
                return item.optDouble(key);
            }
        }
        return null;
    }

    private static JSONArray firstArray(JSONObject root, String... keys) {
        for (String key : keys) {
            JSONArray array = root.optJSONArray(key);
            if (array != null) {
                return array;
            }
        }
        return null;
    }

    private static String firstString(JSONObject root, String... keys) {
        for (String key : keys) {
            if (!root.has(key) || root.isNull(key)) {
                continue;
            }
            String value = root.optString(key, null);
            if (value != null && !value.isEmpty()) {
                return value;
            }
        }
        return null;
    }

    private static AdmarkEpisodeMarks.Status parseStatus(String raw) {
        if (raw == null || raw.isEmpty()) {
            return AdmarkEpisodeMarks.Status.UNKNOWN;
        }
        switch (raw.toLowerCase(Locale.ROOT)) {
            case "succeeded":
            case "ready":
            case "complete":
            case "completed":
            case "done":
                return AdmarkEpisodeMarks.Status.READY;
            case "running":
            case "pending":
            case "processing":
            case "queued":
                return AdmarkEpisodeMarks.Status.PENDING;
            case "missing":
            case "not_found":
            case "none":
                return AdmarkEpisodeMarks.Status.MISSING;
            case "failed":
            case "error":
                return AdmarkEpisodeMarks.Status.FAILED;
            default:
                return AdmarkEpisodeMarks.Status.UNKNOWN;
        }
    }

    /** Parses GET /api/stats/feeds into stats keyed by normalized feed url. */
    @NonNull
    public static java.util.Map<String, AdmarkSeriesStats> parseFeedStats(@Nullable String body)
            throws JSONException {
        java.util.Map<String, AdmarkSeriesStats> out = new java.util.LinkedHashMap<>();
        if (body == null || body.trim().isEmpty()) {
            return out;
        }
        JSONArray feeds = new JSONObject(body).optJSONArray("feeds");
        if (feeds == null) {
            return out;
        }
        for (int i = 0; i < feeds.length(); i++) {
            JSONObject f = feeds.optJSONObject(i);
            if (f == null) {
                continue;
            }
            String url = AdmarkSeriesStats.normalizeFeedUrl(f.optString("feed_url", ""));
            if (url.isEmpty()) {
                continue;
            }
            Integer rank = f.isNull("rank") ? null : Integer.valueOf(f.optInt("rank"));
            out.put(url, new AdmarkSeriesStats(url,
                    f.optInt("analyzed_episodes", 0),
                    f.optDouble("analyzed_playtime_seconds", 0),
                    f.optDouble("ad_seconds", 0),
                    f.optDouble("ad_percent", 0),
                    f.optDouble("avg_ads_per_episode", 0),
                    rank,
                    f.optInt("rated_feeds", 0),
                    AdmarkSeriesStats.Tier.parse(f.isNull("tier") ? null : f.optString("tier"))));
        }
        return out;
    }
}
