package de.danoeh.antennapod.net.sync.service;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
public class AdmarkSyncUrlsTest {
    private static final String ORIGINAL =
            "https://feeds.nrk.no/podcasts/history102/rss";
    private static final String PROXY =
            "https://admark.liland.xyz/feeds/abc/rss?token=secret";

    @Test
    public void matchUrlsIncludeDownloadOriginalAndProxy() {
        List<String> urls = new ArrayList<>();
        AdmarkSyncUrls.collectMatchUrls(urls, PROXY, ORIGINAL, PROXY);

        assertTrue(AdmarkSyncUrls.matchesLocal(urls, ORIGINAL));
        assertTrue(AdmarkSyncUrls.matchesLocal(urls, PROXY));
        assertFalse(AdmarkSyncUrls.matchesLocal(urls, "https://example.com/other.xml"));
    }

    @Test
    public void matchUrlsDeduplicateIdenticalEntries() {
        List<String> urls = new ArrayList<>();
        AdmarkSyncUrls.collectMatchUrls(urls, ORIGINAL, ORIGINAL, null);

        assertEquals(1, urls.size());
        assertEquals(ORIGINAL, urls.get(0));
    }

    @Test
    public void uploadUrlPrefersOriginalOverProxyDownloadUrl() {
        assertEquals(ORIGINAL, AdmarkSyncUrls.uploadUrl(PROXY, ORIGINAL));
        assertEquals(ORIGINAL, AdmarkSyncUrls.uploadUrl(ORIGINAL, null));
        assertEquals("", AdmarkSyncUrls.uploadUrl(null, null));
    }

    @Test
    public void rewriteQueuedProxyUrlToOriginal() {
        assertEquals(ORIGINAL, AdmarkSyncUrls.rewriteQueuedUrl(PROXY, ORIGINAL));
        assertEquals(ORIGINAL, AdmarkSyncUrls.rewriteQueuedUrl(ORIGINAL, null));
        assertEquals(PROXY, AdmarkSyncUrls.rewriteQueuedUrl(PROXY, null));
    }

    @Test
    public void mapToUploadUrlsPreservesOrder() {
        List<String> mapped = new ArrayList<>();
        for (String url : Arrays.asList(PROXY, ORIGINAL, "https://example.com/a.xml")) {
            mapped.add(AdmarkSyncUrls.rewriteQueuedUrl(url,
                    PROXY.equals(url) ? ORIGINAL : null));
        }
        assertEquals(Arrays.asList(ORIGINAL, ORIGINAL, "https://example.com/a.xml"), mapped);
    }
}
