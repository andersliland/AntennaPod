package de.danoeh.antennapod.net.admark;

import android.content.Context;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.danoeh.antennapod.model.download.DownloadRequest;
import de.danoeh.antennapod.model.feed.Feed;
import de.danoeh.antennapod.model.feed.FeedItem;
import de.danoeh.antennapod.storage.preferences.AdmarkFeedCallbacks;
import de.danoeh.antennapod.storage.preferences.AdmarkPreferences;
import de.danoeh.antennapod.net.telemetry.Telemetry;

import java.util.List;

public final class AdmarkIntegration {
    private AdmarkIntegration() {
    }

    public static void init(Context context) {
        AdmarkPreferences.init(context);
        AdmarkService.getInstance().init(context);
        AdmarkFeedCallbacks.setListener(new AdmarkFeedCallbacks.Listener() {
            @Override
            public void onFeedSubscribed(@Nullable Feed feed) {
                AdmarkService.getInstance().registerSubscription(feed);
            }

            @Override
            public void onFeedUnsubscribed(@Nullable Feed feed) {
                AdmarkService.getInstance().unregisterSubscription(feed);
            }
        });
    }

    /** Full technical report of the episode's last AdMark failure, or null. */
    @Nullable
    public static String getScanErrorDetails(@NonNull FeedItem item) {
        return AdmarkService.getInstance().getScanErrorDetails(item);
    }

    public static void onAppReady() {
        AdmarkService.getInstance().scheduleMigrationIfNeeded();
        // Multi-user AdMark: once per update, and after the signed-in account
        // changes, re-route every feed to this account's own proxied URLs.
        AdmarkService.getInstance().reconcileIfNeeded("app start");
    }

    public static void onSignedOut() {
        de.danoeh.antennapod.storage.preferences.AdmarkPreferences.setReconcileVersion(0);
        AdmarkService.getInstance().clearAccountCaches();
    }

    /** Reconcile after a successful "Sign in with Alto" (possibly a different account). */
    public static void onSignedIn() {
        de.danoeh.antennapod.storage.preferences.AdmarkPreferences.setReconcileVersion(0);
        AdmarkService.getInstance().reconcileIfNeeded("sign-in");
    }

    public static void onNewFeedItems(@Nullable List<FeedItem> items) {
        AdmarkService.getInstance().enqueueAnalysisForNewItems(items);
    }

    public static void onMediaDownloaded(@Nullable FeedItem item) {
        AdmarkService.getInstance().enqueueAnalysisIfNeeded(item);
    }

    public static void onMediaDownloaded(@Nullable FeedItem item, @Nullable DownloadRequest request) {
        String sha = null;
        String path = null;
        if (request != null) {
            if (request.getArguments() != null) {
                sha = request.getArguments().getString(AdmarkApiPaths.REQUEST_ARG_AUDIO_SHA256);
            }
            path = request.getDestination();
        }
        AdmarkService.getInstance().onAudioDownloaded(item, sha, path);
    }

    public static void onFeedSubscribed(@Nullable Feed feed) {
        AdmarkService.getInstance().registerSubscription(feed);
    }

    public static void onFeedUnsubscribed(@Nullable Feed feed) {
        AdmarkService.getInstance().unregisterSubscription(feed);
    }

    public static void onFeedRefreshFailed(@Nullable Feed feed) {
        AdmarkService.getInstance().onFeedRefreshFailed(feed);
    }

    public static boolean onFeedRefreshFailed(@Nullable Feed feed, boolean hostUnreachable) {
        return AdmarkService.getInstance().onFeedRefreshFailed(feed, hostUnreachable);
    }

    public static void onFeedRefreshed(@Nullable Feed feed) {
        AdmarkService.getInstance().onFeedRefreshed(feed);
    }

    public static void reconcileSubscriptions() {
        Telemetry.track("admark_reconcile", null); // FORK: telemetry
        AdmarkService.getInstance().reconcileSubscriptions();
    }

    @Nullable
    public static AdmarkSkipStats getSkipStats() {
        return AdmarkService.getInstance().getSkipStats();
    }

    public static void routeAllViaAdmark() {
        Telemetry.track("admark_route_all", null); // FORK: telemetry
        AdmarkService.getInstance().routeAllViaAdmark();
    }

    public static void disableAndRevertProxies() {
        Telemetry.track("admark_disable_revert", null); // FORK: telemetry
        AdmarkService.getInstance().disableAndRevertProxies();
    }

