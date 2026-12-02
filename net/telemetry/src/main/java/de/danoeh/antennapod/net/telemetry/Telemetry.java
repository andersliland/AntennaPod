package de.danoeh.antennapod.net.telemetry;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.PreferenceManager;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public final class Telemetry {
    public static final String PREF_ENABLED = "prefTelemetryEnabled";
    /** FORK: telemetry. Opt-out switch for anonymous usage statistics (OpenPanel events). */
    public static final String PREF_USAGE_ENABLED = "prefUsageStatsEnabled";
    private static final String CONFIG_URL = "https://orbit.liland.xyz/api/config";
    private static final String PREFS = "telemetry";
    private static final String KEY_CONFIG = "config";
    private static final MediaType JSON = MediaType.get("application/json");
    private static final long CRASH_WAIT_MS = 3000;
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "telemetry");
        thread.setDaemon(true);
        return thread;
    });
    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            .callTimeout(CRASH_WAIT_MS, TimeUnit.MILLISECONDS)
            .build();
    private static final String SESSION_ID = UUID.randomUUID().toString().substring(0, 12);

    private static Context appContext;
    private static String appVersion = "unknown";
    private static volatile TelemetryConfig config;

    private Telemetry() {
    }

    public static void init(@NonNull Context context, @NonNull String versionName, boolean enabled) {
        if (!enabled) {
            return;
        }
        appContext = context.getApplicationContext();
        appVersion = versionName;
        EXECUTOR.execute(() -> {
            config = TelemetryConfig.parse(prefs().getString(KEY_CONFIG, null));
            refreshConfig();
            event("app_start", null);
            track("app_start", null);
        });
    }

    /**
     * Anonymous usage event for OpenPanel (e.g. "play", "skip_forward", "admark_ad_skipped").
     * Properties must not identify the user or what they listen to: no titles, feed or episode URLs or ids.
     * Dropped when the user turned usage statistics off. Never throws.
     */
    public static void track(@NonNull String name, @Nullable JSONObject properties) {
        if (!isUsageActive()) {
            return;
        }
        long now = System.currentTimeMillis();
        EXECUTOR.execute(() -> {
            try {
                TelemetryConfig current = config;
                String url = current == null ? null : current.openpanelTrackUrl();
                if (url == null) {
                    return;
                }
                Request request = new Request.Builder().url(url)
                        .header("openpanel-client-id", current.openpanelClientId)
                        .header("openpanel-sdk-name", "antennapod")
                        .header("openpanel-sdk-version", appVersion)
                        .header("User-Agent", TelemetryPayloads.userAgent(appVersion, Build.VERSION.RELEASE,
                                Build.MODEL))
                        .post(RequestBody.create(TelemetryPayloads.openpanelTrack(appVersion, Build.VERSION.SDK_INT,
                                name, properties, now).toString(), JSON))
                        .build();
                try (Response response = CLIENT.newCall(request).execute()) {
                    response.close();
                }
            } catch (Exception ignored) {
                return;
            }
        });
    }

    /** Convenience for a single property. */
    public static void track(@NonNull String name, @NonNull String key, @NonNull Object value) {
        try {
            track(name, new JSONObject().put(key, value));
        } catch (JSONException ignored) {
            return;
        }
    }

    /** A screen became visible (activity or top-level fragment class name, never its content). */
    public static void screen(@NonNull String screenName) {
        try {
            track("screen_view", new JSONObject().put("__path", "app://antennapod/" + screenName)
                    .put("screen", screenName));
        } catch (JSONException ignored) {
            return;
        }
    }

    public static void reportCrash(@NonNull Throwable throwable) {
        if (!isActive()) {
            return;
        }
        try {
            send(throwable, "crash");
        } catch (Exception ignored) {
            return;
        }
    }

    public static void reportError(@NonNull String source, @NonNull Throwable throwable) {
        if (!isActive()) {
            return;
        }
        EXECUTOR.execute(() -> {
            try {
                send(throwable, source);
            } catch (Exception ignored) {
                return;
            }
        });
    }

    public static void reportAdmarkError(@NonNull String kind, int status, @Nullable String serverCode,
                                         long durationMs, int attempts) {
        if (!isActive()) {
            return;
        }
        try {
            JSONObject attributes = new JSONObject().put("kind", kind).put("status", String.valueOf(status))
                    .put("duration_ms", String.valueOf(durationMs)).put("attempts", String.valueOf(attempts));
            if (serverCode != null) {
                attributes.put("server_code", TelemetryPayloads.sanitize(serverCode));
            }
            event("admark_error", attributes);
        } catch (JSONException ignored) {
            return;
        }
    }

    public static void event(@NonNull String name, @Nullable JSONObject attributes) {
        if (!isActive()) {
            return;
        }
        EXECUTOR.execute(() -> {
            try {
                TelemetryConfig current = config;
                if (current != null && current.hasFaro()) {
                    post(current.faroUrl, "x-api-key", current.faroApiKey, TelemetryPayloads.faroEvent(appVersion,
                            SESSION_ID, Build.VERSION.SDK_INT, name, attributes, System.currentTimeMillis()));
                }
            } catch (Exception ignored) {
                return;
            }
        });
    }

    private static boolean isUsageActive() {
        return appContext != null && PreferenceManager.getDefaultSharedPreferences(appContext)
                .getBoolean(PREF_USAGE_ENABLED, true);
    }

    private static boolean isActive() {
        return appContext != null && PreferenceManager.getDefaultSharedPreferences(appContext)
                .getBoolean(PREF_ENABLED, true);
    }

    private static SharedPreferences prefs() {
        return appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static void refreshConfig() {
        try (Response response = CLIENT.newCall(new Request.Builder().url(CONFIG_URL).build()).execute()) {
            if (!response.isSuccessful() || response.body() == null) {
                return;
            }
            String body = response.body().string();
            TelemetryConfig fresh = TelemetryConfig.parse(body);
            if (fresh != null) {
                config = fresh;
                prefs().edit().putString(KEY_CONFIG, body).apply();
            }
        } catch (IOException ignored) {
            return;
        }
    }

    private static void send(Throwable throwable, String source) throws JSONException, IOException {
        if (config == null) {
            config = TelemetryConfig.parse(prefs().getString(KEY_CONFIG, null));
        }
        TelemetryConfig current = config;
        if (current == null) {
            return;
        }
        long now = System.currentTimeMillis();
        if (current.sentryStoreUrl() != null && current.sentryKey() != null) {
            post(current.sentryStoreUrl(), "X-Sentry-Auth", "Sentry sentry_version=7, sentry_client=antennapod-telemetry/"
                    + "1.0.0, sentry_key=" + current.sentryKey(), TelemetryPayloads.sentry(appVersion, source,
                    throwable, now));
        }
        if (current.hasFaro()) {
            post(current.faroUrl, "x-api-key", current.faroApiKey, TelemetryPayloads.faro(appVersion, SESSION_ID,
                    Build.VERSION.SDK_INT, source, throwable, now));
        }
    }

    private static void post(String url, String headerName, String headerValue, JSONObject body) throws IOException {
        Request request = new Request.Builder().url(url).header(headerName, headerValue)
                .post(RequestBody.create(body.toString(), JSON)).build();
        try (Response response = CLIENT.newCall(request).execute()) {
            response.close();
        }
    }
}
