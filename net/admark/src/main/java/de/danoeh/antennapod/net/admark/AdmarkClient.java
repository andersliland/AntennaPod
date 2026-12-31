package de.danoeh.antennapod.net.admark;

import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.danoeh.antennapod.model.feed.Feed;
import de.danoeh.antennapod.model.feed.FeedItem;
import de.danoeh.antennapod.model.feed.FeedMedia;
import de.danoeh.antennapod.net.common.AntennapodHttpClient;
import de.danoeh.antennapod.net.telemetry.Telemetry;
import de.danoeh.antennapod.storage.preferences.AdmarkPreferences;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

public class AdmarkClient {
    private static final String TAG = "AdmarkClient";
    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");
    private static final int CONNECT_TIMEOUT_MS = 10000;
    /** The cold-start proxy holds API requests while KEDA scales AdMark up. */
    private static final int READ_TIMEOUT_MS = 30000;
    private static final int CALL_TIMEOUT_MS = 45000;
    private static final int BODY_READ_LIMIT = 64 * 1024;
    private static final ThreadLocal<AdmarkColdStart.Listener> COLD_LISTENER = new ThreadLocal<>();

    /** Raw HTTP outcome after cold-start handling. */
    static final class Result {
        final String method;
        final String url;
        final int code;
        final String body;
        final String contentType;
        final String requestId;
        final String serverVersion;
        final long durationMs;
        final int attempts;

        Result(String method, String url, int code, String body, String contentType, String requestId,
                String serverVersion, long durationMs, int attempts) {
            this.method = method;
            this.url = url;
            this.code = code;
            this.body = body;
            this.contentType = contentType;
            this.requestId = requestId;
            this.serverVersion = serverVersion;
            this.durationMs = durationMs;
            this.attempts = attempts;
        }

        boolean ok() {
            return code >= 200 && code < 300;
        }
    }

    /** Progress callback for cold starts on the current thread (UI "starting up" state). */
    public static void setColdStartListener(@Nullable AdmarkColdStart.Listener listener) {
        if (listener == null) {
            COLD_LISTENER.remove();
        } else {
            COLD_LISTENER.set(listener);
        }
    }