    @NonNull
    public static String getDisplayFeedUrl(@Nullable Feed feed) {
        if (feed == null) {
            return "";
        }
        return AdmarkPreferences.getDisplayFeedUrl(feed.getId(), feed.getDownloadUrl());
    }

    @Nullable
    public static String getOriginalFeedUrl(@Nullable Feed feed) {
        if (feed == null) {
            return null;
        }
        String original = AdmarkPreferences.getOriginalFeedUrl(feed.getId());
        if (!TextUtils.isEmpty(original)) {
            return original;
        }
        return feed.getDownloadUrl();
    }

    public static AdmarkPlaybackController createPlaybackController() {
        return new AdmarkPlaybackController();
    }

    public static void loadSeriesStats(@Nullable Feed feed, boolean force,
                                       @NonNull AdmarkService.SeriesStatsListener listener) {
        AdmarkService.getInstance().loadSeriesStats(feed, listener, force);
    }

    public static void loadSeriesRanking(boolean force, @NonNull AdmarkService.SeriesRankingListener listener) {
        AdmarkService.getInstance().loadSeriesRanking(listener, force);
    }

    @Nullable
    public static AdmarkSeriesStats peekSeriesStats(@Nullable Feed feed) {
        return AdmarkService.getInstance().peekSeriesStats(feed);
    }

    public static void prefetchSeriesStats(boolean force, @Nullable Runnable onDone) {
        AdmarkService.getInstance().prefetchSeriesStats(force, onDone);
    }

    public static void setFeedIncluded(@Nullable Feed feed, boolean included) {
        Telemetry.track("admark_feed_included", "included", included); // FORK: telemetry
        AdmarkService.getInstance().setFeedIncluded(feed, included);
    }

    @Nullable
    public static AdmarkScanSummary getStoredScan(@Nullable FeedItem item) {
        if (!tracks(item)) {
            return null;
        }
        return AdmarkService.getInstance().getStoredScan(item);
    }

    public static boolean shouldQueryScan(@Nullable FeedItem item) {
        if (!tracks(item)) {
            return false;
        }
        AdmarkScanSummary summary = getStoredScan(item);
        return summary == null || summary.getStatus() != AdmarkScanSummary.Status.READY || !summary.isAudioReady();
    }

    public static void refreshStoredScan(@NonNull FeedItem item, @Nullable AdmarkScanSummary.Listener listener) {
        AdmarkService.getInstance().refreshStoredScan(item, listener);
    }

    @Nullable
    public static String getCanonicalAudioUrl(@Nullable FeedItem item) {
        return AdmarkService.getInstance().getCanonicalAudioUrl(item);
    }

    public static void analyzeEpisode(@NonNull FeedItem item, @Nullable AdmarkScanSummary.Listener listener) {
        Telemetry.track("admark_analyze_episode", null); // FORK: telemetry
        AdmarkService.getInstance().analyzeEpisode(item, listener);
    }

    /** After a successful Alto sign-in, retry episodes that failed with an auth error. */
    public static void retryPendingAuthFailures() {
        AdmarkService.getInstance().retryPendingAuthFailures();
    }

    public static void queueAuthRetry(@NonNull FeedItem item) {
        if (item.getId() > 0) {
            de.danoeh.antennapod.storage.preferences.AdmarkPreferences.addPendingAuthItemId(item.getId());
        }
    }

    @NonNull
    public static List<AdmarkSkipRange> getPlaybackRanges(@Nullable FeedItem item) {
        return AdmarkService.getInstance().getPlaybackRanges(item);
    }

    @NonNull
    public static List<AdmarkSkipRange> getCachedRanges(@Nullable FeedItem item) {
        return AdmarkService.getInstance().getCachedRanges(item);
    }

    @NonNull
    public static List<AdmarkSkipRange> getDisplayRanges(@Nullable FeedItem item) {
        List<AdmarkSkipRange> playback = getPlaybackRanges(item);
        if (!playback.isEmpty()) {
            return playback;
        }
        return getCachedRanges(item);
    }

    public static void loadRangesForDisplay(@Nullable FeedItem item,
                                            @NonNull AdmarkService.RangesListener listener) {
        AdmarkService.getInstance().loadRangesForDisplay(item, listener);
    }

    public static boolean tracks(@Nullable FeedItem item) {
        if (item == null || item.getMedia() == null || !AdmarkPreferences.isEnabled()) {
            return false;
        }
        if (item.getFeed() != null && item.getFeed().isLocalFeed()) {
            return false;
        }
        // Lookups of existing skip markers work for every podcast; only new
        // analysis is gated by the per-podcast include toggle.
        return true;
    }
}
