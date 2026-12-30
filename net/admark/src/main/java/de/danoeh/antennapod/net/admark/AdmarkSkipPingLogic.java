package de.danoeh.antennapod.net.admark;

import java.util.Collections;
import java.util.List;

/** Pure trigger and debounce logic for automatic ad-skip sounds. */
public final class AdmarkSkipPingLogic {
    public static final long MIN_SOUND_GAP_MS = 700L;
    public static final long RESUME_STABLE_MS = 300L;
    public static final long DEBOUNCE_MS = 2000L;
    public static final long TIMEOUT_MS = 15000L;

    public enum Sound {
        NONE,
        START,
        END
    }

    public static final class State {
        final boolean playing;
        final boolean wantsToPlay;
        final boolean casting;
        final boolean focusBlocked;
        final long positionMs;

        public State(boolean playing, boolean wantsToPlay, boolean casting, boolean focusBlocked, long positionMs) {
            this.playing = playing;
            this.wantsToPlay = wantsToPlay;
            this.casting = casting;
            this.focusBlocked = focusBlocked;
            this.positionMs = positionMs;
        }

        boolean canContinue() {
            return wantsToPlay && !casting && !focusBlocked;
        }

        boolean canPlay() {
            return playing && canContinue();
        }
    }

    private boolean active;
    private boolean hasCycle;
    private long lastActivityMs;
    private long lastSkipMs;
    private long lastSoundMs;
    private long stableSinceMs = -1;
    private long targetMs;
    private List<AdmarkSkipRange> ranges = Collections.emptyList();

    public Sound onSkip(long target, List<AdmarkSkipRange> skipRanges, boolean enabled, State state, long now) {
        if (!enabled || state == null || !state.canContinue()) {
            cancel();
            return Sound.NONE;
        }
        if (active) {
            targetMs = target;
            ranges = skipRanges;
            lastSkipMs = now;
            lastActivityMs = now;
            stableSinceMs = -1;
            return Sound.NONE;
        }
        if (hasCycle && now - lastActivityMs < DEBOUNCE_MS) {
            // A new skip immediately after a completed pair stays silent.
            lastActivityMs = now;
            return Sound.NONE;
        }
        if (!state.canPlay()) {
            return Sound.NONE;
        }
        active = true;
        hasCycle = true;
        targetMs = target;
        ranges = skipRanges;
        lastSkipMs = now;
        lastActivityMs = now;
        lastSoundMs = now;
        stableSinceMs = -1;
        return Sound.START;
    }

    public Sound poll(boolean enabled, State state, long now) {
        if (!active) {
            return Sound.NONE;
        }
        if (!enabled || state == null || !state.canContinue() || now - lastSkipMs >= TIMEOUT_MS) {
            cancel();
            return Sound.NONE;
        }
        if (state.positionMs > targetMs + 5000L) {
            cancel();
            return Sound.NONE;
        }
        if (!state.canPlay() || state.positionMs < targetMs || inAd(state.positionMs)) {
            stableSinceMs = -1;
            return Sound.NONE;
        }
        if (stableSinceMs < 0) {
            stableSinceMs = now;
        }
        if (now - stableSinceMs < RESUME_STABLE_MS || now - lastSoundMs < MIN_SOUND_GAP_MS) {
            return Sound.NONE;
        }
        active = false;
        lastActivityMs = now;
        lastSoundMs = now;
        return Sound.END;
    }

    private boolean inAd(long position) {
        if (ranges != null) {
            for (AdmarkSkipRange range : ranges) {
                if (range.contains(position)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Choose which of the two bundled sounds to play. */
    public static Sound assetFor(Sound sound, boolean samePing) {
        return samePing && sound == Sound.END ? Sound.START : sound;
    }

    public boolean isActive() {
        return active;
    }

    /** Cancel pending sounds but keep the debounce window. */
    public void cancel() {
        active = false;
        stableSinceMs = -1;
    }

    public void reset() {
        cancel();
        hasCycle = false;
        ranges = Collections.emptyList();
    }
}
