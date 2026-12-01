package de.danoeh.antennapod.net.admark;

import androidx.annotation.Nullable;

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
        this.id = id;
        this.proxiedFeedUrl = proxiedFeedUrl;
        this.feedUrl = feedUrl;
        this.accessToken = accessToken;
        this.adMode = adMode == null || adMode.isEmpty() ? "full" : adMode;
        this.edgeWindowSeconds = edgeWindowSeconds > 0 ? edgeWindowSeconds : 600;
        this.suggestion = suggestion;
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
