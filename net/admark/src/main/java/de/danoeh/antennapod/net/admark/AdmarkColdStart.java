package de.danoeh.antennapod.net.admark;

import androidx.annotation.Nullable;

import java.util.Locale;

/**
 * Recognises responses from the alto KEDA cold-start proxy ("coldproxy") and
 * transient gateway errors while the AdMark API scales up from zero.
 *
 * <p>The proxy answers browser-like requests with an HTML "booting" page
 * (HTTP 200, text/html, Retry-After) and holds API requests until the backend
 * is ready; a hold that outlives the interceptor returns 502/503/504.
 */
public final class AdmarkColdStart {
    /** Total time the client waits for a cold AdMark before giving up. */
    public static final long MAX_WAIT_MS = 4 * 60 * 1000L;
    static final long FIRST_BACKOFF_MS = 2000L;
    static final long MAX_BACKOFF_MS = 15000L;

    public enum Verdict {
        OK,
        WAKING,
        AUTH_REDIRECT,
        UNEXPECTED
    }

    private AdmarkColdStart() {
    }

    /**
     * Classifies a response that the caller expected to be JSON.
     *
     * @param status       HTTP status
     * @param contentType  Content-Type header (may be null)
     * @param retryAfter   Retry-After header (may be null)
     * @param finalHost    host of the final URL after redirects
     * @param expectedHost host the request was sent to
     * @param body         first part of the body (may be null)
     */
    public static Verdict classify(int status, @Nullable String contentType, @Nullable String retryAfter,
                                   @Nullable String finalHost, @Nullable String expectedHost,
                                   @Nullable String body) {
        if (finalHost != null && expectedHost != null && !finalHost.equalsIgnoreCase(expectedHost)) {
            return Verdict.AUTH_REDIRECT;
        }
        if (status == 502 || status == 503 || status == 504) {
            return Verdict.WAKING;
        }
        String type = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT);
        String head = body == null ? "" : body.trim();
        if (head.length() > 4000) {
            head = head.substring(0, 4000);
        }
        String lower = head.toLowerCase(Locale.ROOT);
        boolean html = type.contains("text/html") || lower.startsWith("<!doctype html") || lower.startsWith("<html");
        if (html) {
            if (retryAfter != null || lower.contains("__boot/") || lower.contains("waking")
                    || lower.contains("starting up") || lower.contains("booting")) {
                return Verdict.WAKING;
            }
            if (lower.contains("sign in") || lower.contains("oauth2") || lower.contains("authentik")) {
                return Verdict.AUTH_REDIRECT;
            }
            return Verdict.UNEXPECTED;
        }
        if (type.startsWith("text/plain") && lower.contains("upstream unavailable")) {
            return Verdict.WAKING;
        }
        return Verdict.OK;
    }

    /** Exponential backoff 2s, 4s, 8s, 15s, 15s… */
    public static long backoffMs(int attempt) {
        long delay = FIRST_BACKOFF_MS << Math.min(attempt, 4);
        return Math.min(delay, MAX_BACKOFF_MS);
    }

    /** Receives progress while the client waits for a cold AdMark. */
    public interface Listener {
        void onWaking(long elapsedMs, int attempt, @Nullable String reason);
    }
}
