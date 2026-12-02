package de.danoeh.antennapod.net.admark;

import org.junit.Test;

import java.util.Date;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class AdmarkIncludePolicyTest {
    @Test
    public void defaultOffAndOldEpisodesAreManual() {
        long since = 1_700_000_000_000L;
        Date older = new Date(since - 60_000L);
        Date newer = new Date(since + 60_000L);

        assertFalse(AdmarkIncludePolicy.isEligibleForAutoAnalyze(false, since, newer));
        assertFalse(AdmarkIncludePolicy.isEligibleForAutoAnalyze(true, 0L, newer));
        assertFalse(AdmarkIncludePolicy.isEligibleForAutoAnalyze(true, since, null));
        assertFalse(AdmarkIncludePolicy.isEligibleForAutoAnalyze(true, since, older));
        assertFalse(AdmarkIncludePolicy.isEligibleForAutoAnalyze(true, since, new Date(since)));
        assertTrue(AdmarkIncludePolicy.isEligibleForAutoAnalyze(true, since, newer));
    }
}
