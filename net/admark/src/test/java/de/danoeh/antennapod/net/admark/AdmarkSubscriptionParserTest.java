package de.danoeh.antennapod.net.admark;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
public class AdmarkSubscriptionParserTest {
    @Test
    public void parseSubscriptionContract() throws Exception {
        String json = "{"
                + "\"id\":\"a1b2c3d4\","
                + "\"feed_url\":\"https://feeds.megaphone.fm/history102\","
                + "\"podcast_title\":null,"
                + "\"active\":true,"
                + "\"priority\":\"hot_new\","
                + "\"access_token\":\"tok-xyz\","
                + "\"proxied_feed_url\":\"https://admark.liland.xyz/feeds/a1b2c3d4.xml?token=tok-xyz\","
                + "\"last_checked\":null,"
                + "\"last_episode_guid\":null,"
                + "\"created_at\":\"2026-10-13T00:00:00Z\""
                + "}";
        AdmarkSubscriptionResult result = AdmarkResponseParser.parseSubscription(json);
        assertEquals("a1b2c3d4", result.getId());
        assertEquals("https://admark.liland.xyz/feeds/a1b2c3d4.xml?token=tok-xyz", result.getProxiedFeedUrl());
        assertEquals("https://feeds.megaphone.fm/history102", result.getFeedUrl());
        assertEquals("tok-xyz", result.getAccessToken());
        assertTrue(result.hasProxiedFeedUrl());
    }

    @Test
    public void parseSubscriptionEmpty() throws Exception {
        AdmarkSubscriptionResult result = AdmarkResponseParser.parseSubscription("");
        assertFalse(result.hasProxiedFeedUrl());
        assertEquals("full", result.getAdMode());
        assertFalse(result.hasSuggestion());
    }

    @Test
    public void parseEdgesModeAndSuggestion() throws Exception {
        String json = "{"
                + "\"id\":\"a1b2c3d4\","
                + "\"feed_url\":\"https://feeds.megaphone.fm/history102\","
                + "\"ad_mode\":\"edges\","
                + "\"edge_window_seconds\":720,"
                + "\"access_token\":\"tok-xyz\","
                + "\"proxied_feed_url\":\"https://admark.liland.xyz/feeds/a1b2c3d4.xml?token=tok-xyz\","
                + "\"suggestion\":{"
                + "\"ad_mode\":\"full\","
                + "\"edge_window_seconds\":600,"
                + "\"confidence\":0.85,"
                + "\"reason\":\"A mid-roll ad was found outside the start and end windows\","
                + "\"sample_size\":8"
                + "}"
                + "}";
        AdmarkSubscriptionResult result = AdmarkResponseParser.parseSubscription(json);
        assertTrue(result.isEdgesMode());
        assertEquals(720, result.getEdgeWindowSeconds());
        assertTrue(result.hasSuggestion());
        AdmarkAdModeSuggestion suggestion = result.getSuggestion();
        assertNotNull(suggestion);
        assertTrue(suggestion.isFull());
        assertEquals(0.85, suggestion.getConfidence(), 0.0001);
        assertEquals(8, suggestion.getSampleSize());
        assertEquals("A mid-roll ad was found outside the start and end windows", suggestion.getReason());
    }

    @Test
    public void parseLegacySubscriptionDefaultsToFull() throws Exception {
        String json = "{"
                + "\"id\":\"a1b2c3d4\","
                + "\"feed_url\":\"https://feeds.megaphone.fm/history102\""
                + "}";
        AdmarkSubscriptionResult result = AdmarkResponseParser.parseSubscription(json);
        assertEquals("full", result.getAdMode());
        assertEquals(600, result.getEdgeWindowSeconds());
        assertNull(result.getSuggestion());
        assertFalse(result.isEdgesMode());
    }

    @Test
    public void parseWindowsModeAndSuggestion() throws Exception {
        String json = "{"
                + "\"id\":\"a1b2c3d4\","
                + "\"feed_url\":\"https://feeds.megaphone.fm/history102\","
                + "\"ad_mode\":\"full\","
                + "\"analysis_windows_source\":\"learned\","
                + "\"analysis_windows\":["
                + "{\"anchor\":\"start\",\"center\":0,\"half_width_seconds\":600,\"label\":\"pre-roll\",\"enabled\":true},"
                + "{\"anchor\":\"fraction\",\"center\":0.33,\"half_width_seconds\":90,\"label\":\"mid-roll ~33%\",\"enabled\":true},"
                + "{\"anchor\":\"end\",\"center\":0,\"half_width_seconds\":600,\"label\":\"post-roll\",\"enabled\":true}"
                + "],"
                + "\"suggestion\":{"
                + "\"ad_mode\":\"windows\","
                + "\"edge_window_seconds\":600,"
                + "\"confidence\":0.85,"
                + "\"reason\":\"The last 8 full analyses show 1 stable mid-episode ad position\","
                + "\"sample_size\":8,"
                + "\"windows\":["
                + "{\"anchor\":\"start\",\"center\":0,\"half_width_seconds\":600,\"label\":\"pre-roll\"},"
                + "{\"anchor\":\"fraction\",\"center\":0.33,\"half_width_seconds\":90,\"label\":\"mid-roll ~33%\"},"
                + "{\"anchor\":\"end\",\"center\":0,\"half_width_seconds\":600,\"label\":\"post-roll\"}"
                + "]"
                + "}"
                + "}";
        AdmarkSubscriptionResult result = AdmarkResponseParser.parseSubscription(json);
        assertEquals("full", result.getAdMode());
        assertFalse(result.isEdgesMode());
        assertFalse(result.isWindowsMode());
        assertEquals("learned", result.getAnalysisWindowsSource());
        assertEquals(3, result.getAnalysisWindows().size());
        assertEquals("mid-roll ~33%", result.getAnalysisWindows().get(1).getLabel());
        assertTrue(result.hasSuggestion());
        AdmarkAdModeSuggestion suggestion = result.getSuggestion();
        assertNotNull(suggestion);
        assertTrue(suggestion.isWindows());
        assertEquals(0.85, suggestion.getConfidence(), 0.0001);
        assertEquals(3, suggestion.getWindows().size());
        assertTrue(suggestion.describeWindows().contains("mid-roll ~33%"));
    }
}
