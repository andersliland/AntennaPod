package de.danoeh.antennapod.net.admark;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
public class AdmarkColdStartTest {
    private static final String HOST = "admark.liland.xyz";

    @Test
    public void bootingPageAndGatewayErrorsAreWaking() {
        assertEquals(AdmarkColdStart.Verdict.WAKING, AdmarkColdStart.classify(200, "text/html; charset=utf-8",
                "2", HOST, HOST, "<!doctype html><html><body>Starting admark…</body></html>"));
        assertEquals(AdmarkColdStart.Verdict.WAKING,
                AdmarkColdStart.classify(503, "application/json", null, HOST, HOST, "{}"));
        assertEquals(AdmarkColdStart.Verdict.WAKING,
                AdmarkColdStart.classify(502, "text/plain", null, HOST, HOST, "upstream unavailable"));
        assertEquals(AdmarkColdStart.Verdict.WAKING,
                AdmarkColdStart.classify(504, null, null, HOST, HOST, null));
    }

    @Test
    public void jsonAndAuthRedirects() {
        assertEquals(AdmarkColdStart.Verdict.OK, AdmarkColdStart.classify(200, "application/json", null,
                HOST, HOST, "{\"status\":\"succeeded\"}"));
        assertEquals(AdmarkColdStart.Verdict.OK, AdmarkColdStart.classify(500, "application/json", null,
                HOST, HOST, "{\"error\":{\"code\":\"internal_error\"}}"));
        assertEquals(AdmarkColdStart.Verdict.AUTH_REDIRECT, AdmarkColdStart.classify(200, "text/html", null,
                "auth.liland.xyz", HOST, "<html>Sign in</html>"));
        assertEquals(AdmarkColdStart.Verdict.UNEXPECTED, AdmarkColdStart.classify(200, "text/html", null,
                HOST, HOST, "<html><body>hello</body></html>"));
    }

    @Test
    public void backoffGrowsAndCaps() {
        assertEquals(2000L, AdmarkColdStart.backoffMs(0));
        assertEquals(4000L, AdmarkColdStart.backoffMs(1));
        assertEquals(8000L, AdmarkColdStart.backoffMs(2));
        assertEquals(15000L, AdmarkColdStart.backoffMs(3));
        assertEquals(15000L, AdmarkColdStart.backoffMs(20));
    }

    @Test
    public void detailedExceptionReport() {
        AdmarkHttpException e = new AdmarkHttpException.Builder(AdmarkHttpException.Kind.HTTP, "POST",
                "https://admark.liland.xyz/api/analyze")
                .status(500).requestId("ap-123456789").serverCode("workflow_submit_failed")
                .serverMessage("Failed to start analysis: ApiException: boom")
                .contentType("application/json").body("{\"error\":{}}").serverVersion("88cfed7bd214")
                .durationMs(321).attempts(2).build(new java.io.IOException("inner"));
        String details = e.getDetails();
        assertTrue(details, details.contains("HTTP status: 500"));
        assertTrue(details, details.contains("POST https://admark.liland.xyz/api/analyze"));
        assertTrue(details, details.contains("ap-123456789"));
        assertTrue(details, details.contains("workflow_submit_failed"));
        assertTrue(details, details.contains("java.io.IOException: inner"));
        assertTrue(details, details.contains("321 ms over 2 attempts"));
        assertEquals("HTTP 500 workflow_submit_failed", e.getShortReason());
        assertTrue(e.getMessage(), e.getMessage().contains("/api/analyze → HTTP 500 [workflow_submit_failed]"));
    }

    @Test
    public void parserKeepsServerFailureFields() throws Exception {
        AdmarkEpisodeMarks marks = AdmarkResponseParser.parse("{\"status\":\"failed\",\"job_id\":\"j1\","
                + "\"error\":\"Workflow orphaned\",\"error_code\":\"orphaned_by_restart\","
                + "\"error_description\":\"API restarted\",\"error_detail\":{\"workflow\":\"w-1\"},"
                + "\"progress\":{\"stage\":\"failed\"}}");
        assertEquals(AdmarkEpisodeMarks.Status.FAILED, marks.getStatus());
        assertEquals("orphaned_by_restart", marks.getErrorCode());
        assertEquals("Workflow orphaned — API restarted", marks.getErrorMessage());
        assertTrue(marks.getErrorDetail().contains("w-1"));
        AdmarkEpisodeMarks ok = AdmarkResponseParser.parse("{\"status\":\"succeeded\",\"segments\":[]}");
        assertNull(ok.getErrorCode());
    }

    @Test
    public void startingAndFailedSummaries() {
        AdmarkScanSummary starting = AdmarkScanSummary.starting(12000);
        assertTrue(starting.isStarting());
        assertEquals(12000, starting.getStartingElapsedMs());
        AdmarkScanSummary failed = AdmarkScanSummary.failed("Submit failed: HTTP 500", "details");
        assertEquals(AdmarkScanSummary.Status.FAILED, failed.getStatus());
        assertEquals("details", failed.withAudioReady(false).getErrorDetails());
    }
}
