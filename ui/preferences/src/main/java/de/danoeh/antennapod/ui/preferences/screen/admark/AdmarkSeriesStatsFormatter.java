package de.danoeh.antennapod.ui.preferences.screen.admark;

import android.content.Context;
import android.graphics.Color;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.graphics.Typeface;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.danoeh.antennapod.net.admark.AdmarkSeriesStats;
import de.danoeh.antennapod.ui.preferences.R;

/** Text, colours and thresholds used wherever a series' ad share is shown. */
public final class AdmarkSeriesStatsFormatter {
    public static final int MIN_EPISODES = 3;

    private AdmarkSeriesStatsFormatter() {
    }

    @ColorInt
    public static int color(@NonNull AdmarkSeriesStats.Tier tier) {
        switch (tier) {
            case RED:
                return Color.parseColor("#D32F2F");
            case YELLOW:
                return Color.parseColor("#F9A825");
            case GREEN:
                return Color.parseColor("#2E7D32");
            default:
                return Color.parseColor("#9E9E9E");
        }
    }

    public static int tierLabel(@NonNull AdmarkSeriesStats.Tier tier) {
        switch (tier) {
            case RED:
                return R.string.admark_series_tier_red;
            case YELLOW:
                return R.string.admark_series_tier_yellow;
            case GREEN:
                return R.string.admark_series_tier_green;
            default:
                return R.string.admark_series_tier_grey;
        }
    }

    /** "● 12.4% ads · Many ads" with a coloured dot, or the reason there is no rating. */
    @NonNull
    public static CharSequence headline(@NonNull Context context, @NonNull AdmarkSeriesStats stats) {
        SpannableStringBuilder out = new SpannableStringBuilder();
        int dotStart = out.length();
        out.append("●");
        out.setSpan(new ForegroundColorSpan(color(stats.getTier())), dotStart, out.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        out.setSpan(new RelativeSizeSpan(1.3f), dotStart, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        out.append(' ');
        if (!stats.hasData()) {
            out.append(context.getString(R.string.admark_series_tier_grey));
            return out;
        }
        int start = out.length();
        out.append(context.getString(R.string.admark_series_headline,
                AdmarkSeriesStats.formatPercent(stats.getAdPercent())));
        out.setSpan(new StyleSpan(Typeface.BOLD), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        out.append(" · ").append(context.getString(tierLabel(stats.getTier())));
        return out;
    }

    /** Key stats and rank, or why the series is not rated. */
    @NonNull
    public static String details(@NonNull Context context, @NonNull AdmarkSeriesStats stats) {
        if (!stats.hasData()) {
            return context.getString(R.string.admark_series_no_data, MIN_EPISODES);
        }
        String base = context.getString(R.string.admark_series_details,
                stats.getAnalyzedEpisodes(),
                AdmarkSeriesStats.formatPlaytime(stats.getPlaytimeSeconds()),
                String.format(java.util.Locale.US, "%.1f", stats.getAvgAdsPerEpisode()));
        if (stats.getRank() != null) {
            String rank = context.getString(R.string.admark_series_rank, stats.getRank(), stats.getRatedFeeds());
            if (stats.getTier() == AdmarkSeriesStats.Tier.GREY) {
                return base + "\n" + context.getString(R.string.admark_series_too_few_series);
            }
            return base + " · " + rank;
        }
        return base + "\n" + context.getString(R.string.admark_series_too_little,
                MIN_EPISODES, stats.getAnalyzedEpisodes());
    }

    /** Headline + details, for a preference summary or a header line. */
    @NonNull
    public static CharSequence full(@NonNull Context context, @NonNull AdmarkSeriesStats stats) {
        return new SpannableStringBuilder(headline(context, stats)).append("\n").append(details(context, stats));
    }

    /** Compact cover overlay: "● AdMark" or "● AdMark 4.4%". */
    @NonNull
    public static CharSequence coverBadge(@NonNull Context context, @Nullable AdmarkSeriesStats stats) {
        SpannableStringBuilder out = new SpannableStringBuilder();
        AdmarkSeriesStats.Tier tier = stats != null ? stats.getTier() : AdmarkSeriesStats.Tier.GREY;
        int dotStart = out.length();
        out.append("●");
        out.setSpan(new ForegroundColorSpan(color(tier)), dotStart, out.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        out.append(' ');
        int labelStart = out.length();
        out.append(context.getString(R.string.admark_cover_badge_label));
        out.setSpan(new StyleSpan(Typeface.BOLD), labelStart, out.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (stats != null && stats.hasData()) {
            out.append(' ').append(AdmarkSeriesStats.formatPercent(stats.getAdPercent()));
        }
        return out;
    }

    /** Spoken description of the cover badge, or empty if the badge is hidden. */
    @NonNull
    public static String coverBadgeDescription(@NonNull Context context, @Nullable AdmarkSeriesStats stats) {
        AdmarkSeriesStats.Tier tier = stats != null ? stats.getTier() : AdmarkSeriesStats.Tier.GREY;
        String tierText = context.getString(tierLabel(tier));
        if (stats != null && stats.hasData()) {
            return context.getString(R.string.admark_cover_badge_cd,
                    AdmarkSeriesStats.formatPercent(stats.getAdPercent()), tierText);
        }
        return context.getString(R.string.admark_cover_badge_cd_no_percent, tierText);
    }
}
