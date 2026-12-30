package de.danoeh.antennapod.net.admark;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * AdMark request failure with everything a developer needs to debug it:
 * method, URL, HTTP status, request id, server error code/message, response
 * body snippet, timing and the cause chain. {@link #getDetails()} renders the
 * multi-line report that the episode status dialog and logcat show.
 */
public class AdmarkHttpException extends IOException {
    public enum Kind {
        /** Server answered with an HTTP error status. */
        HTTP,
        /** Cold-start proxy kept answering "waking" past the wait budget. */
        COLD_START_TIMEOUT,
        /** The response was not the JSON the client expected. */
        UNEXPECTED_BODY,
        /** Request was redirected to a sign-in page. */
        AUTH_REDIRECT,
        /** DNS, TLS, connect or read failure before any HTTP response. */
        TRANSPORT,
        /** Not signed in with Alto. */
        NOT_SIGNED_IN
    }

    private static final int BODY_SNIPPET_LIMIT = 1200;

    private final Kind kind;
    private final String method;
    private final String url;
    private final int status;
    @Nullable private final String requestId;
    @Nullable private final String serverCode;
    @Nullable private final String serverMessage;
    @Nullable private final String contentType;
    @Nullable private final String bodySnippet;
    @Nullable private final String serverVersion;
    private final long durationMs;
    private final int attempts;
    private final long timestampMs;

    private AdmarkHttpException(Builder b, @Nullable Throwable cause) {
        super(b.summary(), cause);
        this.kind = b.kind;
        this.method = b.method;
        this.url = b.url;
        this.status = b.status;
        this.requestId = b.requestId;
        this.serverCode = b.serverCode;
        this.serverMessage = b.serverMessage;
        this.contentType = b.contentType;
        this.bodySnippet = b.bodySnippet;
        this.serverVersion = b.serverVersion;
        this.durationMs = b.durationMs;
        this.attempts = b.attempts;
        this.timestampMs = System.currentTimeMillis();
    }

    public Kind getKind() {
        return kind;
    }

    public int getStatus() {
        return status;
    }

    public long getDurationMs() {
        return durationMs;
    }

    public int getAttempts() {
        return attempts;
    }

    /** Login is required: no token, rejected/expired token, refresh failure, HTTP 401 or 403. */
    public static boolean isAuthProblem(@Nullable Throwable error) {
        for (Throwable current = error; current != null; current = current.getCause()) {
            if (current instanceof AdmarkHttpException) {
                AdmarkHttpException http = (AdmarkHttpException) current;
                if (http.kind == Kind.NOT_SIGNED_IN || http.kind == Kind.AUTH_REDIRECT
                        || http.status == 401 || http.status == 403) {
                    return true;
                }
            }
            String message = current.getMessage();
            if (message != null && (message.contains("token refresh")
                    || message.contains("Alto sign-in")
                    || message.contains("Sign in with Alto"))) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    public String getServerCode() {
        return serverCode;
    }

    @Nullable
    public String getRequestId() {
        return requestId;
    }

    /** One line suitable for the episode list. */
    @NonNull
    public String getShortReason() {
        StringBuilder sb = new StringBuilder();
        if (status > 0) {
            sb.append("HTTP ").append(status);
        } else {
            sb.append(kind.name().toLowerCase(Locale.ROOT));
        }
        if (serverCode != null) {
            sb.append(" ").append(serverCode);
        } else if (getCause() != null) {
            sb.append(" ").append(getCause().getClass().getSimpleName());
        }
        return sb.toString();
    }

    /** Multi-line technical report (copyable). */
    @NonNull
    public String getDetails() {
        StringBuilder sb = new StringBuilder();
        sb.append("AdMark request failed: ").append(kind).append('\n');
        sb.append("Request: ").append(method).append(' ').append(url).append('\n');
        if (status > 0) {
            sb.append("HTTP status: ").append(status).append('\n');
        }
        appendIf(sb, "Server error code", serverCode);
        appendIf(sb, "Server message", serverMessage);
        appendIf(sb, "Request id (X-Request-ID)", requestId);
        appendIf(sb, "Server version", serverVersion);
        appendIf(sb, "Content-Type", contentType);
        sb.append("Duration: ").append(durationMs).append(" ms over ").append(attempts)
                .append(attempts == 1 ? " attempt" : " attempts").append('\n');
        sb.append("Time: ").append(isoUtc(timestampMs)).append('\n');
        Throwable cause = getCause();
        int depth = 0;
        while (cause != null && depth < 6) {
            sb.append(depth == 0 ? "Exception: " : "Caused by: ")
                    .append(cause.getClass().getName()).append(": ").append(cause.getMessage()).append('\n');
            cause = cause.getCause();
            depth++;
        }
        if (bodySnippet != null && !bodySnippet.isEmpty()) {
            sb.append("Response body:\n").append(bodySnippet).append('\n');
        }
        return sb.toString().trim();
    }

    private static void appendIf(StringBuilder sb, String label, @Nullable String value) {
        if (value != null && !value.isEmpty()) {
            sb.append(label).append(": ").append(value).append('\n');
        }
    }

    static String isoUtc(long ms) {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.ROOT);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new Date(ms));
    }

    @Nullable
    static String snippet(@Nullable String body) {
        if (body == null) {
            return null;
        }
        String trimmed = body.trim();
        if (trimmed.length() <= BODY_SNIPPET_LIMIT) {
            return trimmed;
        }
        return trimmed.substring(0, BODY_SNIPPET_LIMIT) + "… (" + trimmed.length() + " chars)";
    }

    /** Fluent builder; all fields optional except kind, method and url. */
    public static final class Builder {
        private final Kind kind;
        private final String method;
        private final String url;
        private int status;
        private String requestId;
        private String serverCode;
        private String serverMessage;
        private String contentType;
        private String bodySnippet;
        private String serverVersion;
        private long durationMs;
        private int attempts = 1;

        public Builder(@NonNull Kind kind, @NonNull String method, @NonNull String url) {
            this.kind = kind;
            this.method = method;
            this.url = url;
        }

        public Builder status(int value) {
            status = value;
            return this;
        }

        public Builder requestId(@Nullable String value) {
            requestId = value;
            return this;
        }

        public Builder serverCode(@Nullable String value) {
            serverCode = value;
            return this;
        }

        public Builder serverMessage(@Nullable String value) {
            serverMessage = value;
            return this;
        }

        public Builder contentType(@Nullable String value) {
            contentType = value;
            return this;
        }

        public Builder body(@Nullable String value) {
            bodySnippet = snippet(value);
            return this;
        }

        public Builder serverVersion(@Nullable String value) {
            serverVersion = value;
            return this;
        }

        public Builder durationMs(long value) {
            durationMs = value;
            return this;
        }

        public Builder attempts(int value) {
            attempts = Math.max(1, value);
            return this;
        }

        String summary() {
            StringBuilder sb = new StringBuilder("AdMark ").append(method).append(' ').append(pathOf(url));
            if (status > 0) {
                sb.append(" → HTTP ").append(status);
            } else {
                sb.append(" → ").append(kind);
            }
            if (serverCode != null) {
                sb.append(" [").append(serverCode).append(']');
            }
            if (serverMessage != null) {
                sb.append(": ").append(serverMessage);
            }
            return sb.toString();
        }

        public AdmarkHttpException build() {
            return new AdmarkHttpException(this, null);
        }

        public AdmarkHttpException build(@Nullable Throwable cause) {
            return new AdmarkHttpException(this, cause);
        }

        private static String pathOf(String url) {
            int scheme = url.indexOf("://");
            int slash = scheme < 0 ? url.indexOf('/') : url.indexOf('/', scheme + 3);
            String path = slash < 0 ? "/" : url.substring(slash);
            int query = path.indexOf('?');
            return query < 0 ? path : path.substring(0, query);
        }
    }

    /** Builds a report for a failure that is not an AdmarkHttpException. */
    @NonNull
    public static String describe(@NonNull Throwable t) {
        if (t instanceof AdmarkHttpException) {
            return ((AdmarkHttpException) t).getDetails();
        }
        StringBuilder sb = new StringBuilder("AdMark client error\n");
        sb.append("Time: ").append(isoUtc(System.currentTimeMillis())).append('\n');
        Throwable cause = t;
        int depth = 0;
        while (cause != null && depth < 6) {
            sb.append(depth == 0 ? "Exception: " : "Caused by: ")
                    .append(cause.getClass().getName()).append(": ").append(cause.getMessage()).append('\n');
            cause = cause.getCause();
            depth++;
        }
        StackTraceElement[] stack = t.getStackTrace();
        for (int i = 0; i < Math.min(8, stack.length); i++) {
            sb.append("  at ").append(stack[i]).append('\n');
        }
        return sb.toString().trim();
    }
}
