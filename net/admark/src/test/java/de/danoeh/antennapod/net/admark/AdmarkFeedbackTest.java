package de.danoeh.antennapod.net.admark;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

@RunWith(RobolectricTestRunner.class)
public class AdmarkFeedbackTest {
    @Test
    public void buildFeedbackPayloadIncludesFieldsAndClampsNegativePosition() throws Exception {
        assertEquals("/api/feedback", AdmarkApiPaths.FEEDBACK_PATH);

        JSONObject payload = AdmarkClient.buildFeedbackPayload(
                AdmarkApiPaths.ACTION_NOT_AN_AD,
                "guid-123",
                "https://example.com/feed.xml",
                -5.0,
                30.0);
        assertEquals("not_an_ad", payload.getString("action"));
        assertEquals("guid-123", payload.getString("episode_guid"));
        assertEquals("https://example.com/feed.xml", payload.getString("feed_url"));
        assertEquals(0.0, payload.getDouble("position_s"), 0.001);
        assertEquals(30.0, payload.getDouble("duration_s"), 0.001);

        JSONObject missed = AdmarkClient.buildFeedbackPayload(
                AdmarkApiPaths.ACTION_MISSED_AD,
                "guid-456",
                null,
                142.5,
                0.0);
        assertEquals("missed_ad", missed.getString("action"));
        assertFalse(missed.has("feed_url"));
        assertFalse(missed.has("duration_s"));
        assertEquals(142.5, missed.getDouble("position_s"), 0.001);
    }
}
