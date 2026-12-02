package de.danoeh.antennapod.net.admark;

import androidx.annotation.Nullable;

import java.util.Date;

/** Pure rules for per-podcast AdMark auto-analysis. */
public final class AdmarkIncludePolicy {
    private AdmarkIncludePolicy() {
    }

    /**
     * Auto-analysis is allowed only when the podcast is included and the episode
     * was published after the enable cutoff. Missing dates never auto-analyze.
     */
    public static boolean isEligibleForAutoAnalyze(boolean included, long includeSinceMillis,
                                                   @Nullable Date pubDate) {
        return included && includeSinceMillis > 0L && pubDate != null
                && pubDate.getTime() > includeSinceMillis;
    }
}
