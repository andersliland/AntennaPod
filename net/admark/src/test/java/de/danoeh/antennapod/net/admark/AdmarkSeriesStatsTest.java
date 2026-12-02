package de.danoeh.antennapod.net.admark;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
public class AdmarkSeriesStatsTest {
    private static final String BODY = "{\"thresholds\":{\"min_episodes\":3},\"feeds\":["
            + "{\"feed_url\":\"https://a.example/feed/\",\"analyzed_episodes\":19,"
            + "\"analyzed_playtime_seconds\":3975.4,\"ad_seconds\":397.5,\"ad_percent\":10.0,"
            + "\"avg_ads_per_episode\":1.8,\"rank\":2,\"rated_feeds\":4,\"tier\":\"red\"},"
            + "{\"feed_url\":\"https://b.example/feed\",\"analyzed_episodes\":1,"
            + "\"analyzed_playtime_seconds\":600,\"ad_seconds\":60,\"ad_percent\":10.0,"
            + "\"avg_ads_per_episode\":1.0,\"rank\":null,\"rated_feeds\":4,\"tier\":\"grey\"}]}";

    @Test
    public void parsesRankedAndUnrankedFeedsKeyedByNormalizedUrl() throws Exception {
        Map<String, AdmarkSeriesStats> stats = AdmarkResponseParser.parseFeedStats(BODY);
        AdmarkSeriesStats a = stats.get("https://a.example/feed");
        assertEquals(19, a.getAnalyzedEpisodes());
        assertEquals(10.0, a.getAdPercent(), 0.001);
        assertEquals(Integer.valueOf(2), a.getRank());
        assertEquals(4, a.getRatedFeeds());
        assertEquals(AdmarkSeriesStats.Tier.RED, a.getTier());
        AdmarkSeriesStats b = stats.get("https://b.example/feed");
        assertNull(b.getRank());
        assertEquals(AdmarkSeriesStats.Tier.GREY, b.getTier());
        assertTrue(b.hasData());
    }

    @Test
    public void formattingAndNone() {
        assertEquals("12.4%", AdmarkSeriesStats.formatPercent(12.36));
        assertEquals("45 min", AdmarkSeriesStats.formatPlaytime(2700));
        assertEquals("1.5 h", AdmarkSeriesStats.formatPlaytime(5400));
        AdmarkSeriesStats none = AdmarkSeriesStats.none("https://x/", 4);
        assertFalse(none.hasData());
        assertEquals(AdmarkSeriesStats.Tier.GREY, none.getTier());
        assertEquals("https://x", AdmarkSeriesStats.normalizeFeedUrl("https://x//"));
    }
}
