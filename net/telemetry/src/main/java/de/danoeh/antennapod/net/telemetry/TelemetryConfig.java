package de.danoeh.antennapod.net.telemetry;

import androidx.annotation.Nullable;
import org.json.JSONObject;

import java.net.URI;

final class TelemetryConfig {
    @Nullable final String faroUrl;
    @Nullable final String faroApiKey;
    @Nullable final String sentryDsn;
    @Nullable final String openpanelApiUrl;
    @Nullable final String openpanelClientId;

    private TelemetryConfig(@Nullable String faroUrl, @Nullable String faroApiKey, @Nullable String sentryDsn,
                            @Nullable String openpanelApiUrl, @Nullable String openpanelClientId) {
        this.faroUrl = faroUrl;
        this.faroApiKey = faroApiKey;
        this.sentryDsn = sentryDsn;
        this.openpanelApiUrl = openpanelApiUrl;
        this.openpanelClientId = openpanelClientId;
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
                    text(observability, "sentryDsnAntennapod"), text(observability, "openpanelApiUrl"),
                    text(observability, "openpanelClientIdAntennapod"));
        } catch (Exception e) {
            return null;
        }
    }

    boolean hasFaro() {
        return faroUrl != null && faroApiKey != null;
    }

    boolean hasOpenPanel() {
        return openpanelApiUrl != null && openpanelClientId != null;
    }

    @Nullable
    String openpanelTrackUrl() {
        if (!hasOpenPanel()) {
            return null;
        }
        String base = openpanelApiUrl;
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base + "/track";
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
