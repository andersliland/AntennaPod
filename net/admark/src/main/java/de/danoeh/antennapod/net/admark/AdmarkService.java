package de.danoeh.antennapod.net.admark;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Log;
import android.util.LruCache;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.danoeh.antennapod.model.feed.Feed;
import de.danoeh.antennapod.model.feed.FeedItem;
import de.danoeh.antennapod.model.feed.FeedMedia;
import de.danoeh.antennapod.net.download.serviceinterface.FeedUpdateManager;
import de.danoeh.antennapod.storage.database.DBReader;
import de.danoeh.antennapod.storage.database.DBWriter;
import de.danoeh.antennapod.storage.preferences.AdmarkPreferences;

import okhttp3.HttpUrl;
import org.greenrobot.eventbus.EventBus;
import org.json.JSONException;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class AdmarkService {
    private static final String TAG = "AdmarkService";
    private static final int MAX_POLL_ATTEMPTS = 5;
    private static final long POLL_DELAY_MS = 1500L;
    private static final long STREAM_VERIFY_TTL_MS = 10 * 60 * 1000L;
    private static final int SCAN_SUMMARY_MAX_ENTRIES = 250;
    private static final AdmarkService INSTANCE = new AdmarkService();

    private final AdmarkClient client = new AdmarkClient();
    private volatile boolean deviceReported = false;
    private final Map<Long, String> verifiedAudio = new ConcurrentHashMap<>();
    private final Map<Long, Long> streamVerifiedAt = new ConcurrentHashMap<>();
    private final Map<Long, List<AdmarkSkipRange>> playbackRanges = new ConcurrentHashMap<>();
    private final LruCache<String, AdmarkEpisodeMarks> cache = new LruCache<>(64);
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final ExecutorService scanExecutor = Executors.newFixedThreadPool(2);
    private final Map<String, List<AdmarkScanSummary.Listener>> scanListeners = new HashMap<>();
    private final Map<String, Long> scanAttempts = new ConcurrentHashMap<>();
    private final Set<String> autoEnqueueInFlight =
            Collections.newSetFromMap(new ConcurrentHashMap<>());
    private final Set<String> offeredSuggestions =
            Collections.newSetFromMap(new ConcurrentHashMap<>());
    private final Object proxyLock = new Object();
    private Context appContext;
    private volatile String lastReconcileError;

    private AdmarkService() {
    }

    public static AdmarkService getInstance() {
        return INSTANCE;
    }

    public void init(@NonNull Context context) {
        this.appContext = context.getApplicationContext();
        pruneScanSummaries();
        prefetchSeriesStats(false, null);
    }

    /** Caps persisted per-episode scan summaries so prefs cannot grow forever. */
    private void pruneScanSummaries() {
        try {
            java.util.List<String> keys = AdmarkPreferences.getScanSummaryKeys();
            if (keys.size() <= SCAN_SUMMARY_MAX_ENTRIES) {
                return;
            }
            StringBuilder order = new StringBuilder(AdmarkPreferences.getScanOrder());
            for (String key : keys) {
                if (order.indexOf(key) < 0) {
                    if (order.length() > 0) {
                        order.append(',');
                    }
                    order.append(key);
                }
            }
            AdmarkKeyLru.Result result = AdmarkKeyLru.push(order.toString(), "", SCAN_SUMMARY_MAX_ENTRIES);
            AdmarkPreferences.putScanOrder(result.order);
            for (String evicted : result.evicted) {
                AdmarkPreferences.removeScanSummary(evicted);
            }
            Log.i(TAG, "pruned " + result.evicted.size() + " old scan summaries");
        } catch (Exception e) {
            Log.d(TAG, "scan summary prune failed: " + e.getMessage());
        }
    }

    public void enqueueAnalysisIfNeeded(@Nullable FeedItem item) {
        if (!canAutoAnalyze(item) || !AdmarkPreferences.isAutoEnqueueEnabled()) {
            return;
        }
        final String key = cacheKey(item);
        // Bulk feed refreshes enqueue many episodes; keep them off the proxy
        // executor and skip episodes that already have a scan in flight.
        if (!autoEnqueueInFlight.add(key)) {
            return;
        }
        scanExecutor.execute(() -> {
            try {
                ensureMarksInternal(item, true, false);
            } catch (Exception e) {
                Log.d(TAG, "enqueueAnalysisIfNeeded failed: " + e.getMessage());
            } finally {
                autoEnqueueInFlight.remove(key);
            }
        });
    }

    public void enqueueAnalysisForNewItems(@Nullable List<FeedItem> items) {
        if (items == null || items.isEmpty() || !AdmarkPreferences.isEnabled()
                || !AdmarkPreferences.isAutoEnqueueEnabled()) {
            return;
        }
        for (FeedItem item : items) {
            if (item != null) {
                enqueueAnalysisIfNeeded(item);
            }
        }
    }

    public void registerSubscription(@Nullable Feed feed) {
        if (feed == null || feed.isLocalFeed() || !AdmarkPreferences.isEnabled()
                || !AdmarkPreferences.isFeedIncluded(feed.getId())) {
            return;
        }
        final long feedId = feed.getId();
        final String title = feed.getTitle();
        final String currentUrl = feed.getDownloadUrl();
        executor.execute(() -> proxyFeed(feedId, title, currentUrl, false));
    }

    public void unregisterSubscription(@Nullable Feed feed) {
        if (feed == null || feed.isLocalFeed() || !AdmarkPreferences.isEnabled()) {
            return;
        }
        final long feedId = feed.getId();
        final String originalUrl = AdmarkPreferences.getOriginalFeedUrl(feedId);
        final String feedUrl = !TextUtils.isEmpty(originalUrl) ? originalUrl : feed.getDownloadUrl();
        final String podcastId = AdmarkPreferences.getPodcastId(feedId);
        executor.execute(() -> {
            try {
                client.unregisterSubscription(feedUrl, podcastId);
            } catch (Exception e) {
                Log.d(TAG, "unregisterSubscription failed: " + e.getMessage());
            } finally {
                AdmarkPreferences.clearProxyMapping(feedId);
            }
        });
    }

    public void scheduleMigrationIfNeeded() {
        if (!AdmarkPreferences.isEnabled() || AdmarkPreferences.isMigrationDone() || appContext == null) {
            return;
        }
        AdmarkPreferences.setProxyStatus(AdmarkPreferences.STATUS_PENDING, "Migrating subscriptions");
        AdmarkProxyWorker.enqueueMigrate(appContext);
    }

    public void routeAllViaAdmark() {
        if (!AdmarkPreferences.isEnabled() || appContext == null) {
            return;
        }
        AdmarkPreferences.setMigrationDone(false);
        AdmarkPreferences.setProxyStatus(AdmarkPreferences.STATUS_PENDING, "Routing all feeds via admark");
        AdmarkProxyWorker.enqueueMigrate(appContext);
    }

    public void disableAndRevertProxies() {
        if (appContext != null) {
            AdmarkProxyWorker.cancelAll(appContext);
        }
        List<Feed> feeds = DBReader.getFeedList();
        for (Feed feed : feeds) {
            if (feed == null) {
                continue;
            }
            long feedId = feed.getId();
            String original = AdmarkPreferences.getOriginalFeedUrl(feedId);
            if (TextUtils.isEmpty(original)) {
                AdmarkPreferences.clearProxyMapping(feedId);
                continue;
            }
            String current = feed.getDownloadUrl();
            try {
                if (!TextUtils.isEmpty(current) && !original.equals(current)) {
                    DBWriter.updateFeedDownloadURL(current, original).get();
                }
            } catch (Exception e) {
                Log.w(TAG, "disable revert failed: " + e.getMessage());
            }
            AdmarkPreferences.clearProxyMapping(feedId);
        }
        AdmarkPreferences.setMigrationDone(false);
        AdmarkPreferences.setProxyStatus(AdmarkPreferences.STATUS_IDLE, "AdMark disabled");
        invalidateAllMarks();
    }

    public boolean migrateAllSubscriptions(@NonNull Context context) {
        if (!AdmarkPreferences.isEnabled()) {
            return true;
        }
        List<Feed> feeds = DBReader.getFeedList();
        boolean allOk = true;
        int routed = 0;
        for (Feed feed : feeds) {
            if (feed == null || feed.isLocalFeed() || feed.getState() != Feed.STATE_SUBSCRIBED
                    || !AdmarkPreferences.isFeedIncluded(feed.getId())) {
                continue;
            }
            boolean ok = proxyFeed(feed.getId(), feed.getTitle(), feed.getDownloadUrl(), true);
            if (ok) {
                routed++;
            } else {
                allOk = false;
            }
        }
        if (allOk) {
            AdmarkPreferences.setMigrationDone(true);
            AdmarkPreferences.setProxyStatus(AdmarkPreferences.STATUS_OK,
                    routed == 0 ? "No feeds to route" : "Routed " + routed + " feed(s)");
        } else {
            AdmarkPreferences.setProxyStatus(AdmarkPreferences.STATUS_ERROR,
                    "Some feeds could not be routed; retrying");
            AdmarkProxyWorker.enqueueRetry(context);
        }
        return allOk;
    }

    /** Re-run lookups/analyses that failed because Alto sign-in was missing or expired. */
    public void retryPendingAuthFailures() {
        AdmarkAuthPrompt.cancelNotification();
        Set<Long> pending = new HashSet<>(AdmarkPreferences.getPendingAuthItemIds());
        if (pending.isEmpty()) {
            return;
        }
        for (Long itemId : pending) {
            FeedItem item = DBReader.getFeedItem(itemId);
            AdmarkPreferences.removePendingAuthItemId(itemId);
            if (item == null) {
                continue;
            }
            analyzeEpisode(item, null);
        }
    }

    public boolean retryPendingProxies(@NonNull Context context) {
        if (!AdmarkPreferences.isEnabled()) {
            AdmarkPreferences.setProxyStatus(AdmarkPreferences.STATUS_IDLE, null);
            return true;
        }
        Set<Long> pending = AdmarkPreferences.getPendingFeedIds();
        if (pending.isEmpty()) {
            if (!AdmarkPreferences.isMigrationDone()) {
                return migrateAllSubscriptions(context);
            }
            AdmarkPreferences.setProxyStatus(AdmarkPreferences.STATUS_OK, "All feeds routed");
            return true;
        }
        boolean allOk = true;
        for (Long feedId : pending) {
            Feed feed = DBReader.getFeed(feedId, false, 0, 0);
            if (feed == null) {
                AdmarkPreferences.removePendingFeedId(feedId);
                continue;
            }
            boolean ok = proxyFeed(feed.getId(), feed.getTitle(), feed.getDownloadUrl(), true);
            if (!ok) {
                allOk = false;
            }
        }
        if (allOk) {
            AdmarkPreferences.setProxyStatus(AdmarkPreferences.STATUS_OK, "All feeds routed");
            if (!AdmarkPreferences.isMigrationDone()) {
                AdmarkPreferences.setMigrationDone(true);
            }
        } else {
            AdmarkPreferences.setProxyStatus(AdmarkPreferences.STATUS_ERROR,
                    "admark unreachable; will retry");
        }
        return allOk;
    }

    public void onFeedRefreshFailed(@Nullable Feed feed) {
        onFeedRefreshFailed(feed, false);
    }

    /**
     * Records a proxied-feed refresh failure. Reverts to the original URL after
     * several consecutive failures, or immediately when the proxy host itself
     * is unreachable. Returns true when the feed was reverted and a refresh
     * against the original URL should be attempted.
     */
    public boolean onFeedRefreshFailed(@Nullable Feed feed, boolean hostUnreachable) {
        if (feed == null || !AdmarkPreferences.isProxied(feed.getId())) {
            return false;
        }
        int failures = AdmarkPreferences.getRefreshFailureCount(feed.getId()) + 1;
        AdmarkPreferences.setRefreshFailureCount(feed.getId(), failures);
        if (!AdmarkRevertPolicy.shouldRevert(failures, hostUnreachable)) {
            Log.d(TAG, "refresh failed " + failures + "x; keeping proxied feed");
            return false;
        }
        revertToOriginal(feed.getId(), feed.getDownloadUrl(), true);
        String original = AdmarkPreferences.getOriginalFeedUrl(feed.getId());
        if (!TextUtils.isEmpty(original)) {
            feed.setDownloadUrl(original);
            return true;
        }
        return false;
    }

    public void onFeedRefreshed(@Nullable Feed feed) {
        if (feed == null) {
            return;
        }
        AdmarkPreferences.setRefreshFailureCount(feed.getId(), 0);
    }

    /**
     * Synchronises this device with the signed-in account's AdMark memberships.
     *
     * <p>Since AdMark became multi-user, every account has its own membership,
     * capability token and {@code proxied_feed_url}, and analysis settings are
     * stored per user per podcast. This therefore:
     * <ol>
     *   <li>re-registers every included local feed so the device uses the
     *       signed-in account's own {@code proxied_feed_url} and membership id
     *       (a URL or id issued to another account answers 403/404);</li>
     *   <li>when started manually, deletes this account's AdMark subscriptions
     *       whose podcast is no longer in the local library. Automatic runs
     *       never delete subscriptions added on another device or the web.</li>
     * </ol>
     * Reports the outcome via the proxy status shown on the settings screen.
     */
    public void reconcileSubscriptions() {
        executor.execute(() -> reconcileSubscriptionsNow("manual"));
    }

    /**
     * Runs reconcile once per app update to the multi-user client, and whenever
     * the signed-in Alto account changed since the last successful reconcile.
     * Called on app start and after sign-in.
     */
    public void reconcileIfNeeded(@NonNull String reason) {
        executor.execute(() -> {
            if (!AdmarkPreferences.isEnabled() || !AdmarkAuth.isSignedIn(AdmarkPreferences.getContext())) {
                return;
            }
            String account = currentAccountKey();
            String reconciled = AdmarkPreferences.getReconciledAccount();
            boolean versionPending = AdmarkPreferences.getReconcileVersion() < RECONCILE_VERSION;
            boolean accountChanged = account != null && !account.equals(reconciled);
            if (versionPending || accountChanged || reconciled == null) {
                Log.i(TAG, "auto reconcile (" + reason + "): versionPending=" + versionPending
                        + " accountChanged=" + accountChanged);
                reconcileSubscriptionsNow(reason);
            } else if (!deviceReported || !"app start".equals(reason)) {
                try {
                    // Lets AdMark show this device's details under connected devices.
                    client.fetchSubscriptions();
                    deviceReported = true;
                } catch (Exception e) {
                    Log.w(TAG, "Could not report device details", e);
                }
            }
        });
    }

    /** Bump when a server change requires every device to reconcile again. */
    static final int RECONCILE_VERSION = 1;

    @Nullable
    private static String currentAccountKey() {
        try {
            String idToken = AdmarkAuth.load(AdmarkPreferences.getContext()).getIdToken();
            Map<String, String> claims = AdmarkIdToken.claims(idToken);
            String sub = claims.get("sub");
            if (!TextUtils.isEmpty(sub)) {
                return sub;
            }
            String email = claims.get("email");
            return TextUtils.isEmpty(email) ? "signed-in" : email;
        } catch (Exception e) {
            return "signed-in";
        }
    }

    private void reconcileSubscriptionsNow(@NonNull String reason) {
        if (!AdmarkPreferences.isEnabled()) {
            return;
        }
        if (!AdmarkAuth.isSignedIn(AdmarkPreferences.getContext())) {
            AdmarkPreferences.setProxyStatus(AdmarkPreferences.STATUS_ERROR,
                    "Reconcile skipped: not signed in (Settings → admark → Sign in with Alto)");
            return;
        }
        try {
            java.util.Set<String> localOriginals = new java.util.HashSet<>();
            int routed = 0;
            int failed = 0;
            lastReconcileError = null;
            String accountBefore = currentAccountKey();
            String previousAccount = AdmarkPreferences.getReconciledAccount();
            boolean switchedAccount = previousAccount != null && !previousAccount.equals(accountBefore);
            if (switchedAccount) {
                clearAccountCaches();
            }
            Map<String, AdmarkSubscriptionResult> existing = new HashMap<>();
            List<AdmarkSubscriptionResult> before = client.fetchSubscriptions();
            if (before == null) {
                throw new IOException("Reconcile failed: could not read subscriptions from AdMark base URL "
                        + AdmarkPreferences.getBaseUrl());
            }
            for (AdmarkSubscriptionResult subscription : before) {
                if (!TextUtils.isEmpty(subscription.getFeedUrl())) {
                    existing.put(normalizeFeedUrl(subscription.getFeedUrl()), subscription);
                }
            }
            for (Feed feed : DBReader.getFeedList()) {
                if (feed == null || feed.isLocalFeed()) {
                    continue;
                }
                String original = AdmarkPreferences.getOriginalFeedUrl(feed.getId());
                String local = normalizeFeedUrl(!TextUtils.isEmpty(original) ? original : feed.getDownloadUrl());
                localOriginals.add(local);
                if (feed.getState() != Feed.STATE_SUBSCRIBED) {
                    continue;
                }
                if (!AdmarkPreferences.isFeedIncluded(feed.getId())) {
                    continue;
                }
                if (!java.util.Objects.equals(accountBefore, currentAccountKey())) {
                    throw new IOException("Reconcile interrupted: signed-in Alto account changed");
                }
                AdmarkSubscriptionResult mine = existing.get(local);
                boolean ok;
                if (mine != null && Boolean.FALSE.equals(mine.getActive())) {
                    // A paused membership stays paused; only activate new or active ones.
                    ok = proxyFeed(feed.getId(), feed.getTitle(), feed.getDownloadUrl(), true, true, false);
                } else if (mine != null && !switchedAccount
                        && !TextUtils.isEmpty(mine.getProxiedFeedUrl())
                        && mine.getProxiedFeedUrl().equals(feed.getDownloadUrl())
                        && mine.getProxiedFeedUrl().equals(AdmarkPreferences.getProxiedFeedUrl(feed.getId()))
                        && !TextUtils.isEmpty(original)) {
                    // Already routed to this account's membership; no write needed.
                    if (!TextUtils.isEmpty(mine.getPodcastId())) {
                        AdmarkPreferences.putPodcastId(feed.getId(), mine.getPodcastId());
                    }
                    AdmarkPreferences.removePendingFeedId(feed.getId());
                    ok = true;
                } else {
                    ok = proxyFeed(feed.getId(), feed.getTitle(), feed.getDownloadUrl(), true, true, true);
                }
                if (ok) {
                    routed++;
                } else {
                    failed++;
                }
            }
            if (!java.util.Objects.equals(accountBefore, currentAccountKey())) {
                throw new IOException("Reconcile interrupted: signed-in Alto account changed");
            }
            java.util.List<AdmarkSubscriptionResult> remote = "manual".equals(reason)
                    ? client.fetchSubscriptions() : null;
            int deleted = 0;
            if (remote != null) {
                for (AdmarkSubscriptionResult subscription : remote) {
                    String original = !TextUtils.isEmpty(subscription.getFeedUrl())
                            ? subscription.getFeedUrl() : null;
                    if (original == null || localOriginals.contains(normalizeFeedUrl(original))) {
                        continue;
                    }
                    try {
                        client.unregisterSubscription(original, subscription.getId());
                        deleted++;
                    } catch (IOException e) {
                        Log.d(TAG, "reconcile delete failed: " + e.getMessage());
                    }
                }
            }
            String detail = "Reconcile (" + reason + "): routed " + routed + " feed(s) to this account"
                    + (failed > 0 ? ", " + failed + " failed"
                            + (lastReconcileError != null ? " (" + lastReconcileError + ")" : "") : "")
                    + (deleted > 0 ? ", removed " + deleted + " stale subscription(s)" : "");
            if (failed == 0) {
                String account = currentAccountKey();
                if (account != null) {
                    AdmarkPreferences.setReconciledAccount(account);
                }
                AdmarkPreferences.setReconcileVersion(RECONCILE_VERSION);
                AdmarkPreferences.setProxyStatus(AdmarkPreferences.STATUS_OK, detail);
            } else {
                AdmarkPreferences.setProxyStatus(AdmarkPreferences.STATUS_ERROR, detail + "; will retry");
            }
            invalidateAllMarks();
            seriesStatsCache = null;
        } catch (Exception e) {
            String detail = e instanceof AdmarkHttpException
                    ? ((AdmarkHttpException) e).getDetails() : e.getClass().getSimpleName() + ": " + e.getMessage();
            Log.w(TAG, "reconcileSubscriptions failed: " + detail);
            AdmarkPreferences.setProxyStatus(AdmarkPreferences.STATUS_ERROR, "Reconcile failed: " + detail);
            if (AdmarkHttpException.isAuthProblem(e)) {
                AdmarkAuthPrompt.consider(e, null);
            }
        }
    }

    static String normalizeFeedUrl(@Nullable String url) {
        if (url == null) {
            return "";
        }
        String trimmed = url.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    public void recordSkip(long skippedMs) {
        if (skippedMs <= 0) {
            return;
        }
        AdmarkSkipStats stats = AdmarkSkipStats.parse(AdmarkPreferences.getSkipStats());
        if (stats == null) {
            stats = new AdmarkSkipStats(0, 0);
        }
        AdmarkPreferences.setSkipStats(stats.withSkip(skippedMs).encode());
    }

    @Nullable
    public AdmarkSkipStats getSkipStats() {
        return AdmarkSkipStats.parse(AdmarkPreferences.getSkipStats());
    }

    public void onAudioDownloaded(@Nullable FeedItem item, @Nullable String expectedSha256,
                                  @Nullable String localPath) {
        if (item == null) {
            return;
        }
        String key = shaKey(item);
        if (!TextUtils.isEmpty(expectedSha256)) {
            AdmarkPreferences.putExpectedAudioSha256(key, expectedSha256);
            if (!TextUtils.isEmpty(localPath)) {
                String actual = memoizedAudioSha(item);
                if (actual != null && !AdmarkSha256.matches(expectedSha256, actual)) {
                    Log.w(TAG, "audio sha256 mismatch for " + key);
                    AdmarkPreferences.clearExpectedAudioSha256(key);
                }
            }
        }
        invalidate(item);
        enqueueAnalysisIfNeeded(item);
    }

    /** Receives series stats on the main thread; stats is null when the server could not be reached. */
    public interface SeriesStatsListener {
        void onSeriesStats(@Nullable AdmarkSeriesStats stats);
    }

    /** Receives the ranking rows on the main thread. */
    public interface SeriesRankingListener {
        void onSeriesRanking(@NonNull List<AdmarkSeriesRow> rows, boolean statsUnavailable);
    }

    private static final long SERIES_STATS_TTL_MS = 60_000L;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private volatile Map<String, AdmarkSeriesStats> seriesStatsCache;
    private volatile long seriesStatsFetchedAt;

    @NonNull
    private Map<String, AdmarkSeriesStats> fetchSeriesStats(boolean force) throws IOException {
        Map<String, AdmarkSeriesStats> cached = seriesStatsCache;
        if (!force && cached != null && SystemClock.elapsedRealtime() - seriesStatsFetchedAt < SERIES_STATS_TTL_MS) {
            return cached;
        }
        Map<String, AdmarkSeriesStats> fresh = client.fetchFeedStats();
        seriesStatsCache = fresh;
        seriesStatsFetchedAt = SystemClock.elapsedRealtime();
        return fresh;
    }

    @NonNull
    private static AdmarkSeriesStats statsFor(@Nullable Map<String, AdmarkSeriesStats> all, @NonNull Feed feed) {
        String url = AdmarkSeriesStats.normalizeFeedUrl(AdmarkClient.resolveOriginalFeedUrl(feed));
        AdmarkSeriesStats found = all == null ? null : all.get(url);
        return found != null ? found : AdmarkSeriesStats.none(url, 0);
    }

    public void loadSeriesStats(@Nullable Feed feed, @NonNull SeriesStatsListener listener, boolean force) {
        if (feed == null || feed.isLocalFeed() || !AdmarkPreferences.isEnabled()) {
            mainHandler.post(() -> listener.onSeriesStats(null));
            return;
        }
        scanExecutor.execute(() -> {
            AdmarkSeriesStats stats = null;
            try {
                stats = statsFor(fetchSeriesStats(force), feed);
            } catch (Exception e) {
                Log.d(TAG, "series stats unavailable: " + e.getMessage());
                if (AdmarkHttpException.isAuthProblem(e)) {
                    AdmarkAuthPrompt.consider(e, null);
                }
            }
            final AdmarkSeriesStats result = stats;
            mainHandler.post(() -> listener.onSeriesStats(result));
        });
    }

    public void loadSeriesRanking(@NonNull SeriesRankingListener listener, boolean force) {
        scanExecutor.execute(() -> {
            Map<String, AdmarkSeriesStats> all = null;
            boolean unavailable = false;
            if (AdmarkPreferences.isEnabled()) {
                try {
                    all = fetchSeriesStats(force);
                } catch (Exception e) {
                    unavailable = true;
                    Log.d(TAG, "series ranking stats unavailable: " + e.getMessage());
                    if (AdmarkHttpException.isAuthProblem(e)) {
                        AdmarkAuthPrompt.consider(e, null);
                    }
                }
            } else {
                unavailable = true;
            }
            List<AdmarkSeriesRow> rows = new ArrayList<>();
            for (Feed feed : DBReader.getFeedList()) {
                if (feed == null || feed.isLocalFeed() || feed.getState() != Feed.STATE_SUBSCRIBED) {
                    continue;
                }
                rows.add(new AdmarkSeriesRow(feed, statsFor(all, feed)));
            }
            final List<AdmarkSeriesRow> sorted = AdmarkSeriesRanking.sorted(rows);
            final boolean failed = unavailable;
            mainHandler.post(() -> listener.onSeriesRanking(sorted, failed));
        });
    }

    /** Cached series stats without a network call. Null if nothing has been fetched yet. */
    @Nullable
    public AdmarkSeriesStats peekSeriesStats(@Nullable Feed feed) {
        if (feed == null || feed.isLocalFeed()) {
            return null;
        }
        Map<String, AdmarkSeriesStats> cached = seriesStatsCache;
        if (cached == null) {
            return null;
        }
        return statsFor(cached, feed);
    }

    /**
     * Loads every series' stats once (reusing the 60s cache unless {@code force} is set),
     * then runs {@code onDone} on the main thread. The subscriptions grid should call this
     * instead of requesting stats per cover.
     */
    public void prefetchSeriesStats(boolean force, @Nullable Runnable onDone) {
        if (!AdmarkPreferences.isEnabled()) {
            if (onDone != null) {
                mainHandler.post(onDone);
            }
            return;
        }
        scanExecutor.execute(() -> {
            try {
                fetchSeriesStats(force);
            } catch (Exception e) {
                Log.d(TAG, "series stats prefetch failed: " + e.getMessage());
            }
            if (onDone != null) {
                mainHandler.post(onDone);
            }
        });
    }

    public void setFeedIncluded(@Nullable Feed feed, boolean included) {
        if (feed == null || feed.getId() <= 0 || feed.isLocalFeed()) {
            return;
        }
        AdmarkPreferences.setFeedIncluded(feed.getId(), included);
        if (!AdmarkPreferences.isEnabled()) {
            return;
        }
        if (included) {
            registerSubscription(feed);
            return;
        }
        final long feedId = feed.getId();
        final String currentUrl = feed.getDownloadUrl();
        final String originalUrl = AdmarkPreferences.getOriginalFeedUrl(feedId);
        final String podcastId = AdmarkPreferences.getPodcastId(feedId);
        final String feedUrl = !TextUtils.isEmpty(originalUrl) ? originalUrl : currentUrl;
        executor.execute(() -> {
            boolean reverted = true;
            try {
                if (!TextUtils.isEmpty(originalUrl) && !TextUtils.isEmpty(currentUrl)
                        && !originalUrl.equals(currentUrl)) {
                    DBWriter.updateFeedDownloadURL(currentUrl, originalUrl).get();
                }
                try {
                    client.registerSubscription(feedUrl, null, Boolean.FALSE, 0L);
                } catch (Exception e) {
                    Log.d(TAG, "deactivate on exclude failed: " + e.getMessage());
                }
            } catch (Exception e) {
                reverted = false;
                Log.d(TAG, "exclude feed failed: " + e.getMessage());
            }
            if (reverted) {
                AdmarkPreferences.clearProxyMapping(feedId);
            }
        });
    }

    @NonNull
    public String scanKey(@NonNull FeedItem item) {
        return cacheKey(item);
    }

    @Nullable
    public AdmarkScanSummary getStoredScan(@NonNull FeedItem item) {
        String key = cacheKey(item);
        AdmarkEpisodeMarks marks = cache.get(key);
        AdmarkScanSummary summary = marks == null
                ? AdmarkScanSummary.parse(AdmarkPreferences.getScanSummary(key))
                : AdmarkScanSummary.fromMarks(marks);
        String signature = audioSignature(item);
        if (summary == null) {
            return null;
        }
        boolean localReady = signature != null && signature.equals(verifiedAudio.get(item.getId()));
        summary = summary.withAudioReady(localReady || isStreamVerifiedFresh(item.getId()));
        if (summary.getStatus() == AdmarkScanSummary.Status.FAILED) {
            String[] error = splitError(AdmarkPreferences.getScanError(key));
            if (error != null) {
                summary = summary.withError(error[0], error[1]);
            }
        }
        return summary;
    }

    /** Submit listener feedback ("not_an_ad" / "missed_ad") for the current playback position. */
    public void submitFeedback(@NonNull FeedItem item,
                               @NonNull String action,
                               int positionMs) throws IOException, JSONException {
        String guid = item.getItemIdentifier();
        if (TextUtils.isEmpty(guid)) {
            throw new IOException("Episode has no identifier");
        }
        Feed feed = item.getFeed();
        String feedUrl = null;
        if (feed != null) {
            String original = AdmarkPreferences.getOriginalFeedUrl(feed.getId());
            feedUrl = !TextUtils.isEmpty(original) ? original : feed.getDownloadUrl();
        }
        double positionSeconds = Math.max(0.0, positionMs / 1000.0);
        client.submitFeedback(action, guid, feedUrl, positionSeconds, 30.0);
        cache.remove(cacheKey(item));
        playbackRanges.remove(item.getId());
    }

    /** Last technical error report for the episode, if any. */
    @Nullable
    public String getScanErrorDetails(@NonNull FeedItem item) {
        String[] error = splitError(AdmarkPreferences.getScanError(cacheKey(item)));
        return error == null ? null : error[1];
    }

    @Nullable
    private static String[] splitError(@Nullable String stored) {
        if (TextUtils.isEmpty(stored)) {
            return null;
        }
        int split = stored.indexOf("\n\n");
        if (split < 0) {
            return new String[]{stored, stored};
        }
        return new String[]{stored.substring(0, split), stored.substring(split + 2)};
    }

    private static void storeError(@NonNull String key, @NonNull String shortReason, @NonNull String details) {
        AdmarkPreferences.putScanError(key, shortReason + "\n\n" + details);
    }

    /** Short reason + full report for a client-side failure. */
    @NonNull
    static String[] describeFailure(@NonNull String operation, @NonNull FeedItem item, @NonNull Throwable error) {
        String shortReason;
        if (error instanceof AdmarkHttpException) {
            AdmarkHttpException http = (AdmarkHttpException) error;
            shortReason = operation + ": " + http.getShortReason();
        } else {
            shortReason = operation + ": " + error.getClass().getSimpleName();
        }
        StringBuilder details = new StringBuilder();
        details.append("Operation: ").append(operation).append('\n');
        appendEpisode(details, item);
        details.append('\n').append(AdmarkHttpException.describe(error));
        return new String[]{shortReason, details.toString()};
    }

    /** Report for a job the server marked as failed (error_code / error / error_detail). */
    @Nullable
    static String[] describeServerFailure(@NonNull FeedItem item, @NonNull AdmarkEpisodeMarks marks) {
        if (marks.getStatus() != AdmarkEpisodeMarks.Status.FAILED) {
            return null;
        }
        final String code = marks.getErrorCode();
        final String shortReason = "Server: " + (code != null ? code
                : marks.getErrorMessage() != null ? marks.getErrorMessage() : "analysis failed");
        StringBuilder details = new StringBuilder("AdMark analysis failed on the server\n");
        appendEpisode(details, item);
        if (marks.getJobId() != null) {
            details.append("Job id: ").append(marks.getJobId()).append('\n');
        }
        if (marks.getStage() != null) {
            details.append("Stage: ").append(marks.getStage()).append('\n');
        }
        details.append("Error code: ").append(code == null ? "(none reported)" : code).append('\n');
        if (marks.getErrorMessage() != null) {
            details.append("Message: ").append(marks.getErrorMessage()).append('\n');
        }
        if (marks.getErrorDetail() != null) {
            details.append("Detail:\n").append(marks.getErrorDetail()).append('\n');
        }
        details.append("Time: ").append(AdmarkHttpException.isoUtc(System.currentTimeMillis())).append('\n');
        details.append("Tap Retry to submit the episode again.");
        return new String[]{shortReason, details.toString()};
    }

    private static void appendEpisode(StringBuilder sb, FeedItem item) {
        sb.append("Episode: ").append(item.getTitle()).append('\n');
        sb.append("GUID: ").append(item.getItemIdentifier()).append('\n');
        if (item.getFeed() != null) {
            sb.append("Podcast: ").append(item.getFeed().getTitle()).append('\n');
            sb.append("Feed URL: ").append(redactUrl(AdmarkClient.resolveOriginalFeedUrl(item.getFeed())))
                    .append('\n');
        }
        sb.append("AdMark base: ").append(AdmarkPreferences.getBaseUrl()).append('\n');
    }

    @Nullable
    private static String redactUrl(@Nullable String url) {
        if (url == null) {
            return null;
        }
        HttpUrl parsed = HttpUrl.parse(url);
        return parsed == null ? url : AdmarkClient.redact(parsed);
    }

    @Nullable
    private static String audioSignature(FeedItem item) {
        FeedMedia media = item.getMedia();
        if (media == null || !media.isDownloaded() || TextUtils.isEmpty(media.getLocalFileUrl())) {
            return null;
        }
        File file = new File(media.getLocalFileUrl());
        return file.isFile() ? file.getPath() + "|" + file.length() + "|" + file.lastModified() : null;
    }

    @Nullable
    private AdmarkScanSummary summaryFor(FeedItem item, AdmarkEpisodeMarks marks) {
        AdmarkScanSummary summary = AdmarkScanSummary.fromMarks(marks);
        if (summary != null && summary.getStatus() == AdmarkScanSummary.Status.READY) {
            String signature = audioSignature(item);
            boolean localReady = signature != null && audioShaMatches(item, marks);
            if (localReady) {
                verifiedAudio.put(item.getId(), signature);
            } else {
                verifiedAudio.remove(item.getId());
            }
            return summary.withAudioReady(localReady || isStreamVerifiedFresh(item.getId()));
        }
        return summary;
    }

    public void refreshStoredScan(@NonNull FeedItem item, @Nullable AdmarkScanSummary.Listener listener) {
        if (!canLookup(item)) {
            dispatch(listener, null);
            return;
        }
        String key = cacheKey(item);
        AdmarkScanSummary storedSummary = getStoredScan(item);
        if (storedSummary != null && storedSummary.getStatus() == AdmarkScanSummary.Status.READY
                && storedSummary.isAudioReady()) {
            dispatch(listener, storedSummary);
            return;
        }
        synchronized (scanListeners) {
            Long lastAttempt = scanAttempts.get(key);
            if (lastAttempt != null && SystemClock.elapsedRealtime() - lastAttempt < 10000
                    && !scanListeners.containsKey(key)) {
                dispatch(listener, storedSummary);
                return;
            }
            List<AdmarkScanSummary.Listener> listeners = scanListeners.get(key);
            boolean start = listeners == null;
            if (start) {
                listeners = new ArrayList<>();
                scanListeners.put(key, listeners);
                scanAttempts.put(key, SystemClock.elapsedRealtime());
            }
            if (listener != null) {
                listeners.add(listener);
            }
            if (!start) {
                return;
            }
        }
        scanExecutor.execute(() -> {
            AdmarkScanSummary summary = storedSummary;
            AdmarkClient.setColdStartListener((elapsedMs, attempt, reason) -> {
                List<AdmarkScanSummary.Listener> waiting;
                synchronized (scanListeners) {
                    List<AdmarkScanSummary.Listener> current = scanListeners.get(key);
                    waiting = current == null ? null : new ArrayList<>(current);
                }
                if (waiting != null) {
                    for (AdmarkScanSummary.Listener pending : waiting) {
                        dispatch(pending, AdmarkScanSummary.starting(elapsedMs));
                    }
                }
            });
            try {
                AdmarkEpisodeMarks marks = ensureMarksInternal(item, false, false);
                summary = withServerError(item, key, summaryFor(item, marks), marks);
            } catch (Exception e) {
                String[] failure = describeFailure("Lookup failed", item, e);
                Log.e(TAG, "refreshStoredScan failed\n" + failure[1]);
                AdmarkAuthPrompt.consider(e, item);
                if (storedSummary == null || storedSummary.getStatus() != AdmarkScanSummary.Status.READY) {
                    storeError(key, failure[0], failure[1]);
                    summary = AdmarkScanSummary.failed(failure[0], failure[1]);
                }
            } finally {
                AdmarkClient.setColdStartListener(null);
            }
            List<AdmarkScanSummary.Listener> listeners;
            synchronized (scanListeners) {
                listeners = scanListeners.remove(key);
            }
            if (listeners != null) {
                for (AdmarkScanSummary.Listener pending : listeners) {
                    dispatch(pending, summary);
                }
            }
        });
    }

    @Nullable
    public String getCanonicalAudioUrl(@Nullable FeedItem item) {
        if (!canLookup(item) || item.getFeed() == null || TextUtils.isEmpty(item.getItemIdentifier())
                || !AdmarkPreferences.isFeedIncluded(item.getFeedId())) {
            return null;
        }
        String base = AdmarkPreferences.getBaseUrl();
        String podcastId = AdmarkPreferences.getPodcastId(item.getFeedId());
        String proxied = AdmarkPreferences.getProxiedFeedUrl(item.getFeedId());
        HttpUrl proxyUrl = proxied == null ? null : HttpUrl.parse(proxied);
        HttpUrl baseUrl = HttpUrl.parse(base);
        String token = proxyUrl == null ? null : proxyUrl.queryParameter("token");
        if (proxyUrl == null || baseUrl == null || !proxyUrl.host().equals(baseUrl.host())
                || !proxyUrl.scheme().equals(baseUrl.scheme()) || proxyUrl.port() != baseUrl.port()
                || TextUtils.isEmpty(token) || TextUtils.isEmpty(podcastId)) {
            try {
                String original = AdmarkIntegration.getOriginalFeedUrl(item.getFeed());
                if (TextUtils.isEmpty(original)) {
                    return null;
                }
                AdmarkSubscriptionResult result = client.registerSubscription(original, item.getFeed().getTitle());
                podcastId = result.getPodcastId();
                token = result.getAccessToken();
                if (TextUtils.isEmpty(token) && result.getProxiedFeedUrl() != null) {
                    HttpUrl registered = HttpUrl.parse(result.getProxiedFeedUrl());
                    token = registered == null ? null : registered.queryParameter("token");
                }
                if (!TextUtils.isEmpty(podcastId)) {
                    AdmarkPreferences.putPodcastId(item.getFeedId(), podcastId);
                }
                if (!TextUtils.isEmpty(result.getProxiedFeedUrl())) {
                    AdmarkPreferences.putOriginalFeedUrl(item.getFeedId(), original);
                    AdmarkPreferences.putProxiedFeedUrl(item.getFeedId(), result.getProxiedFeedUrl());
                }
            } catch (IOException | JSONException e) {
                Log.d(TAG, "canonical audio unavailable");
                return null;
            }
        }
        return AdmarkAudioUrl.build(base, podcastId, item.getItemIdentifier(), token);
    }

    public void analyzeEpisode(@NonNull FeedItem item, @Nullable AdmarkScanSummary.Listener listener) {
        if (!canLookup(item)) {
            dispatch(listener, null);
            return;
        }
        scanExecutor.execute(() -> {
            String key = cacheKey(item);
            AdmarkEpisodeMarks marks;
            AdmarkClient.setColdStartListener((elapsedMs, attempt, reason) ->
                    dispatch(listener, AdmarkScanSummary.starting(elapsedMs)));
            try {
                marks = client.enqueueAnalyze(item);
                if (marks.getStatus() == AdmarkEpisodeMarks.Status.READY) {
                    marks = client.fetchMarks(item);
                }
            } catch (Exception e) {
                String[] failure = describeFailure("Submit failed", item, e);
                Log.e(TAG, "analyzeEpisode failed\n" + failure[1]);
                AdmarkAuthPrompt.consider(e, item);
                marks = AdmarkEpisodeMarks.failed();
                cache.put(key, marks);
                persistScan(key, marks);
                storeError(key, failure[0], failure[1]);
                scanAttempts.remove(key);
                dispatch(listener, AdmarkScanSummary.failed(failure[0], failure[1]));
                return;
            } finally {
                AdmarkClient.setColdStartListener(null);
            }
            cache.put(key, marks);
            persistScan(key, marks);
            scanAttempts.remove(key);
            dispatch(listener, withServerError(item, key, summaryFor(item, marks), marks));
            if (marks.getStatus() == AdmarkEpisodeMarks.Status.READY) {
                maybeOfferSuggestion(item.getFeed());
            }
        });
    }

    @NonNull
    public List<AdmarkSkipRange> getPlaybackRanges(@Nullable FeedItem item) {
        if (!canLookup(item)) {
            return Collections.emptyList();
        }
        List<AdmarkSkipRange> ranges = playbackRanges.get(item.getId());
        return ranges == null ? Collections.emptyList() : ranges;
    }

    @NonNull
    public AdmarkEpisodeMarks getMarksForPlayback(@NonNull FeedItem item) {
        if (!canLookup(item)) {
            return AdmarkEpisodeMarks.missing();
        }
        playbackRanges.remove(item.getId());
        try {
            AdmarkEpisodeMarks marks = ensureMarksInternal(item, canAutoAnalyze(item), true);
            if (marks.hasSkippableRanges() && !audioVerified(item, marks)) {
                Log.d(TAG, "skip marks withheld: audio not verified");
                return AdmarkEpisodeMarks.missing();
            }
            summaryFor(item, marks);
            if (marks.hasSkippableRanges()) {
                playbackRanges.put(item.getId(), marks.getRanges());
            }
            return marks;
        } catch (Exception e) {
            Log.d(TAG, "getMarksForPlayback failed: " + e.getMessage());
            AdmarkAuthPrompt.consider(e, item);
            return AdmarkEpisodeMarks.failed();
        }
    }

    @NonNull
    public List<AdmarkSkipRange> getCachedRanges(@Nullable FeedItem item) {
        if (item == null) {
            return Collections.emptyList();
        }
        AdmarkEpisodeMarks cached = cache.get(cacheKey(item));
        if (cached != null && cached.hasSkippableRanges()) {
            return cached.getRanges();
        }
        return Collections.emptyList();
    }

    public interface RangesListener {
        void onRanges(@NonNull List<AdmarkSkipRange> ranges);
    }

    public void loadRangesForDisplay(@Nullable FeedItem item, @NonNull RangesListener listener) {
        if (!canLookup(item)) {
            mainHandler.post(() -> listener.onRanges(Collections.emptyList()));
            return;
        }
        List<AdmarkSkipRange> cached = getCachedRanges(item);
        if (!cached.isEmpty()) {
            mainHandler.post(() -> listener.onRanges(cached));
            return;
        }
        final FeedItem requested = item;
        executor.execute(() -> {
            List<AdmarkSkipRange> ranges = Collections.emptyList();
            try {
                AdmarkEpisodeMarks marks = ensureMarksInternal(requested, false, false);
                if (marks.hasSkippableRanges()) {
                    ranges = marks.getRanges();
                }
            } catch (Exception e) {
                Log.d(TAG, "loadRangesForDisplay failed: " + e.getMessage());
            }
            final List<AdmarkSkipRange> result = ranges;
            mainHandler.post(() -> listener.onRanges(result));
        });
    }

    public void invalidate(@Nullable FeedItem item) {
        if (item != null) {
            cache.remove(cacheKey(item));
            scanAttempts.remove(cacheKey(item));
            verifiedAudio.remove(item.getId());
            streamVerifiedAt.remove(item.getId());
            playbackRanges.remove(item.getId());
        }
    }

    /** Drop cached analysis, stats and scan summaries when this account changes or signs out. */
    public void clearAccountCaches() {
        invalidateAllMarks();
        seriesStatsCache = null;
        synchronized (offeredSuggestions) {
            offeredSuggestions.clear();
        }
        for (String key : AdmarkPreferences.getScanSummaryKeys()) {
            AdmarkPreferences.removeScanSummary(key);
            AdmarkPreferences.putScanError(key, null);
        }
    }

    public void invalidateAllMarks() {
        cache.evictAll();
        playbackRanges.clear();
        verifiedAudio.clear();
        streamVerifiedAt.clear();
    }

    private boolean proxyFeed(long feedId, @Nullable String title, @Nullable String currentUrl,
                              boolean refreshAfterSwap) {
        return proxyFeed(feedId, title, currentUrl, refreshAfterSwap, false);
    }

    private boolean proxyFeed(long feedId, @Nullable String title, @Nullable String currentUrl,
                              boolean refreshAfterSwap, boolean forceReregister) {
        return proxyFeed(feedId, title, currentUrl, refreshAfterSwap, forceReregister, true);
    }

    private boolean proxyFeed(long feedId, @Nullable String title, @Nullable String currentUrl,
                              boolean refreshAfterSwap, boolean forceReregister, boolean activate) {
        synchronized (proxyLock) {
            return proxyFeedLocked(feedId, title, currentUrl, refreshAfterSwap, forceReregister, activate);
        }
    }

    private boolean proxyFeedLocked(long feedId, @Nullable String title, @Nullable String currentUrl,
                                    boolean refreshAfterSwap, boolean forceReregister, boolean activate) {
        if (feedId <= 0 || TextUtils.isEmpty(currentUrl) || currentUrl.startsWith(Feed.PREFIX_LOCAL_FOLDER)) {
            return true;
        }
        if (!AdmarkPreferences.isFeedIncluded(feedId)) {
            AdmarkPreferences.removePendingFeedId(feedId);
            return true;
        }
        String original = AdmarkPreferences.getOriginalFeedUrl(feedId);
        if (TextUtils.isEmpty(original)) {
            original = currentUrl;
        }
        String existingProxy = AdmarkPreferences.getProxiedFeedUrl(feedId);
        boolean alreadyProxied = !TextUtils.isEmpty(existingProxy) && existingProxy.equals(currentUrl);
        if (!forceReregister && alreadyProxied) {
            AdmarkPreferences.removePendingFeedId(feedId);
            return true;
        }
        List<AdmarkProxyDedupe.FeedOwnership> ownership = collectFeedOwnership();
        if (AdmarkProxyDedupe.anotherFeedOwnsUrl(feedId, original, ownership)) {
            Log.w(TAG, "skip proxy: another feed already owns original URL");
            AdmarkPreferences.removePendingFeedId(feedId);
            return true;
        }
        try {
            long since = AdmarkPreferences.getFeedIncludeSinceMillis(feedId);
            // Re-registering an already proxied feed (multi-user reconcile) must not
            // re-activate a membership this account paused on the server.
            Boolean requestedActive = activate ? Boolean.TRUE : null;
            AdmarkSubscriptionResult result = client.registerSubscription(
                    original, title, requestedActive, since);
            if (!result.hasProxiedFeedUrl()) {
                AdmarkPreferences.addPendingFeedId(feedId);
                AdmarkPreferences.setProxyStatus(AdmarkPreferences.STATUS_ERROR,
                        "admark returned no proxied feed URL");
                if (appContext != null) {
                    AdmarkProxyWorker.enqueueRetry(appContext);
                }
                return false;
            }
            String proxied = result.getProxiedFeedUrl();
            if (!TextUtils.isEmpty(result.getOriginalFeedUrl())) {
                original = result.getOriginalFeedUrl();
            }
            if (AdmarkProxyDedupe.anotherFeedOwnsUrl(feedId, original, ownership)
                    || AdmarkProxyDedupe.anotherFeedOwnsUrl(feedId, proxied, ownership)) {
                Log.w(TAG, "skip proxy: another feed already owns original or proxy URL");
                AdmarkPreferences.removePendingFeedId(feedId);
                return true;
            }
            AdmarkPreferences.putOriginalFeedUrl(feedId, original);
            AdmarkPreferences.putProxiedFeedUrl(feedId, proxied);
            if (!TextUtils.isEmpty(result.getPodcastId())) {
                AdmarkPreferences.putPodcastId(feedId, result.getPodcastId());
            }
            applyProxiedDownloadUrl(feedId, currentUrl, proxied, refreshAfterSwap);
            AdmarkPreferences.removePendingFeedId(feedId);
            if (!AdmarkPreferences.hasPendingProxies()) {
                AdmarkPreferences.setProxyStatus(AdmarkPreferences.STATUS_OK, "Feeds routed via admark");
            }
            return true;
        } catch (Exception e) {
            Log.w(TAG, "proxyFeed failed: " + e.getMessage());
            if (forceReregister) {
                // Keep the current feed during a transient failure unless it
                // belongs to a different account. The next reconcile retries.
                String previous = AdmarkPreferences.getReconciledAccount();
                String current = currentAccountKey();
                if (AdmarkPreferences.isProxied(feedId)
                        && (current == null || (previous != null && !previous.equals(current)))) {
                    revertToOriginal(feedId, currentUrl, false);
                }
                lastReconcileError = e instanceof AdmarkHttpException
                        ? ((AdmarkHttpException) e).getDetails()
                        : e.getClass().getSimpleName() + ": " + e.getMessage();
                AdmarkPreferences.setProxyStatus(AdmarkPreferences.STATUS_ERROR,
                        "Could not route feed via admark: " + lastReconcileError);
                if (AdmarkHttpException.isAuthProblem(e)) {
                    AdmarkAuthPrompt.consider(e, null);
                }
                return false;
            }
            AdmarkPreferences.addPendingFeedId(feedId);
            AdmarkPreferences.setProxyStatus(AdmarkPreferences.STATUS_ERROR,
                    "admark unreachable; will retry");
            if (appContext != null) {
                AdmarkProxyWorker.enqueueRetry(appContext);
            }
            if (AdmarkPreferences.isProxied(feedId) && !original.equals(currentUrl)) {
                revertToOriginal(feedId, currentUrl, false);
            }
            return false;
        }
    }

    @NonNull
    private List<AdmarkProxyDedupe.FeedOwnership> collectFeedOwnership() {
        List<AdmarkProxyDedupe.FeedOwnership> ownership = new ArrayList<>();
        for (Feed feed : DBReader.getFeedList()) {
            if (feed == null || feed.isLocalFeed()) {
                continue;
            }
            ownership.add(new AdmarkProxyDedupe.FeedOwnership(
                    feed.getId(),
                    feed.getDownloadUrl(),
                    AdmarkPreferences.getOriginalFeedUrl(feed.getId()),
                    AdmarkPreferences.getProxiedFeedUrl(feed.getId())));
        }
        return ownership;
    }

    private void applyProxiedDownloadUrl(long feedId, @Nullable String currentUrl,
                                         @NonNull String proxied, boolean refreshAfterSwap) throws Exception {
        if (TextUtils.isEmpty(currentUrl) || proxied.equals(currentUrl)) {
            return;
        }
        DBWriter.updateFeedDownloadURL(currentUrl, proxied).get();
        if (refreshAfterSwap && appContext != null && FeedUpdateManager.getInstance() != null) {
            Feed refreshed = DBReader.getFeed(feedId, false, 0, 0);
            if (refreshed != null) {
                refreshed.setDownloadUrl(proxied);
                FeedUpdateManager.getInstance().runOnce(appContext, refreshed);
            }
        }
    }

    private void revertToOriginal(long feedId, @Nullable String currentUrl, boolean scheduleRetry) {
        String original = AdmarkPreferences.getOriginalFeedUrl(feedId);
        if (TextUtils.isEmpty(original)) {
            return;
        }
        try {
            if (!TextUtils.isEmpty(currentUrl) && !original.equals(currentUrl)) {
                DBWriter.updateFeedDownloadURL(currentUrl, original).get();
            }
            AdmarkPreferences.clearProxiedFeedUrl(feedId);
            AdmarkPreferences.addPendingFeedId(feedId);
            AdmarkPreferences.setProxyStatus(AdmarkPreferences.STATUS_PENDING,
                    "Reverted to original URL; retrying admark");
            if (scheduleRetry && appContext != null) {
                AdmarkProxyWorker.enqueueRetry(appContext);
            }
        } catch (Exception e) {
            Log.w(TAG, "revertToOriginal failed: " + e.getMessage());
        }
    }

    private AdmarkEpisodeMarks ensureMarksInternal(FeedItem item, boolean enqueueIfMissing, boolean poll)
            throws Exception {
        String key = cacheKey(item);
        AdmarkEpisodeMarks cached = cache.get(key);
        if (cached != null && cached.hasSkippableRanges()) {
            persistScan(key, cached);
            return cached;
        }

        AdmarkEpisodeMarks marks = client.fetchMarks(item);
        if (marks.getStatus() == AdmarkEpisodeMarks.Status.MISSING
                || marks.getStatus() == AdmarkEpisodeMarks.Status.UNKNOWN) {
            if (enqueueIfMissing && AdmarkPreferences.isAutoEnqueueEnabled()) {
                marks = client.enqueueAnalyze(item);
                if (marks.getStatus() == AdmarkEpisodeMarks.Status.READY
                        && !marks.hasSkippableRanges()) {
                    AdmarkEpisodeMarks refreshed = client.fetchMarks(item);
                    if (refreshed.getStatus() == AdmarkEpisodeMarks.Status.READY
                            && refreshed.hasSkippableRanges()) {
                        marks = refreshed;
                    }
                }
            }
        }

        if (poll && marks.getStatus() == AdmarkEpisodeMarks.Status.PENDING) {
            String jobId = marks.getJobId();
            for (int attempt = 0; attempt < MAX_POLL_ATTEMPTS; attempt++) {
                Thread.sleep(POLL_DELAY_MS);
                if (!TextUtils.isEmpty(jobId)) {
                    marks = client.fetchJob(jobId);
                } else {
                    marks = client.fetchMarks(item);
                }
                if (!TextUtils.isEmpty(marks.getJobId())) {
                    jobId = marks.getJobId();
                }
                if (marks.getStatus() != AdmarkEpisodeMarks.Status.PENDING) {
                    break;
                }
            }
        }

        cache.put(key, marks);
        persistScan(key, marks);
        return marks;
    }

    /** Attaches (and persists) the server's failure report to a FAILED summary. */
    @Nullable
    private static AdmarkScanSummary withServerError(@NonNull FeedItem item, @NonNull String key,
                                                     @Nullable AdmarkScanSummary summary,
                                                     @NonNull AdmarkEpisodeMarks marks) {
        if (summary == null || summary.getStatus() != AdmarkScanSummary.Status.FAILED) {
            return summary;
        }
        String[] failure = describeServerFailure(item, marks);
        if (failure == null) {
            return summary;
        }
        Log.e(TAG, failure[1]);
        storeError(key, failure[0], failure[1]);
        return summary.withError(failure[0], failure[1]);
    }

    private static void persistScan(@NonNull String key, @Nullable AdmarkEpisodeMarks marks) {
        if (marks != null && marks.getStatus() != AdmarkEpisodeMarks.Status.FAILED
                && marks.getStatus() != AdmarkEpisodeMarks.Status.UNKNOWN) {
            AdmarkPreferences.putScanError(key, null);
        }
        if (marks != null) {
            // Some analyze responses omit the transcript engine or reuse flag.
            AdmarkScanSummary previous = AdmarkScanSummary.parse(AdmarkPreferences.getScanSummary(key));
            if (previous != null && previous.getStatus() != AdmarkScanSummary.Status.FAILED) {
                String engine = marks.getTranscriptEngine();
                boolean deduped = marks.isDeduped();
                if (engine == null) {
                    engine = previous.getTranscriptEngine();
                }
                if (!deduped && previous.isDeduped()
                        && previous.getStatus() == AdmarkScanSummary.Status.PENDING) {
                    deduped = true;
                }
                marks.withAnalysisInfo(engine, marks.getTranscriptModel(), deduped, marks.isCached());
            }
        }
        String encoded = AdmarkScanSummary.encode(marks);
        if (encoded != null) {
            AdmarkPreferences.putScanSummary(key, encoded);
            AdmarkKeyLru.Result result = AdmarkKeyLru.push(
                    AdmarkPreferences.getScanOrder(), key, SCAN_SUMMARY_MAX_ENTRIES);
            AdmarkPreferences.putScanOrder(result.order);
            for (String evicted : result.evicted) {
                AdmarkPreferences.removeScanSummary(evicted);
            }
        } else if (marks != null && (marks.getStatus() == AdmarkEpisodeMarks.Status.MISSING
                || marks.getStatus() == AdmarkEpisodeMarks.Status.UNKNOWN)) {
            AdmarkPreferences.removeScanSummary(key);
        }
    }

    /** Existing skip markers / lookups work for any non-local episode. */
    private static boolean canLookup(@Nullable FeedItem item) {
        if (item == null || item.getMedia() == null || !AdmarkPreferences.isEnabled()) {
            return false;
        }
        return item.getFeed() == null || !item.getFeed().isLocalFeed();
    }

    /** New analysis is auto-queued only after the podcast is enabled, for later episodes. */
    static boolean canAutoAnalyze(@Nullable FeedItem item) {
        if (!canLookup(item)) {
            return false;
        }
        return AdmarkIncludePolicy.isEligibleForAutoAnalyze(
                AdmarkPreferences.isFeedIncluded(item.getFeedId()),
                AdmarkPreferences.getFeedIncludeSinceMillis(item.getFeedId()),
                item.getPubDate());
    }

    private static boolean canTrack(@Nullable FeedItem item) {
        return canLookup(item);
    }

    private static void dispatch(@Nullable AdmarkScanSummary.Listener listener,
                                 @Nullable AdmarkScanSummary summary) {
        if (listener != null) {
            listener.onScan(summary);
        }
    }

    static boolean audioShaMatches(@NonNull FeedItem item, @NonNull AdmarkEpisodeMarks marks) {
        String expected = marks.getAudioSha256();
        if (TextUtils.isEmpty(expected)) {
            return false;
        }
        FeedMedia media = item.getMedia();
        if (media != null && media.isDownloaded() && !TextUtils.isEmpty(media.getLocalFileUrl())) {
            String actual = memoizedAudioSha(item);
            return AdmarkSha256.matches(expected, actual);
        }
        return false;
    }

    /**
     * Verifies streamed audio: a minimal ranged request to the canonical audio
     * URL must report the expected hash via X-Admark-Audio-SHA256. A 302
     * "pending" response carries no hash and fails verification, per contract.
     */
    private boolean isStreamVerifiedFresh(long itemId) {
        Long verifiedAt = streamVerifiedAt.get(itemId);
        return verifiedAt != null && SystemClock.elapsedRealtime() - verifiedAt < STREAM_VERIFY_TTL_MS;
    }

    private boolean streamingAudioVerified(@NonNull FeedItem item, @NonNull AdmarkEpisodeMarks marks) {
        if (isStreamVerifiedFresh(item.getId())) {
            return true;
        }
        try {
            boolean verified = client.verifyStreamSha(getCanonicalAudioUrl(item), marks.getAudioSha256());
            if (verified) {
                streamVerifiedAt.put(item.getId(), SystemClock.elapsedRealtime());
            }
            return verified;
        } catch (Exception e) {
            Log.d(TAG, "stream sha verify failed: " + e.getMessage());
            return false;
        }
    }

    private boolean audioVerified(@NonNull FeedItem item, @NonNull AdmarkEpisodeMarks marks) {
        FeedMedia media = item.getMedia();
        if (media != null && media.isDownloaded()) {
            return audioShaMatches(item, marks);
        }
        return streamingAudioVerified(item, marks);
    }

    /** Hashes the downloaded file at most once per path|size|mtime signature. */
    @Nullable
    private static String memoizedAudioSha(@NonNull FeedItem item) {
        String signature = audioSignature(item);
        if (signature == null) {
            return null;
        }
        String cached = AdmarkPreferences.getCachedAudioSha(signature);
        if (!TextUtils.isEmpty(cached)) {
            return cached;
        }
        FeedMedia media = item.getMedia();
        String hex = AdmarkSha256.hexOfFile(media.getLocalFileUrl());
        if (!TextUtils.isEmpty(hex)) {
            AdmarkPreferences.putCachedAudioSha(signature, hex);
        }
        return hex;
    }

    private static String shaKey(@NonNull FeedItem item) {
        if (!TextUtils.isEmpty(item.getItemIdentifier())) {
            return item.getItemIdentifier();
        }
        return "item-" + item.getId();
    }

    private static String cacheKey(FeedItem item) {
        if (!TextUtils.isEmpty(item.getItemIdentifier())) {
            return item.getItemIdentifier();
        }
        if (item.getMedia() != null && item.getMedia().getDownloadUrl() != null) {
            return item.getMedia().getDownloadUrl();
        }
        return "item-" + item.getId();
    }

    @Nullable
    public AdmarkSubscriptionResult fetchSubscription(long feedId) throws IOException {
        String podcastId = AdmarkPreferences.getPodcastId(feedId);
        if (TextUtils.isEmpty(podcastId)) {
            return refreshMembershipForFeed(feedId);
        }
        AdmarkSubscriptionResult result = client.fetchSubscription(podcastId);
        if (result == null) {
            // 404: the stored membership id belongs to another account (or was
            // deleted). Re-register so this account gets its own membership.
            return refreshMembershipForFeed(feedId);
        }
        return result;
    }

    /**
     * Registers the feed for the signed-in account and stores that account's
     * membership id and proxied feed URL. Returns the membership, or null.
     */
    @Nullable
    private AdmarkSubscriptionResult refreshMembershipForFeed(long feedId) throws IOException {
        Feed feed = DBReader.getFeed(feedId, false, 0, 0);
        if (feed == null || feed.isLocalFeed() || !AdmarkPreferences.isFeedIncluded(feedId)) {
            return null;
        }
        if (!proxyFeed(feedId, feed.getTitle(), feed.getDownloadUrl(), false, true)) {
            return null;
        }
        String podcastId = AdmarkPreferences.getPodcastId(feedId);
        if (TextUtils.isEmpty(podcastId)) {
            return null;
        }
        return client.fetchSubscription(podcastId);
    }

    @NonNull
    public AdmarkSubscriptionResult setAdMode(long feedId, @NonNull String adMode) throws IOException, JSONException {
        String podcastId = AdmarkPreferences.getPodcastId(feedId);
        if (TextUtils.isEmpty(podcastId)) {
            throw new IOException("Podcast is not registered with AdMark");
        }
        AdmarkSubscriptionResult result;
        try {
            result = client.patchAdMode(podcastId, adMode, 0);
        } catch (AdmarkHttpException e) {
            if (e.getStatus() != 404) {
                throw e;
            }
            // Membership id is foreign to this account or gone: get this account's id and retry.
            AdmarkSubscriptionResult refreshed = refreshMembershipForFeed(feedId);
            String freshId = refreshed == null ? null : refreshed.getPodcastId();
            if (TextUtils.isEmpty(freshId) || freshId.equals(podcastId)) {
                throw e;
            }
            result = client.patchAdMode(freshId, adMode, 0);
        }
        invalidateAllMarks();
        return result;
    }

    @NonNull
    public AdmarkSubscriptionResult resetAnalysisWindows(long feedId) throws IOException, JSONException {
        String podcastId = AdmarkPreferences.getPodcastId(feedId);
        if (TextUtils.isEmpty(podcastId)) {
            throw new IOException("Podcast is not registered with AdMark");
        }
        AdmarkSubscriptionResult result = client.resetAnalysisWindows(podcastId);
        invalidateAllMarks();
        return result;
    }

    @NonNull
    public AdmarkSubscriptionResult decideAdModeSuggestion(long feedId, @NonNull String podcastId, boolean accept)
            throws IOException, JSONException {
        AdmarkSubscriptionResult result = client.decideAdModeSuggestion(podcastId, accept);
        offeredSuggestions.remove(podcastId);
        invalidateAllMarks();
        return result;
    }

    public void maybeOfferSuggestion(@Nullable Feed feed) {
        if (feed == null) {
            return;
        }
        try {
            AdmarkSubscriptionResult result = fetchSubscription(feed.getId());
            postSuggestionIfNeeded(feed.getId(), feed.getTitle(), result);
        } catch (IOException e) {
            Log.d(TAG, "Could not load AdMark suggestion");
        }
    }

    public void postSuggestionIfNeeded(long feedId, @Nullable String title,
                                       @Nullable AdmarkSubscriptionResult result) {
        if (result == null || !result.hasSuggestion() || TextUtils.isEmpty(result.getPodcastId())) {
            return;
        }
        String podcastId = result.getPodcastId();
        if (!offeredSuggestions.add(podcastId)) {
            return;
        }
        EventBus.getDefault().post(new AdmarkSuggestionEvent(
                feedId, podcastId, title, result.getSuggestion()));
    }

}
