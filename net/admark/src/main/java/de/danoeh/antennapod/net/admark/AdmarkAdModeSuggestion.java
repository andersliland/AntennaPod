package de.danoeh.antennapod.net.admark;

import androidx.annotation.Nullable;

public final class AdmarkAdModeSuggestion {
    @Nullable
    private final String adMode;
    private final int edgeWindowSeconds;
    private final double confidence;
    @Nullable
    private final String reason;
    private final int sampleSize;

    public AdmarkAdModeSuggestion(@Nullable String adMode, int edgeWindowSeconds,
                                  double confidence, @Nullable String reason, int sampleSize) {
        this.adMode = adMode;
        this.edgeWindowSeconds = edgeWindowSeconds;
        this.confidence = confidence;
        this.reason = reason;
        this.sampleSize = sampleSize;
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

    public boolean isEdges() {
        return "edges".equalsIgnoreCase(adMode);
    }

    public boolean isFull() {
        return "full".equalsIgnoreCase(adMode);
    }
}
