package de.danoeh.antennapod.net.admark;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class AdmarkAdModeSuggestion {
    @Nullable
    private final String adMode;
    private final int edgeWindowSeconds;
    private final double confidence;
    @Nullable
    private final String reason;
    private final int sampleSize;
    @NonNull
    private final List<AdmarkAnalysisWindow> windows;

    public AdmarkAdModeSuggestion(@Nullable String adMode, int edgeWindowSeconds,
                                  double confidence, @Nullable String reason, int sampleSize) {
        this(adMode, edgeWindowSeconds, confidence, reason, sampleSize, Collections.emptyList());
    }

    public AdmarkAdModeSuggestion(@Nullable String adMode, int edgeWindowSeconds,
                                  double confidence, @Nullable String reason, int sampleSize,
                                  @Nullable List<AdmarkAnalysisWindow> windows) {
        this.adMode = adMode;
        this.edgeWindowSeconds = edgeWindowSeconds;
        this.confidence = confidence;
        this.reason = reason;
        this.sampleSize = sampleSize;
        this.windows = windows == null
                ? Collections.emptyList()
                : Collections.unmodifiableList(new ArrayList<>(windows));
    }

    @Nullable
    public String getAdMode() {
        return adMode;
    }

    public int getEdgeWindowSeconds() {
        return edgeWindowSeconds;
    }

    public double getConfidence() {
        return confidence;
    }

    @Nullable
    public String getReason() {
        return reason;
    }

    public int getSampleSize() {
        return sampleSize;
    }

    @NonNull
    public List<AdmarkAnalysisWindow> getWindows() {
        return windows;
    }

    public boolean isEdges() {
        return "edges".equalsIgnoreCase(adMode);
    }

    public boolean isFull() {
        return "full".equalsIgnoreCase(adMode);
    }

    public boolean isWindows() {
        return "windows".equalsIgnoreCase(adMode);
    }

    @NonNull
    public String describeWindows() {
        if (windows.isEmpty()) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < windows.size(); i++) {
            if (i > 0) {
                builder.append(", ");
            }
            builder.append(windows.get(i).describe());
        }
        return builder.toString();
    }
}
