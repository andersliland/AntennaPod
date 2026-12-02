package de.danoeh.antennapod.ui.screen.subscriptions;

import android.app.Activity;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.cardview.widget.CardView;
import androidx.recyclerview.widget.RecyclerView;
import de.danoeh.antennapod.R;
import de.danoeh.antennapod.model.feed.Feed;
import de.danoeh.antennapod.net.admark.AdmarkIntegration;
import de.danoeh.antennapod.net.admark.AdmarkSeriesStats;
import de.danoeh.antennapod.storage.preferences.AdmarkPreferences;
import de.danoeh.antennapod.storage.preferences.UserPreferences;
import de.danoeh.antennapod.ui.CoverLoader;
import de.danoeh.antennapod.ui.common.ThemeUtils;
import de.danoeh.antennapod.ui.preferences.screen.admark.AdmarkSeriesStatsFormatter;

import java.lang.ref.WeakReference;
import java.text.NumberFormat;

public class SubscriptionViewHolder extends RecyclerView.ViewHolder {
    public final TextView title;
    public final ImageView coverImage;
    public final TextView count;
    public final TextView fallbackTitle;
    public final ImageView gradient;
    public final ImageView selectIcon;
    public final CardView card;
    public final View errorIcon;
    public final TextView admarkBadge;
    public final WeakReference<Activity> mainActivityRef;

    public SubscriptionViewHolder(@NonNull View itemView, Activity mainActivity) {
        super(itemView);
        title = itemView.findViewById(R.id.titleLabel);
        coverImage = itemView.findViewById(R.id.coverImage);
        count = itemView.findViewById(R.id.countViewPill);
        fallbackTitle = itemView.findViewById(R.id.fallbackTitleLabel);
        gradient = itemView.findViewById(R.id.gradientOverlay);
        selectIcon = itemView.findViewById(R.id.selectedIcon);
        card = itemView.findViewById(R.id.outerContainer);
        errorIcon = itemView.findViewById(R.id.errorIcon);
        admarkBadge = itemView.findViewById(R.id.admarkCoverBadge);
        this.mainActivityRef = new WeakReference<>(mainActivity);
    }

    public void bind(Feed feed, int columnCount, int counter) {
        title.setText(feed.getTitle());
        fallbackTitle.setText(feed.getTitle());
        coverImage.setContentDescription(feed.getTitle());
        if (counter > 0) {
            count.setText(NumberFormat.getInstance().format(counter));
            count.setVisibility(View.VISIBLE);
        } else {
            count.setVisibility(View.GONE);
        }

        CoverLoader coverLoader = new CoverLoader();
        boolean textAndImageCombined = feed.isLocalFeed() && feed.getImageUrl() != null
                && feed.getImageUrl().startsWith(Feed.PREFIX_GENERATIVE_COVER);
        coverLoader.withUri(feed.getImageUrl());
        errorIcon.setVisibility(feed.hasLastUpdateFailed() ? View.VISIBLE : View.GONE);

        if (UserPreferences.shouldShowSubscriptionTitle() || columnCount == 1) {
            // No need for fallback title when already showing title
            fallbackTitle.setVisibility(View.GONE);
        } else {
            coverLoader.withPlaceholderView(fallbackTitle, textAndImageCombined);
        }
        coverLoader.withCoverView(coverImage);
        coverLoader.load();

        if (card != null) {
            card.setCardBackgroundColor(ThemeUtils.getColorFromAttr(
                    mainActivityRef.get(), R.attr.colorSurfaceContainer));
        }

        int textPadding = columnCount <= 3 ? 16 : 8;
        title.setPadding(textPadding, textPadding, textPadding, textPadding);
        fallbackTitle.setPadding(textPadding, textPadding, textPadding, textPadding);

        int textSize = 14;
        if (columnCount == 3) {
            textSize = 15;
        } else if (columnCount == 2) {
            textSize = 16;
        }
        title.setTextSize(textSize);
        fallbackTitle.setTextSize(textSize);

        bindAdmarkBadge(feed, columnCount == 1);
    }

    // FORK: admark
    private void bindAdmarkBadge(Feed feed, boolean compact) {
        if (admarkBadge == null) {
            return;
        }
        boolean show = feed != null
                && !feed.isLocalFeed()
                && AdmarkPreferences.isEnabled()
                && AdmarkPreferences.isFeedIncluded(feed.getId());
        if (!show) {
            admarkBadge.setVisibility(View.GONE);
            return;
        }
        AdmarkSeriesStats stats = AdmarkIntegration.peekSeriesStats(feed);
        admarkBadge.setTextSize(compact ? 8 : 10);
        String badgeDescription = AdmarkSeriesStatsFormatter.coverBadgeDescription(
                itemView.getContext(), stats);
        admarkBadge.setText(AdmarkSeriesStatsFormatter.coverBadge(itemView.getContext(), stats));
        admarkBadge.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        admarkBadge.setVisibility(View.VISIBLE);
        coverImage.setContentDescription(feed.getTitle() + ". " + badgeDescription);
    }
}
