package de.danoeh.antennapod.net.admark;

/**
 * Decides when a proxied feed may fall back to its original URL. Feed
 * refreshes fail for many transient reasons (airplane mode, captive portal,
 * server blip); reverting on the first failure makes the feed URL flap and
 * spam re-subscriptions. Require several consecutive failures instead.
 * Host-resolution and certificate failures are not transient in the same way
 * (for example when admark.liland.xyz is no longer in public DNS), so those
 * revert immediately.
 */
public final class AdmarkRevertPolicy {

    public static final int CONSECUTIVE_FAILURES_TO_REVERT = 3;

    private AdmarkRevertPolicy() {
    }

    public static boolean shouldRevert(int consecutiveFailures) {
        return shouldRevert(consecutiveFailures, false);
    }

    public static boolean shouldRevert(int consecutiveFailures, boolean hostUnreachable) {
        return hostUnreachable || consecutiveFailures >= CONSECUTIVE_FAILURES_TO_REVERT;
    }
}
