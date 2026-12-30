package de.danoeh.antennapod.net.admark;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class AdmarkSubscriptionResult {
    @Nullable
    private final String id;
    @Nullable
    private final String proxiedFeedUrl;
    @Nullable
    private final String feedUrl;
    @Nullable
    private final String accessToken;
    @Nullable
    private final String adMode;
    private final int edgeWindowSeconds;
    @Nullable
    private final AdmarkAdModeSuggestion suggestion;
    @NonNull
    private final List<AdmarkAnalysisWindow> analysisWindows;
    @Nullable
    private final String analysisWindowsSource;
    @Nullable
    private Boolean active;

    void setActive(@Nullable Boolean active) {
        this.active = active;
    }

    @Nullable
    public Boolean getActive() {
        return active;
    }

    public AdmarkSubscriptionResult(@Nullable String id, @Nullable String proxiedFeedUrl,
                                    @Nullable String feedUrl) {
        this(id, proxiedFeedUrl, feedUrl, null);
    }

    public AdmarkSubscriptionResult(@Nullable String id, @Nullable String proxiedFeedUrl,
                                    @Nullable String feedUrl, @Nullable String accessToken) {
        this(id, proxiedFeedUrl, feedUrl, accessToken, "full", 600, null);
    }

    public AdmarkSubscriptionResult(@Nullable String id, @Nullable String proxiedFeedUrl,
                                    @Nullable String feedUrl, @Nullable String accessToken,
                                    @Nullable String adMode, int edgeWindowSeconds,
                                    @Nullable AdmarkAdModeSuggestion suggestion) {
        this(id, proxiedFeedUrl, feedUrl, accessToken, adMode, edgeWindowSeconds, suggestion,
                Collections.emptyList(), null);
    }

    public AdmarkSubscriptionResult(@Nullable String id, @Nullable String proxiedFeedUrl,
                                    @Nullable String feedUrl, @Nullable String accessToken,
                                    @Nullable String adMode, int edgeWindowSeconds,
                                    @Nullable AdmarkAdModeSuggestion suggestion,
                                    @Nullable List<AdmarkAnalysisWindow> analysisWindows,
                                    @Nullable String analysisWindowsSource) {
        this.id = id;
        this.proxiedFeedUrl = proxiedFeedUrl;
        this.feedUrl = feedUrl;
        this.accessToken = accessToken;
        this.adMode = adMode == null || adMode.isEmpty() ? "full" : adMode;
        this.edgeWindowSeconds = edgeWindowSeconds > 0 ? edgeWindowSeconds : 600;
        this.suggestion = suggestion;
        this.analysisWindows = analysisWindows == null
                ? Collections.emptyList()
                : Collections.unmodifiableList(new ArrayList<>(analysisWindows));
        this.analysisWindowsSource = analysisWindowsSource;
    }

    @Nullable
    public String getId() {
        return id;
    }

    @Nullable
    public String getPodcastId() {
        return id;
    }

    @Nullable
    public String getProxiedFeedUrl() {
        return proxiedFeedUrl;
    }

    @Nullable
    public String getFeedUrl() {
        return feedUrl;
    }

    @Nullable
    public String getOriginalFeedUrl() {
        return feedUrl;
    }

    @Nullable
    public String getAccessToken() {
        return accessToken;
    }

    @Nullable
    public String getAdMode() {
        return adMode;
    }

    public boolean isEdgesMode() {
        return "edges".equalsIgnoreCase(adMode);
    }

    public boolean isWindowsMode() {
        return "windows".equalsIgnoreCase(adMode);
    }

    @NonNull
    public List<AdmarkAnalysisWindow> getAnalysisWindows() {
        return analysisWindows;
    }

    @Nullable
    public String getAnalysisWindowsSource() {
        return analysisWindowsSource;
    }

    @NonNull
    public String describeAnalysisWindows() {
        if (analysisWindows.isEmpty()) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < analysisWindows.size(); i++) {
            if (i > 0) {
                builder.append("\n");
            }
            builder.append(analysisWindows.get(i).describe());
        }
        return builder.toString();
    }

    public int getEdgeWindowSeconds() {
        return edgeWindowSeconds;
    }

    @Nullable
    public AdmarkAdModeSuggestion getSuggestion() {
        return suggestion;
    }

    public boolean hasProxiedFeedUrl() {
        return proxiedFeedUrl != null && !proxiedFeedUrl.isEmpty();
    }

    public boolean hasSuggestion() {
        return suggestion != null && suggestion.getAdMode() != null;
    }
}
