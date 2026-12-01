package de.danoeh.antennapod.net.admark;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/** Posted when AdMark has a pending ad-mode suggestion the user should accept or dismiss. */
public final class AdmarkSuggestionEvent {
    public final long feedId;
    @Nullable
    public final String podcastId;
    @Nullable
    public final String podcastTitle;
    @NonNull
    public final AdmarkAdModeSuggestion suggestion;

    public AdmarkSuggestionEvent(long feedId, @Nullable String podcastId,
                                 @Nullable String podcastTitle,
                                 @NonNull AdmarkAdModeSuggestion suggestion) {
        this.feedId = feedId;
        this.podcastId = podcastId;
        this.podcastTitle = podcastTitle;
        this.suggestion = suggestion;
    }
}
