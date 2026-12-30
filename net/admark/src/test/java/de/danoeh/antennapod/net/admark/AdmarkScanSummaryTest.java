package de.danoeh.antennapod.net.admark;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

@RunWith(RobolectricTestRunner.class)
public class AdmarkScanSummaryTest {
    @Test
    public void parseReadySummary() {
        AdmarkScanSummary summary = AdmarkScanSummary.parse("READY|2|4000");
        assertEquals(AdmarkScanSummary.Status.READY, summary.getStatus());
        assertEquals(2, summary.getSegmentCount());
        assertEquals(4000L, summary.getTotalAdMs());
        assertEquals(0xFF9E9E9E, summary.getTrafficLightColor());
        assertEquals(0xFF2E7D32, summary.withAudioReady(true).getTrafficLightColor());
    }

    @Test
    public void parseTranscriptEngineAndDeduped() {
        AdmarkScanSummary summary = AdmarkScanSummary.parse("READY|1|30000|tinyasr|1");
        assertEquals("tinyasr", summary.getTranscriptEngine());
        assertEquals(true, summary.isDeduped());
        AdmarkScanSummary legacy = AdmarkScanSummary.parse("READY|2|4000");
        assertNull(legacy.getTranscriptEngine());
        assertNull(AdmarkScanSummary.parse("READY|1|2|a|b|c"));
    }

    @Test
    public void encodeKeepsTranscriptEngine() {
        AdmarkEpisodeMarks marks = new AdmarkEpisodeMarks(AdmarkEpisodeMarks.Status.READY,
                Arrays.asList(new AdmarkSkipRange(0, 1500, "ad")))
                .withAnalysisInfo("tinyasr", "tinyasr-q8", true, true);
        String encoded = AdmarkScanSummary.encode(marks);
        assertEquals("tinyasr", AdmarkScanSummary.parse(encoded).getTranscriptEngine());
        assertEquals(true, AdmarkScanSummary.parse(encoded).isDeduped());
    }

    @Test
    public void missingIsNotAVisibleScan() {
        AdmarkEpisodeMarks marks = AdmarkEpisodeMarks.missing();
        assertNull(AdmarkScanSummary.encode(marks));
        assertNull(AdmarkScanSummary.fromMarks(marks));
        assertNull(AdmarkScanSummary.parse("MISSING|0|0"));
    }

    @Test
    public void sumsValidRanges() {
        AdmarkEpisodeMarks marks = new AdmarkEpisodeMarks(AdmarkEpisodeMarks.Status.READY, Arrays.asList(
                new AdmarkSkipRange(0, 1500, "ad"),
                new AdmarkSkipRange(9000, 9000, "empty"),
                new AdmarkSkipRange(2000, 3500, "ad")));
        AdmarkScanSummary summary = AdmarkScanSummary.fromMarks(marks);
        assertEquals(2, summary.getSegmentCount());
        assertEquals(3000L, summary.getTotalAdMs());
        assertEquals(0xFFF9A825, AdmarkScanSummary.parse("PENDING|0|0").getTrafficLightColor());
        assertEquals(0xFFC62828, AdmarkScanSummary.parse("FAILED|0|0").getTrafficLightColor());
    }
}
