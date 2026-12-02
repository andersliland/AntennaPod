package de.danoeh.antennapod.net.admark;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Ordering for the series ranking list: most ads first, series without a rank last. */
public final class AdmarkSeriesRanking {
    private AdmarkSeriesRanking() {
    }

    public static final Comparator<AdmarkSeriesRow> BY_AD_PERCENT = (a, b) -> {
        Integer rankA = a.getStats().getRank();
        Integer rankB = b.getStats().getRank();
        if (rankA != null && rankB != null) {
            int byRank = Integer.compare(rankA, rankB);
            return byRank != 0 ? byRank : title(a).compareTo(title(b));
        }
        if (rankA != null) {
            return -1;
        }
        if (rankB != null) {
            return 1;
        }
        int byData = Integer.compare(b.getStats().getAnalyzedEpisodes(), a.getStats().getAnalyzedEpisodes());
        return byData != 0 ? byData : title(a).compareTo(title(b));
    };

    @NonNull
    public static List<AdmarkSeriesRow> sorted(@NonNull List<AdmarkSeriesRow> rows) {
        List<AdmarkSeriesRow> copy = new ArrayList<>(rows);
        Collections.sort(copy, BY_AD_PERCENT);
        return copy;
    }

    private static String title(AdmarkSeriesRow row) {
        String title = row.getFeed().getTitle();
        return title == null ? "" : title.toLowerCase(Locale.ROOT);
    }
}
