package de.danoeh.antennapod.net.admark;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import org.json.JSONException;
import org.json.JSONObject;

public final class AdmarkAnalysisWindow {
    @Nullable
    private final String id;
    @Nullable
    private final String origin;
    @NonNull
    private final String anchor;
    private final double center;
    private final double halfWidthSeconds;
    @Nullable
    private final String label;
    private final boolean enabled;

    public AdmarkAnalysisWindow(@Nullable String id, @Nullable String origin, @Nullable String anchor,
                                double center, double halfWidthSeconds, @Nullable String label, boolean enabled) {
        this.id = id;
        this.origin = origin;
        this.anchor = anchor == null || anchor.isEmpty() ? "fraction" : anchor;
        this.center = center;
        this.halfWidthSeconds = halfWidthSeconds;
        this.label = label;
        this.enabled = enabled;
    }

    @Nullable
    public String getId() {
        return id;
    }

    @Nullable
    public String getOrigin() {
        return origin;
    }

    @NonNull
    public String getAnchor() {
        return anchor;
    }

    public double getCenter() {
        return center;
    }

    public double getHalfWidthSeconds() {
        return halfWidthSeconds;
    }

    @Nullable
    public String getLabel() {
        return label;
    }

    public boolean isEnabled() {
        return enabled;
    }

    @NonNull
    public String describe() {
        String name = (label == null || label.isEmpty()) ? anchor : label;
        if ("fraction".equalsIgnoreCase(anchor)) {
            return name + " (~" + Math.round(center * 100) + "%)";
        }
        if ("absolute".equalsIgnoreCase(anchor)) {
            return name + " (~" + Math.round(center) + "s)";
        }
        return name;
    }

    @NonNull
    public JSONObject toJson() throws JSONException {
        JSONObject object = new JSONObject();
        if (id != null && !id.isEmpty()) {
            object.put("id", id);
        }
        if (origin != null && !origin.isEmpty()) {
            object.put("origin", origin);
        }
        object.put("anchor", anchor);
        object.put("center", center);
        object.put("half_width_seconds", halfWidthSeconds);
        if (label != null) {
            object.put("label", label);
        }
        object.put("enabled", enabled);
        return object;
    }

    @Nullable
    public static AdmarkAnalysisWindow fromJson(@Nullable JSONObject object) {
        if (object == null) {
            return null;
        }
        String anchor = object.optString("anchor", "fraction");
        return new AdmarkAnalysisWindow(
                emptyToNull(object.optString("id", null)),
                emptyToNull(object.optString("origin", null)),
                anchor,
                object.optDouble("center", 0),
                object.optDouble("half_width_seconds", 600),
                emptyToNull(object.optString("label", null)),
                object.optBoolean("enabled", true)
        );
    }

    @Nullable
    private static String emptyToNull(@Nullable String value) {
        if (value == null || value.isEmpty() || "null".equals(value)) {
            return null;
        }
        return value;
    }
}
