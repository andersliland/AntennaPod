package de.danoeh.antennapod.net.telemetry;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Iterator;
import java.util.Locale;
import java.util.TimeZone;
import java.util.UUID;
import java.util.regex.Pattern;

final class TelemetryPayloads {
    private static final Pattern URL = Pattern.compile("[a-zA-Z][a-zA-Z0-9+.-]*://\\S+");
    private static final Pattern EMAIL = Pattern.compile("\\S+@\\S+\\.\\S+");
    private static final Pattern HOST = Pattern.compile(
            "\\b(?=\\S*[a-zA-Z])[a-zA-Z0-9-]+(?:\\.[a-zA-Z0-9-]+)*\\.[a-zA-Z]{2,}\\b");
    private static final int MAX_MESSAGE = 300;
    private static final int MAX_FRAMES = 50;

    private TelemetryPayloads() {
    }

    static String sanitize(@Nullable String text) {
        if (text == null) {
            return "";
        }
        String clean = URL.matcher(text).replaceAll("<url>");
        clean = EMAIL.matcher(clean).replaceAll("<email>");
        clean = HOST.matcher(clean).replaceAll("<host>");
        return clean.length() > MAX_MESSAGE ? clean.substring(0, MAX_MESSAGE) : clean;
    }

    static String isoUtc(long millis) {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        return format.format(new Date(millis));
    }

    private static JSONArray frames(@NonNull Throwable throwable) throws JSONException {
        StackTraceElement[] stack = throwable.getStackTrace();
        JSONArray frames = new JSONArray();
        for (int i = Math.min(stack.length, MAX_FRAMES) - 1; i >= 0; i--) {
            frames.put(new JSONObject()
                    .put("filename", stack[i].getClassName())
                    .put("function", stack[i].getMethodName())
                    .put("lineno", stack[i].getLineNumber()));
        }
        return frames;
    }

    static JSONObject faro(String appVersion, String sessionId, int sdkInt, String source,
                           @NonNull Throwable throwable, long timestamp) throws JSONException {
        JSONObject exception = new JSONObject()
                .put("type", throwable.getClass().getSimpleName())
                .put("value", sanitize(throwable.getMessage()))
                .put("timestamp", isoUtc(timestamp))
                .put("stacktrace", new JSONObject().put("frames", frames(throwable)))
                .put("context", new JSONObject().put("source", source));
        return base(appVersion, sessionId, sdkInt).put("exceptions", new JSONArray().put(exception));
    }

    static JSONObject faroEvent(String appVersion, String sessionId, int sdkInt, String name,
                                @Nullable JSONObject attributes, long timestamp) throws JSONException {
        JSONObject event = new JSONObject().put("name", name).put("timestamp", isoUtc(timestamp));
        if (attributes != null) {
            event.put("attributes", attributes);
        }
        return base(appVersion, sessionId, sdkInt).put("events", new JSONArray().put(event));
    }

    private static JSONObject base(String appVersion, String sessionId, int sdkInt) throws JSONException {
        return new JSONObject()
                .put("meta", new JSONObject()
                        .put("sdk", new JSONObject().put("name", "antennapod-telemetry")
                                .put("version", "1.0.0").put("integrations", new JSONArray()))
                        .put("app", new JSONObject().put("name", "antennapod")
                                .put("version", appVersion).put("environment", "production"))
                        .put("session", new JSONObject().put("id", sessionId)
                                .put("attributes", new JSONObject().put("platform", "android")
                                        .put("sdk_int", String.valueOf(sdkInt))))
                        .put("page", new JSONObject().put("url", "app://antennapod")))
                .put("logs", new JSONArray())
                .put("exceptions", new JSONArray())
                .put("events", new JSONArray())
                .put("measurements", new JSONArray());
    }

    static JSONObject sentry(String appVersion, String source, @NonNull Throwable throwable, long timestamp)
            throws JSONException {
        JSONObject exception = new JSONObject()
                .put("type", throwable.getClass().getSimpleName())
                .put("module", throwable.getClass().getPackage() == null ? "" : throwable.getClass().getPackage()
                        .getName())
                .put("value", sanitize(throwable.getMessage()))
                .put("stacktrace", new JSONObject().put("frames", sentryFrames(throwable)));
        return new JSONObject()
                .put("event_id", UUID.randomUUID().toString().replace("-", ""))
                .put("timestamp", isoUtc(timestamp))
                .put("platform", "java")
                .put("level", "error")
                .put("release", "antennapod@" + appVersion)
                .put("environment", "production")
                .put("sdk", new JSONObject().put("name", "antennapod-telemetry").put("version", "1.0.0"))
                .put("tags", new JSONObject().put("source", source))
                .put("exception", new JSONObject().put("values", new JSONArray().put(exception)));
    }

    private static JSONArray sentryFrames(@NonNull Throwable throwable) throws JSONException {
        StackTraceElement[] stack = throwable.getStackTrace();
        JSONArray frames = new JSONArray();
        for (int i = Math.min(stack.length, MAX_FRAMES) - 1; i >= 0; i--) {
            frames.put(new JSONObject()
                    .put("module", stack[i].getClassName())
                    .put("function", stack[i].getMethodName())
                    .put("filename", stack[i].getFileName() == null ? "" : stack[i].getFileName())
                    .put("lineno", stack[i].getLineNumber()));
        }
        return frames;
    }

    /**
     * An OpenPanel /track body (same protocol as @openpanel/sdk): only the event name, the given
     * non-personal properties, app version and Android API level. Screen names become __path.
     */
    static JSONObject openpanelTrack(String appVersion, int sdkInt, String name, @Nullable JSONObject properties,
                                     long timestamp) throws JSONException {
        JSONObject props = new JSONObject();
        if (properties != null) {
            Iterator<String> keys = properties.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                Object value = properties.get(key);
                // "__" keys are OpenPanel fields set by Telemetry itself (e.g. __path), not free text.
                boolean freeText = value instanceof String && !key.startsWith("__");
                props.put(key, freeText ? sanitize((String) value) : value);
            }
        }
        props.put("app_version", appVersion).put("sdk_int", sdkInt).put("__timestamp", isoUtc(timestamp));
        return new JSONObject().put("type", "track")
                .put("payload", new JSONObject().put("name", name).put("properties", props));
    }

    /** User-Agent OpenPanel parses for OS/device (no identifiers beyond the model). */
    static String userAgent(String appVersion, String release, String model) {
        return "AntennaPod/" + appVersion + " (Linux; Android " + release + "; " + model + ")";
    }
}