    /**
     * Executes a request, waiting for a cold AdMark: the coldproxy booting page,
     * 502/503/504 and read timeouts while the pod starts are retried with
     * exponential backoff for up to {@link AdmarkColdStart#MAX_WAIT_MS}.
     * Everything else surfaces as a detailed {@link AdmarkHttpException}.
     */
    private Result execute(Request.Builder builder, boolean idempotent) throws IOException {
        OkHttpClient scoped = AntennapodHttpClient.getHttpClient().newBuilder()
                .connectTimeout(CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .readTimeout(READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .callTimeout(CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .build();
        String requestId = "ap-" + UUID.randomUUID().toString().replace("-", "").substring(0, 20);
        builder.header("X-Request-ID", requestId);
        builder.header("Accept", "application/json");
        Request request = builder.build();
        // Network interceptor runs per hop, so device details never follow a
        // redirect to another host.
        scoped = scoped.newBuilder()
                .addNetworkInterceptor(AdmarkDeviceInfo.interceptor(request.url()))
                .build();
        String method = request.method();
        String url = redact(request.url());
        String expectedHost = request.url().host();
        long started = SystemClock.elapsedRealtime();
        int attempt = 0;
        boolean retriedAuth = false;
        String lastReason = null;
        while (true) {
            attempt++;
            long elapsed = SystemClock.elapsedRealtime() - started;
            try (Response response = scoped.newCall(request).execute()) {
                String body = readBody(response);
                String contentType = response.header("Content-Type");
                String finalHost = response.request().url().host();
                AdmarkColdStart.Verdict verdict = AdmarkColdStart.classify(response.code(), contentType,
                        response.header("Retry-After"), finalHost, expectedHost, body);
                String rid = firstNonEmpty(response.header("X-Request-ID"), requestId);
                long duration = SystemClock.elapsedRealtime() - started;
                if (!retriedAuth && (response.code() == 401 || response.code() == 403
                        || verdict == AdmarkColdStart.Verdict.AUTH_REDIRECT)) {
                    retriedAuth = true;
                    String refreshed = retryFreshToken();
                    if (!TextUtils.isEmpty(refreshed)) {
                        builder.header("Authorization", "Bearer " + refreshed);
                        request = builder.build();
                        continue;
                    }
                }
                switch (verdict) {
                    case WAKING:
                        lastReason = "HTTP " + response.code() + " " + (contentType == null ? "" : contentType);
                        if (duration < AdmarkColdStart.MAX_WAIT_MS) {
                            waitForWake(duration, attempt, lastReason);
                            continue;
                        }
                        throw new AdmarkHttpException.Builder(AdmarkHttpException.Kind.COLD_START_TIMEOUT, method, url)
                                .status(response.code()).requestId(rid).contentType(contentType).body(body)
                                .serverMessage("AdMark did not finish starting within "
                                        + (AdmarkColdStart.MAX_WAIT_MS / 1000) + " s")
                                .durationMs(duration).attempts(attempt).build();
                    case AUTH_REDIRECT:
                        throw new AdmarkHttpException.Builder(AdmarkHttpException.Kind.AUTH_REDIRECT, method, url)
                                .status(response.code()).requestId(rid).contentType(contentType).body(body)
                                .serverMessage("Redirected to " + redact(response.request().url())
                                        + " (token rejected by the edge? sign in with Alto again)")
                                .durationMs(duration).attempts(attempt).build();
                    case UNEXPECTED:
                        throw new AdmarkHttpException.Builder(AdmarkHttpException.Kind.UNEXPECTED_BODY, method, url)
                                .status(response.code()).requestId(rid).contentType(contentType).body(body)
                                .serverMessage("Expected JSON from the AdMark API")
                                .durationMs(duration).attempts(attempt).build();
                    default:
                        return new Result(method, url, response.code(), body, contentType, rid,
                                response.header("X-Admark-Version"), duration, attempt);
                }
            } catch (AdmarkHttpException e) {
                Log.e(TAG, e.getDetails());
                reportTelemetry(e);
                throw e;
            } catch (IOException e) {
                long duration = SystemClock.elapsedRealtime() - started;
                boolean waking = e instanceof SocketTimeoutException || e instanceof ConnectException
                        || (e instanceof InterruptedIOException && "timeout".equals(e.getMessage()));
                boolean retryable = waking && (idempotent || attempt == 1);
                if (retryable && duration < AdmarkColdStart.MAX_WAIT_MS) {
                    lastReason = e.getClass().getSimpleName() + ": " + e.getMessage();
                    waitForWake(duration, attempt, lastReason);
                    continue;
                }
                AdmarkHttpException wrapped = new AdmarkHttpException.Builder(
                        waking && duration >= AdmarkColdStart.MAX_WAIT_MS
                                ? AdmarkHttpException.Kind.COLD_START_TIMEOUT : AdmarkHttpException.Kind.TRANSPORT,
                        method, url)
                        .requestId(requestId).serverMessage(lastReason)
                        .durationMs(duration).attempts(attempt).build(e);
                Log.e(TAG, wrapped.getDetails());
                reportTelemetry(wrapped);
                throw wrapped;
            }
        }
    }

    private static void waitForWake(long elapsedMs, int attempt, String reason) throws IOException {
        AdmarkColdStart.Listener listener = COLD_LISTENER.get();
        if (listener != null) {
            try {
                listener.onWaking(elapsedMs, attempt, reason);
            } catch (RuntimeException e) {
                Log.w(TAG, "cold-start listener failed", e);
            }
        }
        long delay = AdmarkColdStart.backoffMs(attempt - 1);
        Log.i(TAG, "AdMark is starting up (" + reason + "); retry " + attempt + " in " + delay + " ms, waited "
                + elapsedMs + " ms");
        try {
            Thread.sleep(delay);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("interrupted while waiting for AdMark to start");
        }
    }

    private static String readBody(Response response) throws IOException {
        if (response.body() == null) {
            return "";
        }
        okio.BufferedSource source = response.body().source();
        source.request(BODY_READ_LIMIT);
        long size = Math.min(source.getBuffer().size(), BODY_READ_LIMIT);
        return source.getBuffer().clone().readUtf8(size);
    }

    private static void reportTelemetry(AdmarkHttpException e) {
        Telemetry.reportAdmarkError(e.getKind().name(), e.getStatus(), e.getServerCode(), e.getDurationMs(),
                e.getAttempts());
    }

    /** Builds a detailed exception for a non-success JSON response. */
    static AdmarkHttpException httpError(Result r) {
        String code = null;
        String message = null;
        String rid = r.requestId;
        try {
            JSONObject root = new JSONObject(r.body);
            JSONObject err = root.optJSONObject("error");
            if (err != null) {
                code = emptyToNull(err.optString("code", null));
                message = emptyToNull(err.optString("message", null));
                rid = firstNonEmpty(emptyToNull(err.optString("request_id", null)), rid);
            }
            if (message == null) {
                Object detail = root.opt("detail");
                message = detail == null ? null : String.valueOf(detail);
            }
            if (code == null) {
                code = emptyToNull(root.optString("error_code", null));
            }
        } catch (JSONException ignored) {
            // Not JSON: the body snippet carries the information.
        }
        AdmarkHttpException e = new AdmarkHttpException.Builder(AdmarkHttpException.Kind.HTTP, r.method, r.url)
                .status(r.code).requestId(rid).serverCode(code).serverMessage(message)
                .contentType(r.contentType).body(r.body).serverVersion(r.serverVersion)
                .durationMs(r.durationMs).attempts(r.attempts).build();
        Log.e(TAG, e.getDetails());
        reportTelemetry(e);
        return e;
    }

    /** Wraps a JSON parse failure of a 2xx body. */
    static AdmarkHttpException parseError(Result r, JSONException cause) {
        AdmarkHttpException e = new AdmarkHttpException.Builder(AdmarkHttpException.Kind.UNEXPECTED_BODY,
                r.method, r.url)
                .status(r.code).requestId(r.requestId).contentType(r.contentType).body(r.body)
                .serverVersion(r.serverVersion).serverMessage("Malformed JSON response")
                .durationMs(r.durationMs).attempts(r.attempts).build(cause);
        Log.e(TAG, e.getDetails());
        reportTelemetry(e);
        return e;
    }

    /** Drops capability tokens from URLs before they are logged or shown. */
    static String redact(HttpUrl url) {
        HttpUrl.Builder b = url.newBuilder();
        for (String name : url.queryParameterNames()) {
            String lower = name.toLowerCase(Locale.ROOT);
            if (lower.contains("token") || lower.contains("key") || lower.contains("secret")) {
                b.setQueryParameter(name, "REDACTED");
            }
        }
        return b.build().toString();
    }

    private static String firstNonEmpty(String a, String b) {
        return TextUtils.isEmpty(a) ? b : a;
    }

    private static String emptyToNull(String s) {
        return TextUtils.isEmpty(s) || "null".equals(s) ? null : s;
    }

    private static AdmarkEpisodeMarks parseMarks(Result r) throws AdmarkHttpException {
        try {
            return AdmarkResponseParser.parse(r.body);
        } catch (JSONException e) {
            throw parseError(r, e);
        }
    }

    public AdmarkEpisodeMarks fetchMarks(@NonNull FeedItem item) throws IOException, JSONException {
        HttpUrl url = buildLookupUrl(item);
        if (url == null) {
            return AdmarkEpisodeMarks.missing();
        }
        Request.Builder builder = new Request.Builder().url(url).get();
        addAuth(builder);
        Result r = execute(builder, true);
        if (r.code == 404) {
            return AdmarkEpisodeMarks.missing();
        }
        if (!r.ok()) {
            throw httpError(r);
        }
        return parseMarks(r);
    }

    public AdmarkEpisodeMarks enqueueAnalyze(@NonNull FeedItem item) throws IOException, JSONException {
        String base = AdmarkPreferences.getBaseUrl();
        if (TextUtils.isEmpty(base)) {
            return AdmarkEpisodeMarks.missing();
        }
        HttpUrl url = HttpUrl.parse(base + AdmarkApiPaths.ANALYZE_PATH);
        if (url == null) {
            return AdmarkEpisodeMarks.failed();
        }
        JSONObject payload = new JSONObject();
        FeedMedia media = item.getMedia();
        if (media != null && !TextUtils.isEmpty(media.getDownloadUrl())) {
            payload.put(AdmarkApiPaths.BODY_ENCLOSURE_URL, media.getDownloadUrl());
        }
        if (!TextUtils.isEmpty(item.getItemIdentifier())) {
            payload.put(AdmarkApiPaths.BODY_EPISODE_GUID, item.getItemIdentifier());
        }
        String feedUrl = resolveOriginalFeedUrl(item.getFeed());
        if (!TextUtils.isEmpty(feedUrl)) {
            payload.put(AdmarkApiPaths.BODY_FEED_URL, feedUrl);
        }
        Feed feed = item.getFeed();
        if (feed != null && !TextUtils.isEmpty(feed.getTitle())) {
            payload.put(AdmarkApiPaths.BODY_PODCAST_TITLE, feed.getTitle());
        }
        if (!TextUtils.isEmpty(item.getTitle())) {
            payload.put(AdmarkApiPaths.BODY_EPISODE_TITLE, item.getTitle());
        }
        RequestBody requestBody = RequestBody.create(payload.toString(), JSON);
        Request.Builder builder = new Request.Builder().url(url).post(requestBody);
        addAuth(builder);
        Result r = execute(builder, false);
        if (!r.ok()) {
            throw httpError(r);
        }
        if (TextUtils.isEmpty(r.body)) {
            return new AdmarkEpisodeMarks(AdmarkEpisodeMarks.Status.PENDING, null);
        }
        return parseMarks(r);
    }

    /**
     * Verifies streamed (not downloaded) audio against the expected hash using
     * the X-Admark-Audio-SHA256 response header of a minimal ranged request.
     */
    public boolean verifyStreamSha(@Nullable String audioUrl, @Nullable String expectedSha)
            throws IOException {
        if (TextUtils.isEmpty(audioUrl) || TextUtils.isEmpty(expectedSha)) {
            return false;
        }
        HttpUrl url = HttpUrl.parse(audioUrl);
        if (url == null) {
            return false;
        }
        OkHttpClient scoped = AntennapodHttpClient.getHttpClient().newBuilder()
                .connectTimeout(CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .readTimeout(READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .callTimeout(CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .build();
        Request request = new Request.Builder().url(url).header("Range", "bytes=0-0").build();
        try (Response response = scoped.newCall(request).execute()) {
            boolean statusOk = response.code() == 200 || response.code() == 206;
            String sha = response.header(AdmarkApiPaths.AUDIO_SHA256_HEADER);
            return statusOk && AdmarkSha256.matches(expectedSha, sha);
        }
    }

    public AdmarkEpisodeMarks fetchJob(@NonNull String jobId) throws IOException, JSONException {
        String base = AdmarkPreferences.getBaseUrl();
        if (TextUtils.isEmpty(base) || TextUtils.isEmpty(jobId)) {
            return AdmarkEpisodeMarks.missing();
        }
        HttpUrl url = HttpUrl.parse(base + AdmarkApiPaths.JOBS_PATH + jobId);
        if (url == null) {
            return AdmarkEpisodeMarks.failed();
        }
        Request.Builder builder = new Request.Builder().url(url).get();
        addAuth(builder);
        Result r = execute(builder, true);
        if (r.code == 404) {
            return AdmarkEpisodeMarks.missing();
        }
        if (!r.ok()) {
            throw httpError(r);
        }
        return parseMarks(r);
    }

    @NonNull
    public AdmarkSubscriptionResult registerSubscription(@NonNull String feedUrl, @Nullable String podcastTitle)
            throws IOException, JSONException {
        return registerSubscription(feedUrl, podcastTitle, null, 0L);
    }

    public AdmarkSubscriptionResult registerSubscription(@NonNull String feedUrl, @Nullable String podcastTitle,
                                                         @Nullable Boolean active, long autoAnalyzeAfterMillis)
            throws IOException, JSONException {
        String base = AdmarkPreferences.getBaseUrl();
        if (TextUtils.isEmpty(base) || TextUtils.isEmpty(feedUrl)) {
            return new AdmarkSubscriptionResult(null, null, feedUrl);
        }
        HttpUrl url = HttpUrl.parse(base + AdmarkApiPaths.SUBSCRIPTIONS_PATH);
        if (url == null) {
            throw new IOException("Invalid admark subscriptions URL");
        }
        JSONObject payload = new JSONObject();
        payload.put(AdmarkApiPaths.BODY_FEED_URL, feedUrl);
        if (!TextUtils.isEmpty(podcastTitle)) {
            payload.put(AdmarkApiPaths.BODY_PODCAST_TITLE, podcastTitle);
        }
        if (active != null) {
            payload.put(AdmarkApiPaths.BODY_ACTIVE, active.booleanValue());
        }
        if (autoAnalyzeAfterMillis > 0L) {
            payload.put(AdmarkApiPaths.BODY_AUTO_ANALYZE_AFTER,
                    iso8601Utc(autoAnalyzeAfterMillis));
        }
        RequestBody requestBody = RequestBody.create(payload.toString(), JSON);
        Request.Builder builder = new Request.Builder().url(url).post(requestBody);
        addAuth(builder);
        Result r = execute(builder, false);
        if (!r.ok()) {
            throw httpError(r);
        }
        AdmarkSubscriptionResult result;
        try {
            result = AdmarkResponseParser.parseSubscription(r.body);
        } catch (JSONException e) {
            throw parseError(r, e);
        }
        if (TextUtils.isEmpty(result.getFeedUrl())) {
            return new AdmarkSubscriptionResult(result.getId(), result.getProxiedFeedUrl(),
                    feedUrl, result.getAccessToken(), result.getAdMode(),
                    result.getEdgeWindowSeconds(), result.getSuggestion());
        }
        return result;
    }

    @Nullable
    public AdmarkSubscriptionResult fetchSubscription(@Nullable String podcastId) throws IOException {
        String base = AdmarkPreferences.getBaseUrl();
        if (TextUtils.isEmpty(base) || TextUtils.isEmpty(podcastId)) {
            return null;
        }
        HttpUrl url = HttpUrl.parse(base + AdmarkApiPaths.SUBSCRIPTIONS_PATH + "/" + podcastId);
        if (url == null) {
            return null;
        }
        Request.Builder builder = new Request.Builder().url(url).get();
        addAuth(builder);
        Result r = execute(builder, true);
        if (r.code == 404) {
            return null;
        }
        if (!r.ok()) {
            throw httpError(r);
        }
        try {
            return AdmarkResponseParser.parseSubscription(r.body);
        } catch (JSONException e) {
            throw parseError(r, e);
        }
    }

    @NonNull
    public AdmarkSubscriptionResult patchAdMode(@NonNull String podcastId, @NonNull String adMode,
                                                int edgeWindowSeconds) throws IOException, JSONException {
        String base = AdmarkPreferences.getBaseUrl();
        if (TextUtils.isEmpty(base) || TextUtils.isEmpty(podcastId)) {
            throw new IOException("Missing AdMark base URL or podcast id");
        }
        HttpUrl url = HttpUrl.parse(base + AdmarkApiPaths.SUBSCRIPTIONS_PATH + "/" + podcastId);
        if (url == null) {
            throw new IOException("Invalid AdMark subscription URL");
        }
        JSONObject payload = new JSONObject();
        payload.put(AdmarkApiPaths.JSON_AD_MODE, adMode);
        if (edgeWindowSeconds > 0) {
            payload.put(AdmarkApiPaths.JSON_EDGE_WINDOW_SECONDS, edgeWindowSeconds);
        }
        RequestBody requestBody = RequestBody.create(payload.toString(), JSON);
        Request.Builder builder = new Request.Builder().url(url).patch(requestBody);
        addAuth(builder);
        Result r = execute(builder, false);
        if (!r.ok()) {
            throw httpError(r);
        }
        try {
            return AdmarkResponseParser.parseSubscription(r.body);
        } catch (JSONException e) {
            throw parseError(r, e);
        }
    }

    @NonNull
    public AdmarkSubscriptionResult putAnalysisWindows(@NonNull String podcastId,
                                                       @NonNull JSONArray windows)
            throws IOException, JSONException {
        String base = AdmarkPreferences.getBaseUrl();
        if (TextUtils.isEmpty(base) || TextUtils.isEmpty(podcastId)) {
            throw new IOException("Missing AdMark base URL or podcast id");
        }
        HttpUrl url = HttpUrl.parse(base + AdmarkApiPaths.SUBSCRIPTIONS_PATH + "/" + podcastId
                + AdmarkApiPaths.WINDOWS_PATH_SUFFIX);
        if (url == null) {
            throw new IOException("Invalid AdMark windows URL");
        }
        RequestBody requestBody = RequestBody.create(windows.toString(), JSON);
        Request.Builder builder = new Request.Builder().url(url).put(requestBody);
        addAuth(builder);
        Result r = execute(builder, false);
        if (!r.ok()) {
            throw httpError(r);
        }
        try {
            return AdmarkResponseParser.parseSubscription(r.body);
        } catch (JSONException e) {
            throw parseError(r, e);
        }
    }

    @NonNull
    public AdmarkSubscriptionResult resetAnalysisWindows(@NonNull String podcastId)
            throws IOException, JSONException {
        String base = AdmarkPreferences.getBaseUrl();
        if (TextUtils.isEmpty(base) || TextUtils.isEmpty(podcastId)) {
            throw new IOException("Missing AdMark base URL or podcast id");
        }
        HttpUrl url = HttpUrl.parse(base + AdmarkApiPaths.SUBSCRIPTIONS_PATH + "/" + podcastId
                + AdmarkApiPaths.WINDOWS_RESET_PATH_SUFFIX);
        if (url == null) {
            throw new IOException("Invalid AdMark windows reset URL");
        }
        RequestBody requestBody = RequestBody.create("{}", JSON);
        Request.Builder builder = new Request.Builder().url(url).post(requestBody);
        addAuth(builder);
        Result r = execute(builder, false);
        if (!r.ok()) {
            throw httpError(r);
        }
        try {
            return AdmarkResponseParser.parseSubscription(r.body);
        } catch (JSONException e) {
            throw parseError(r, e);
        }
    }

    @NonNull
    public AdmarkSubscriptionResult decideAdModeSuggestion(@NonNull String podcastId, boolean accept)
            throws IOException, JSONException {
        String base = AdmarkPreferences.getBaseUrl();
        if (TextUtils.isEmpty(base) || TextUtils.isEmpty(podcastId)) {
            throw new IOException("Missing AdMark base URL or podcast id");
        }
        HttpUrl url = HttpUrl.parse(base + AdmarkApiPaths.SUBSCRIPTIONS_PATH + "/" + podcastId
                + AdmarkApiPaths.SUGGESTION_PATH_SUFFIX);
        if (url == null) {
            throw new IOException("Invalid AdMark suggestion URL");
        }
        JSONObject payload = new JSONObject();
        payload.put(AdmarkApiPaths.BODY_DECISION,
                accept ? AdmarkApiPaths.DECISION_ACCEPT : AdmarkApiPaths.DECISION_DISMISS);
        RequestBody requestBody = RequestBody.create(payload.toString(), JSON);
        Request.Builder builder = new Request.Builder().url(url).post(requestBody);
        addAuth(builder);
        Result r = execute(builder, false);
        if (!r.ok()) {
            throw httpError(r);
        }
        try {
            return AdmarkResponseParser.parseSubscription(r.body);
        } catch (JSONException e) {
            throw parseError(r, e);
        }
    }

    @NonNull
    static JSONObject buildFeedbackPayload(@NonNull String action,
                                           @NonNull String episodeGuid,
                                           @Nullable String feedUrl,
                                           double positionSeconds,
                                           double durationSeconds) throws JSONException {
        JSONObject payload = new JSONObject();
        payload.put(AdmarkApiPaths.BODY_ACTION, action);
        payload.put(AdmarkApiPaths.BODY_EPISODE_GUID, episodeGuid);
        if (!TextUtils.isEmpty(feedUrl)) {
            payload.put(AdmarkApiPaths.BODY_FEED_URL, feedUrl);
        }
        payload.put(AdmarkApiPaths.BODY_POSITION_S, Math.max(0.0, positionSeconds));
        if (durationSeconds > 0.0) {
            payload.put(AdmarkApiPaths.BODY_DURATION_S, durationSeconds);
        }
        return payload;
    }

    public void submitFeedback(@NonNull String action,
                               @NonNull String episodeGuid,
                               @Nullable String feedUrl,
                               double positionSeconds,
                               double durationSeconds) throws IOException, JSONException {
        String base = AdmarkPreferences.getBaseUrl();
        if (TextUtils.isEmpty(base) || TextUtils.isEmpty(episodeGuid)) {
            throw new IOException("Missing AdMark base URL or episode guid");
        }
        HttpUrl url = HttpUrl.parse(base + AdmarkApiPaths.FEEDBACK_PATH);
        if (url == null) {
            throw new IOException("Invalid AdMark feedback URL");
        }
        JSONObject payload = buildFeedbackPayload(
                action, episodeGuid, feedUrl, positionSeconds, durationSeconds);
        RequestBody requestBody = RequestBody.create(payload.toString(), JSON);
        Request.Builder builder = new Request.Builder().url(url).post(requestBody);
        addAuth(builder);
        Result r = execute(builder, false);
        if (!r.ok()) {
            throw httpError(r);
        }
    }

    @Nullable
    public java.util.List<AdmarkSubscriptionResult> fetchSubscriptions() throws IOException {
        String base = AdmarkPreferences.getBaseUrl();
        if (TextUtils.isEmpty(base)) {
            return null;
        }
        HttpUrl parsed = HttpUrl.parse(base + AdmarkApiPaths.SUBSCRIPTIONS_PATH);
        if (parsed == null) {
            return null;
        }
        // Include paused memberships so reconcile sees every subscription of this account.
        HttpUrl url = parsed.newBuilder().addQueryParameter("active_only", "false").build();
        Request.Builder builder = new Request.Builder().url(url).get();
        addAuth(builder);
        Result r = execute(builder, true);
        if (!r.ok()) {
            throw httpError(r);
        }
        try {
            return AdmarkResponseParser.parseSubscriptions(r.body);
        } catch (JSONException e) {
            throw parseError(r, e);
        }
    }

    /** Ad share per series, keyed by normalized feed url. */
    @NonNull
    public java.util.Map<String, AdmarkSeriesStats> fetchFeedStats() throws IOException {
        String base = AdmarkPreferences.getBaseUrl();
        HttpUrl url = TextUtils.isEmpty(base) ? null : HttpUrl.parse(base + AdmarkApiPaths.FEED_STATS_PATH);
        if (url == null) {
            return java.util.Collections.emptyMap();
        }
        Request.Builder builder = new Request.Builder().url(url).get();
        addAuth(builder);
        Result r = execute(builder, true);
        if (!r.ok()) {
            throw httpError(r);
        }
        try {
            return AdmarkResponseParser.parseFeedStats(r.body);
        } catch (JSONException e) {
            throw parseError(r, e);
        }
    }

    public void unregisterSubscription(@Nullable String feedUrl, @Nullable String podcastId)
            throws IOException {
        String base = AdmarkPreferences.getBaseUrl();
        if (TextUtils.isEmpty(base)) {
            return;
        }
        HttpUrl parsed = HttpUrl.parse(base + AdmarkApiPaths.SUBSCRIPTIONS_PATH);
        if (parsed == null) {
            return;
        }
        HttpUrl.Builder urlBuilder = parsed.newBuilder();
        if (!TextUtils.isEmpty(podcastId)) {
            urlBuilder.addQueryParameter(AdmarkApiPaths.QUERY_PODCAST_ID, podcastId);
        } else if (!TextUtils.isEmpty(feedUrl)) {
            urlBuilder.addQueryParameter(AdmarkApiPaths.QUERY_FEED_URL, feedUrl);
        } else {
            return;
        }
        Request.Builder builder = new Request.Builder().url(urlBuilder.build()).delete();
        addAuth(builder);
        Result r = execute(builder, false);
        if (r.code == 404 && !TextUtils.isEmpty(podcastId) && !TextUtils.isEmpty(feedUrl)) {
            // The stored id may belong to a previous account. Remove only the
            // current account's membership for the original feed, if any.
            HttpUrl fallback = parsed.newBuilder()
                    .addQueryParameter(AdmarkApiPaths.QUERY_FEED_URL, feedUrl).build();
            Request.Builder fallbackBuilder = new Request.Builder().url(fallback).delete();
            addAuth(fallbackBuilder);
            r = execute(fallbackBuilder, false);
        }
        if (!r.ok() && r.code != 404) {
            throw httpError(r);
        }
    }

    @Nullable
    private HttpUrl buildLookupUrl(@NonNull FeedItem item) {
        String base = AdmarkPreferences.getBaseUrl();
        if (TextUtils.isEmpty(base)) {
            return null;
        }
        HttpUrl parsed = HttpUrl.parse(base + AdmarkApiPaths.LOOKUP_PATH);
        if (parsed == null) {
            return null;
        }
        HttpUrl.Builder builder = parsed.newBuilder();
        if (!TextUtils.isEmpty(item.getItemIdentifier())) {
            builder.addQueryParameter(AdmarkApiPaths.QUERY_EPISODE_GUID, item.getItemIdentifier());
        }
        String feedUrl = resolveOriginalFeedUrl(item.getFeed());
        if (!TextUtils.isEmpty(feedUrl)) {
            builder.addQueryParameter(AdmarkApiPaths.QUERY_FEED_URL, feedUrl);
        }
        return builder.build();
    }

    @Nullable

    @NonNull
    static String iso8601Utc(long millis) {
        java.text.SimpleDateFormat format =
                new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US);
        format.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        return format.format(new java.util.Date(millis));
    }

    static String resolveOriginalFeedUrl(@Nullable Feed feed) {
        if (feed == null) {
            return null;
        }
        String original = AdmarkPreferences.getOriginalFeedUrl(feed.getId());
        if (!TextUtils.isEmpty(original)) {
            return original;
        }
        return feed.getDownloadUrl();
    }

    private void addAuth(Request.Builder builder) throws IOException {
        String token;
        try {
            token = AdmarkAuth.freshAccessToken();
        } catch (IOException e) {
            if (AdmarkHttpException.isAuthProblem(e)) {
                throw notSignedIn(e);
            }
            throw e;
        }
        if (TextUtils.isEmpty(token)) {
            throw notSignedIn(null);
        }
        builder.header("Authorization", "Bearer " + token);
    }

    @Nullable
    private static String retryFreshToken() {
        try {
            return AdmarkAuth.forceRefreshAccessToken();
        } catch (IOException e) {
            Log.w(TAG, "Forced Alto token refresh failed", e);
            return null;
        }
    }

    private static AdmarkHttpException notSignedIn(@Nullable Throwable cause) {
        if (TextUtils.isEmpty(AdmarkPreferences.getAuthError())) {
            AdmarkPreferences.setAuthError("Sign in with Alto to use Admark");
        }
        String authError = AdmarkPreferences.getAuthError();
        AdmarkHttpException exception = new AdmarkHttpException.Builder(AdmarkHttpException.Kind.NOT_SIGNED_IN, "AUTH",
                String.valueOf(AdmarkPreferences.getBaseUrl()))
                .serverMessage("No Alto access token (Settings → admark → Sign in with Alto). Last auth error: "
                        + authError)
                .build(cause);
        AdmarkAuthPrompt.consider(exception, null);
        return exception;
    }
}
