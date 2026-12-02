package de.danoeh.antennapod.net.admark;

import androidx.annotation.NonNull;

import de.danoeh.antennapod.model.feed.Feed;

/** A subscribed podcast with its ad stats, for the ranking screen. */
public final class AdmarkSeriesRow {
    private final Feed feed;
    private final AdmarkSeriesStats stats;

    public AdmarkSeriesRow(@NonNull Feed feed, @NonNull AdmarkSeriesStats stats) {
        this.feed = feed;
        this.stats = stats;
    }

    @NonNull
    public Feed getFeed() {
        return feed;
    }

    @NonNull
    public AdmarkSeriesStats getStats() {
        return stats;
    }
}
