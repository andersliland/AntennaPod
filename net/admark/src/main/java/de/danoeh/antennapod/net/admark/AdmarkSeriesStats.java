package de.danoeh.antennapod.net.admark;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Locale;

/** Ad share of one podcast series, ranked against the other series on the server. */
public final class AdmarkSeriesStats {
    public enum Tier {
        RED, YELLOW, GREEN, GREY;

        @NonNull
        static Tier parse(@Nullable String value) {
            if (value != null) {
                switch (value.toLowerCase(Locale.ROOT)) {
                    case "red":
                        return RED;
                    case "yellow":
                        return YELLOW;
                    case "green":
                        return GREEN;
                    default:
                        break;
                }
            }
            return GREY;
        }
    }

    private final String feedUrl;
    private final int analyzedEpisodes;
    private final double playtimeSeconds;
    private final double adSeconds;
    private final double adPercent;
    private final double avgAdsPerEpisode;
    @Nullable
    private final Integer rank;
    private final int ratedFeeds;
    private final Tier tier;

    public AdmarkSeriesStats(@NonNull String feedUrl, int analyzedEpisodes, double playtimeSeconds,
                             double adSeconds, double adPercent, double avgAdsPerEpisode,
                             @Nullable Integer rank, int ratedFeeds, @NonNull Tier tier) {
        this.feedUrl = feedUrl;
        this.analyzedEpisodes = analyzedEpisodes;
        this.playtimeSeconds = playtimeSeconds;
        this.adSeconds = adSeconds;
        this.adPercent = adPercent;
        this.avgAdsPerEpisode = avgAdsPerEpisode;
        this.rank = rank;
        this.ratedFeeds = ratedFeeds;
        this.tier = tier;
    }

    /** Stats for a series the server has no analysis for. */
    @NonNull
    public static AdmarkSeriesStats none(@NonNull String feedUrl, int ratedFeeds) {
        return new AdmarkSeriesStats(feedUrl, 0, 0, 0, 0, 0, null, ratedFeeds, Tier.GREY);
    }

    @NonNull
    public String getFeedUrl() {
        return feedUrl;
    }

    public int getAnalyzedEpisodes() {
        return analyzedEpisodes;
    }

    public double getPlaytimeSeconds() {
        return playtimeSeconds;
    }

    public double getAdSeconds() {
        return adSeconds;
    }

    public double getAdPercent() {
        return adPercent;
    }

    public double getAvgAdsPerEpisode() {
        return avgAdsPerEpisode;
    }

    @Nullable
    public Integer getRank() {
        return rank;
    }

    public int getRatedFeeds() {
        return ratedFeeds;
    }

    @NonNull
    public Tier getTier() {
        return tier;
    }

    public boolean hasData() {
        return analyzedEpisodes > 0;
    }

    @NonNull
    public static String formatPercent(double percent) {
        return String.format(Locale.US, "%.1f%%", percent);
    }

    @NonNull
    public static String formatPlaytime(double seconds) {
        long minutes = Math.round(seconds / 60.0);
        if (minutes < 60) {
            return minutes + " min";
        }
        return String.format(Locale.US, "%.1f h", seconds / 3600.0);
    }

    /** Normalizes a feed url the same way the server does (trailing slashes ignored). */
    @NonNull
    public static String normalizeFeedUrl(@Nullable String url) {
        if (url == null) {
            return "";
        }
        String out = url.trim();
        while (out.endsWith("/")) {
            out = out.substring(0, out.length() - 1);
        }
        return out;
    }
}
