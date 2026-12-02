package de.danoeh.antennapod.net.telemetry;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
public class TelemetryPayloadsTest {
    private static final String CONFIG = "{\"observability\":{\"faroUrl\":\"https://faro.example/collect\","
            + "\"faroApiKey\":\"k\",\"sentryDsnAntennapod\":\"https://abc@glitch.example/7\"}}";

    @Test
    public void sanitizeRemovesUrlsEmailsAndHosts() {
        String clean = TelemetryPayloads.sanitize("failed https://feeds.example.com/a?token=1 for me@mail.org on "
                + "host feeds.example.com");
        assertFalse(clean.contains("example"));
        assertFalse(clean.contains("token"));
        assertTrue(clean.contains("<url>"));
    }

    @Test
    public void sanitizeTruncates() {
        assertEquals(300, TelemetryPayloads.sanitize("a".repeat(1000)).length());
    }

    @Test
    public void faroPayloadContainsExceptionAndMeta() throws Exception {
        Exception error = new IllegalStateException("boom https://x.example/y");
        JSONObject payload = TelemetryPayloads.faro("1.2.3", "sess", 34, "crash", error, 0L);
        assertEquals("antennapod", payload.getJSONObject("meta").getJSONObject("app").getString("name"));
        assertEquals("1.2.3", payload.getJSONObject("meta").getJSONObject("app").getString("version"));
        JSONObject exception = payload.getJSONArray("exceptions").getJSONObject(0);
        assertEquals("IllegalStateException", exception.getString("type"));
        assertEquals("boom <url>", exception.getString("value"));
        assertTrue(exception.getJSONObject("stacktrace").getJSONArray("frames").length() > 0);
    }

    @Test
    public void faroEventPayload() throws Exception {
        JSONObject payload = TelemetryPayloads.faroEvent("1.2.3", "sess", 34, "app_start", null, 0L);
        assertEquals("app_start", payload.getJSONArray("events").getJSONObject(0).getString("name"));
    }

    @Test
    public void sentryPayloadHasReleaseAndException() throws Exception {
        JSONObject payload = TelemetryPayloads.sentry("1.2.3", "crash", new RuntimeException("x"), 0L);
        assertEquals("antennapod@1.2.3", payload.getString("release"));
        assertEquals(32, payload.getString("event_id").length());
        assertEquals("RuntimeException", payload.getJSONObject("exception").getJSONArray("values")
                .getJSONObject(0).getString("type"));
    }

    @Test
    public void configParsesDsnAndFaro() {
        TelemetryConfig config = TelemetryConfig.parse(CONFIG);
        assertNotNull(config);
        assertTrue(config.hasFaro());
        assertEquals("https://glitch.example/api/7/store/", config.sentryStoreUrl());
        assertEquals("abc", config.sentryKey());
    }

    @Test
    public void configHandlesMissingBlock() {
        assertNull(TelemetryConfig.parse("{}"));
        assertNull(TelemetryConfig.parse("nope"));
        assertNull(TelemetryConfig.parse(null));
    }
}
