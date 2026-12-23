package de.danoeh.antennapod.net.admark;

import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.danoeh.antennapod.net.common.UrlChecker;

import java.util.List;

/**
 * Prevents AdMark from proxying a second local feed that already shares an
 * original or proxied URL with another subscription.
 */
final class AdmarkProxyDedupe {
    private AdmarkProxyDedupe() {
    }

    static boolean anotherFeedOwnsUrl(long feedId, @Nullable String url,
                                      @NonNull List<FeedOwnership> existing) {
        if (TextUtils.isEmpty(url)) {
            return false;
        }
        for (FeedOwnership other : existing) {
            if (other.feedId == feedId) {
                continue;
            }
            if (urlsMatch(other.downloadUrl, url)
                    || urlsMatch(other.originalUrl, url)
                    || urlsMatch(other.proxiedUrl, url)) {
                return true;
            }
        }
        return false;
    }

    private static boolean urlsMatch(@Nullable String left, @NonNull String right) {
        return !TextUtils.isEmpty(left) && UrlChecker.urlEquals(left, right);
    }

    static final class FeedOwnership {
        final long feedId;
        @Nullable
        final String downloadUrl;
        @Nullable
        final String originalUrl;
        @Nullable
        final String proxiedUrl;

        FeedOwnership(long feedId, @Nullable String downloadUrl,
                      @Nullable String originalUrl, @Nullable String proxiedUrl) {
            this.feedId = feedId;
            this.downloadUrl = downloadUrl;
            this.originalUrl = originalUrl;
            this.proxiedUrl = proxiedUrl;
        }
    }
}
