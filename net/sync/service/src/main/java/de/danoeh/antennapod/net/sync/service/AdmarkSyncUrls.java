package de.danoeh.antennapod.net.sync.service;

import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.danoeh.antennapod.model.feed.Feed;
import de.danoeh.antennapod.net.common.UrlChecker;
import de.danoeh.antennapod.storage.preferences.AdmarkPreferences;

import java.util.ArrayList;
import java.util.List;

/**
 * Maps AdMark-proxied feed URLs to the original feed URLs used by gPodder/Nextcloud
 * subscription sync. Local {@code downloadUrl} may be a tokenized AdMark proxy URL
 * while the sync server always stores the public original URL.
 */
final class AdmarkSyncUrls {
    private AdmarkSyncUrls() {
    }

    /**
     * URLs that identify an already-local subscription for incoming sync matching:
     * each feed's current download URL plus its AdMark original (and stored proxy).
     */
    @NonNull
    static List<String> matchUrls(@NonNull List<Feed> feeds) {
        List<String> urls = new ArrayList<>();
        for (Feed feed : feeds) {
            if (!isSyncable(feed)) {
                continue;
            }
            collectMatchUrls(urls,
                    feed.getDownloadUrl(),
                    AdmarkPreferences.getOriginalFeedUrl(feed.getId()),
                    AdmarkPreferences.getProxiedFeedUrl(feed.getId()));
        }
        return urls;
    }

    /**
     * Original feed URLs to upload to the sync server (never tokenized AdMark proxies).
     */
    @NonNull
    static List<String> uploadUrls(@NonNull List<Feed> feeds) {
        List<String> urls = new ArrayList<>();
        for (Feed feed : feeds) {
            if (!isSyncable(feed)) {
                continue;
            }
            String syncUrl = uploadUrl(feed.getDownloadUrl(),
                    AdmarkPreferences.getOriginalFeedUrl(feed.getId()));
            if (!TextUtils.isEmpty(syncUrl)) {
                urls.add(syncUrl);
            }
        }
        return urls;
    }

    /**
     * Rewrites queued URLs so any stored AdMark proxy URL is replaced by its original.
     */
    @NonNull
    static List<String> mapToUploadUrls(@NonNull List<String> urls) {
        List<String> mapped = new ArrayList<>(urls.size());
        for (String url : urls) {
            mapped.add(toUploadUrl(url));
        }
        return mapped;
    }

    @NonNull
    static String toUploadUrl(@Nullable String url) {
        if (TextUtils.isEmpty(url)) {
            return url == null ? "" : url;
        }
        return rewriteQueuedUrl(url, AdmarkPreferences.getOriginalUrlForProxied(url));
    }

    static boolean matchesLocal(@NonNull List<String> localMatchUrls, @Nullable String url) {
        return !TextUtils.isEmpty(url) && UrlChecker.containsUrl(localMatchUrls, url);
    }

    static void collectMatchUrls(@NonNull List<String> urls, @Nullable String downloadUrl,
                                 @Nullable String originalUrl, @Nullable String proxiedUrl) {
        addIfPresent(urls, downloadUrl);
        addIfPresent(urls, originalUrl);
        addIfPresent(urls, proxiedUrl);
    }

    @NonNull
    static String uploadUrl(@Nullable String downloadUrl, @Nullable String originalUrl) {
        if (!TextUtils.isEmpty(originalUrl)) {
            return originalUrl;
        }
        return downloadUrl == null ? "" : downloadUrl;
    }

    @NonNull
    static String rewriteQueuedUrl(@Nullable String url, @Nullable String originalForProxied) {
        if (TextUtils.isEmpty(url)) {
            return url == null ? "" : url;
        }
        return TextUtils.isEmpty(originalForProxied) ? url : originalForProxied;
    }

    private static boolean isSyncable(@Nullable Feed feed) {
        if (feed == null || feed.isLocalFeed() || feed.getState() != Feed.STATE_SUBSCRIBED) {
            return false;
        }
        String downloadUrl = feed.getDownloadUrl();
        return !TextUtils.isEmpty(downloadUrl) && !downloadUrl.startsWith(Feed.PREFIX_LOCAL_FOLDER);
    }

    private static void addIfPresent(@NonNull List<String> urls, @Nullable String url) {
        if (!TextUtils.isEmpty(url) && !urls.contains(url)) {
            urls.add(url);
        }
    }
}
