package de.danoeh.antennapod.ui.preferences.screen.whatsnew;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class WhatsNewDateFormatTest {

    @Test
    public void formatsUtcWinterTimeInOslo() {
        assertEquals("Wed 02. Dec 2026 07:44",
                WhatsNewDateFormat.formatMergedAt("2026-12-02T06:44:01Z"));
    }

    @Test
    public void formatsOffsetAlreadyInOslo() {
        assertEquals("Tue 13. Oct 2026 21:36",
                WhatsNewDateFormat.formatMergedAt("2026-10-13T21:36:54+02:00"));
    }

    @Test
    public void formatsUtcSummerTimeInOslo() {
        assertEquals("Wed 15. Jul 2026 14:00",
                WhatsNewDateFormat.formatMergedAt("2026-07-15T12:00:00Z"));
    }

    @Test
    public void returnsOriginalWhenUnparseable() {
        assertEquals("not-a-date", WhatsNewDateFormat.formatMergedAt("not-a-date"));
    }
}
