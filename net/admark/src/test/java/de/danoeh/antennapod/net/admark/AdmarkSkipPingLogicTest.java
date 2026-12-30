package de.danoeh.antennapod.net.admark;

import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static de.danoeh.antennapod.net.admark.AdmarkSkipPingLogic.Sound.END;
import static de.danoeh.antennapod.net.admark.AdmarkSkipPingLogic.Sound.NONE;
import static de.danoeh.antennapod.net.admark.AdmarkSkipPingLogic.Sound.START;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class AdmarkSkipPingLogicTest {
    private static final List<AdmarkSkipRange> ADS = Arrays.asList(
            new AdmarkSkipRange(1000, 5000, "ad"),
            new AdmarkSkipRange(5000, 8000, "ad 2"),
            new AdmarkSkipRange(30000, 35000, "later ad"));

    private AdmarkSkipPingLogic logic;

    @Before
    public void setUp() {
        logic = new AdmarkSkipPingLogic();
    }

    private static AdmarkSkipPingLogic.State playing(long position) {
        return new AdmarkSkipPingLogic.State(true, true, false, false, position);
    }

    private static AdmarkSkipPingLogic.State buffering(long position) {
        return new AdmarkSkipPingLogic.State(false, true, false, false, position);
    }

    @Test
    public void playsStartThenEndWhenPlaybackResumes() {
        assertEquals(START, logic.onSkip(8000, ADS, true, playing(1100), 0));
        assertEquals(NONE, logic.poll(true, buffering(8000), 100));
        assertEquals(NONE, logic.poll(true, playing(8000), 500));
        assertEquals(NONE, logic.poll(true, playing(8100), 700));
        assertEquals(END, logic.poll(true, playing(8400), 800));
        assertEquals(NONE, logic.poll(true, playing(8500), 900));
        assertFalse(logic.isActive());
    }

    @Test
    public void waitsForTargetAndMinimumGap() {
        assertEquals(START, logic.onSkip(8000, ADS, true, playing(1100), 0));
        assertEquals(NONE, logic.poll(true, playing(1100), 100));
        assertEquals(NONE, logic.poll(true, playing(8000), 200));
        assertEquals(NONE, logic.poll(true, playing(8300), 500));
        assertEquals(END, logic.poll(true, playing(8500), 700));
    }

    @Test
    public void combinesBackToBackSkipsIntoOnePair() {
        assertEquals(START, logic.onSkip(5000, ADS, true, playing(1100), 0));
        assertEquals(NONE, logic.poll(true, playing(5000), 800));
        assertEquals(NONE, logic.poll(true, playing(5000), 1200));
        assertEquals(NONE, logic.onSkip(8000, ADS, true, playing(5000), 1300));
        assertEquals(NONE, logic.onSkip(8000, ADS, true, playing(5000), 1400));
        assertEquals(NONE, logic.poll(true, playing(8000), 1500));
        assertEquals(END, logic.poll(true, playing(8300), 1800));
        assertEquals(NONE, logic.poll(true, playing(8400), 1900));
    }

    @Test
    public void suppressesAnotherPairDuringCooldown() {
        assertEquals(START, logic.onSkip(8000, ADS, true, playing(1100), 0));
        assertEquals(NONE, logic.poll(true, playing(8000), 400));
        assertEquals(END, logic.poll(true, playing(8300), 700));

        assertEquals(NONE, logic.onSkip(35000, ADS, true, playing(30000), 2000));
        assertEquals(NONE, logic.poll(true, playing(35000), 3000));
        assertEquals(NONE, logic.onSkip(35000, ADS, true, playing(30000), 3900));
        assertEquals(NONE, logic.poll(true, playing(35000), 4000));

        assertEquals(START, logic.onSkip(35000, ADS, true, playing(30000),
                3900 + AdmarkSkipPingLogic.DEBOUNCE_MS));
    }

    @Test
    public void disabledSettingIsSilent() {
        assertEquals(NONE, logic.onSkip(8000, ADS, false, playing(1100), 0));
        assertEquals(NONE, logic.poll(false, playing(8000), 1000));
        assertEquals(START, logic.onSkip(8000, ADS, true, playing(1100), 2000));
        assertEquals(NONE, logic.poll(false, playing(8000), 3000));
        assertFalse(logic.isActive());
    }

    @Test
    public void pausedCastingAndLostFocusAreSilent() {
        AdmarkSkipPingLogic.State paused = new AdmarkSkipPingLogic.State(false, false, false, false, 1100);
        AdmarkSkipPingLogic.State casting = new AdmarkSkipPingLogic.State(true, true, true, false, 1100);
        AdmarkSkipPingLogic.State noFocus = new AdmarkSkipPingLogic.State(false, true, false, true, 1100);
        assertEquals(NONE, logic.onSkip(8000, ADS, true, paused, 0));
        assertEquals(NONE, logic.onSkip(8000, ADS, true, casting, 0));
        assertEquals(NONE, logic.onSkip(8000, ADS, true, noFocus, 0));
        assertEquals(NONE, logic.onSkip(8000, ADS, true, buffering(1100), 0));

        for (AdmarkSkipPingLogic.State interruption : Arrays.asList(paused, casting, noFocus)) {
            logic.reset();
            assertEquals(START, logic.onSkip(8000, ADS, true, playing(1100), 0));
            assertEquals(NONE, logic.poll(true, interruption, 500));
            assertEquals(NONE, logic.poll(true, playing(8000), 1000));
            assertEquals(NONE, logic.poll(true, playing(8500), 1500));
            assertFalse(logic.isActive());
        }
    }

    @Test
    public void resetTimeoutAndJumpAwayCancelEndPing() {
        assertEquals(START, logic.onSkip(8000, Collections.emptyList(), true, playing(1100), 0));
        logic.reset();
        assertEquals(NONE, logic.poll(true, playing(8000), 1000));

        assertEquals(START, logic.onSkip(8000, ADS, true, playing(1100), 5000));
        assertEquals(NONE, logic.poll(true, buffering(8000), 5000 + AdmarkSkipPingLogic.TIMEOUT_MS));
        assertFalse(logic.isActive());

        logic.reset();
        assertEquals(START, logic.onSkip(8000, ADS, true, playing(1100), 30000));
        assertEquals(NONE, logic.poll(true, playing(20000), 31000));
        assertFalse(logic.isActive());
    }

    @Test
    public void samePingOptionUsesStartSoundForBoth() {
        assertEquals(START, AdmarkSkipPingLogic.assetFor(START, false));
        assertEquals(END, AdmarkSkipPingLogic.assetFor(END, false));
        assertEquals(START, AdmarkSkipPingLogic.assetFor(START, true));
        assertEquals(START, AdmarkSkipPingLogic.assetFor(END, true));
    }
}
