package de.danoeh.antennapod.net.admark;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
public class AdmarkProxyDedupeTest {
    private static final String ORIGINAL =
            "https://feeds.nrk.no/podcasts/history102/rss";
    private static final String PROXY =
            "https://admark.liland.xyz/feeds/abc/rss?token=secret";
    private static final String OTHER =
            "https://example.com/other.xml";

    private final List<AdmarkProxyDedupe.FeedOwnership> existing = Arrays.asList(
            new AdmarkProxyDedupe.FeedOwnership(1L, PROXY, ORIGINAL, PROXY),
            new AdmarkProxyDedupe.FeedOwnership(2L, OTHER, null, null));

    @Test
    public void sameFeedDoesNotConflictWithItself() {
        assertFalse(AdmarkProxyDedupe.anotherFeedOwnsUrl(1L, ORIGINAL, existing));
        assertFalse(AdmarkProxyDedupe.anotherFeedOwnsUrl(1L, PROXY, existing));
    }

    @Test
    public void duplicateOriginalIsDetected() {
        assertTrue(AdmarkProxyDedupe.anotherFeedOwnsUrl(99L, ORIGINAL, existing));
    }

    @Test
    public void duplicateProxyIsDetected() {
        assertTrue(AdmarkProxyDedupe.anotherFeedOwnsUrl(99L, PROXY, existing));
    }

    @Test
    public void unrelatedUrlIsAllowed() {
        assertFalse(AdmarkProxyDedupe.anotherFeedOwnsUrl(99L,
                "https://example.com/fresh.xml", existing));
    }

    @Test
    public void emptyOwnershipAllowsAnyUrl() {
        assertFalse(AdmarkProxyDedupe.anotherFeedOwnsUrl(1L, ORIGINAL, Collections.emptyList()));
    }

    @Test
    public void nullOrEmptyUrlNeverConflicts() {
        assertFalse(AdmarkProxyDedupe.anotherFeedOwnsUrl(99L, null, existing));
        assertFalse(AdmarkProxyDedupe.anotherFeedOwnsUrl(99L, "", existing));
    }
}
