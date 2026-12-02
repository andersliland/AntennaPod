package de.danoeh.antennapod.net.telemetry;

import androidx.annotation.Nullable;
import org.json.JSONObject;

import java.net.URI;

final class TelemetryConfig {
    @Nullable final String faroUrl;
    @Nullable final String faroApiKey;
    @Nullable final String sentryDsn;

    private TelemetryConfig(@Nullable String faroUrl, @Nullable String faroApiKey, @Nullable String sentryDsn) {
        this.faroUrl = faroUrl;
        this.faroApiKey = faroApiKey;
        this.sentryDsn = sentryDsn;
    }

    @Nullable
    static TelemetryConfig parse(@Nullable String json) {
        if (json == null) {
            return null;
        }
        try {
            JSONObject observability = new JSONObject(json).optJSONObject("observability");
            if (observability == null) {
                return null;
            }
            return new TelemetryConfig(text(observability, "faroUrl"), text(observability, "faroApiKey"),
                    text(observability, "sentryDsnAntennapod"));
        } catch (Exception e) {
            return null;
        }
    }

    boolean hasFaro() {
        return faroUrl != null && faroApiKey != null;
    }

    @Nullable
    String sentryStoreUrl() {
        URI dsn = parsedDsn();
        if (dsn == null) {
            return null;
        }
        return dsn.getScheme() + "://" + dsn.getAuthority().substring(dsn.getAuthority().indexOf('@') + 1)
                + "/api" + dsn.getPath() + "/store/";
    }

    @Nullable
    String sentryKey() {
        URI dsn = parsedDsn();
        return dsn == null ? null : dsn.getUserInfo();
    }

    @Nullable
    private URI parsedDsn() {
        if (sentryDsn == null) {
            return null;
        }
        try {
            URI dsn = URI.create(sentryDsn);
            if (dsn.getUserInfo() == null || dsn.getPath() == null || dsn.getAuthority() == null) {
                return null;
            }
            return dsn;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    @Nullable
    private static String text(JSONObject json, String key) {
        String value = json.optString(key, "").trim();
        return value.isEmpty() ? null : value;
    }
}
