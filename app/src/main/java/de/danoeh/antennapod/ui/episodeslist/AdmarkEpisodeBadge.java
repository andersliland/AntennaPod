package de.danoeh.antennapod.ui.episodeslist;

import android.app.Activity;
import android.content.Context;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.Log;
import android.util.TypedValue;
import android.widget.ScrollView;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import de.danoeh.antennapod.actionbutton.DownloadActionButton;
import de.danoeh.antennapod.net.download.serviceinterface.DownloadServiceInterface;
import de.danoeh.antennapod.storage.database.DBReader;
import de.danoeh.antennapod.storage.database.DBWriter;
import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.schedulers.Schedulers;
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import de.danoeh.antennapod.R;
import de.danoeh.antennapod.model.feed.FeedItem;
import de.danoeh.antennapod.net.admark.AdmarkAuth;
import de.danoeh.antennapod.net.admark.AdmarkIntegration;
import de.danoeh.antennapod.net.admark.AdmarkScanSummary;
import de.danoeh.antennapod.net.admark.AdmarkSkipRange;
import de.danoeh.antennapod.playback.service.PlaybackServiceStarter;
import de.danoeh.antennapod.ui.common.Converter;
import de.danoeh.antennapod.ui.common.ThemeUtils;

import java.util.ArrayList;
import java.util.List;

public final class AdmarkEpisodeBadge {
    private static final String TAG = "AdmarkEpisodeBadge";

    public interface StillBound {
        boolean test(long itemId);
    }

    private AdmarkEpisodeBadge() {
    }

    public static void bind(@Nullable TextView badge, @Nullable TextView detail,
                            @NonNull FeedItem item, @NonNull Activity activity,
                            @NonNull StillBound stillBound, @Nullable Runnable onApplied) {
        TextView anchor = detail == null ? badge : detail;
        if (anchor == null) {
            return;
        }
        Object previous = anchor.getTag(R.id.admarkBinding);
        if (previous instanceof Binding) {
            ((Binding) previous).stop();
        }
        Binding binding = new Binding(badge, detail, item, activity, stillBound, onApplied);
        anchor.setEnabled(true);
        anchor.setTag(R.id.admarkBinding, binding);
        anchor.addOnAttachStateChangeListener(binding);
        if (activity instanceof androidx.lifecycle.LifecycleOwner) {
            ((androidx.lifecycle.LifecycleOwner) activity).getLifecycle()
                    .addObserver(binding.lifecycleObserver);
        }
        binding.show(AdmarkIntegration.getStoredScan(item));
        binding.run();
    }

    private static final class Binding implements Runnable, View.OnAttachStateChangeListener {
        /** Visible rows stop re-querying after this many attempts per binding. */
        private static final int MAX_POLLS = 40;
        private static final long POLL_DELAY_MS = 15000L;
        private static final long POLL_JITTER_MS = 5000L;

        private final TextView badge;
        private final TextView detail;
        private final TextView anchor;
        private final FeedItem item;
        private final Activity activity;
        private final StillBound stillBound;
        private final Runnable onApplied;
        private final androidx.lifecycle.LifecycleEventObserver lifecycleObserver;
        private boolean stopped;
        private int polls = 0;

        Binding(TextView badge, TextView detail, FeedItem item, Activity activity,
                StillBound stillBound, Runnable onApplied) {
            this.badge = badge;
            this.detail = detail;
            this.anchor = detail == null ? badge : detail;
            this.item = item;
            this.activity = activity;
            this.stillBound = stillBound;
            this.onApplied = onApplied;
            this.lifecycleObserver = (source, event) -> {
                if (event == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) {
                    anchor.removeCallbacks(this);
                } else if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                    if (current()) {
                        show(AdmarkIntegration.getStoredScan(item));
                        run();
                    }
                }
            };
        }

        private boolean current() {
            return !stopped && !activity.isDestroyed() && stillBound.test(item.getId());
        }

        void show(AdmarkScanSummary summary) {
            if (!current()) {
                return;
            }
            apply(badge, detail, summary, activity);
            boolean canAnalyze = AdmarkIntegration.tracks(item)
                    && (summary == null || summary.getStatus() == AdmarkScanSummary.Status.FAILED);
            if (summary == null && canAnalyze) {
                anchor.setVisibility(View.VISIBLE);
                anchor.setText(R.string.admark_analyze_episode);
                anchor.setContentDescription(activity.getString(R.string.admark_analyze_episode));
                anchor.setBackground(null);
                anchor.setCompoundDrawablesRelativeWithIntrinsicBounds(null, null, null, null);
                anchor.setTextColor(ThemeUtils.getColorFromAttr(activity, R.attr.colorPrimary));
            }
            boolean canDownload = summary != null && summary.getStatus() == AdmarkScanSummary.Status.READY
                    && !summary.isAudioReady() && AdmarkIntegration.tracks(item);
            boolean failed = summary != null && summary.getStatus() == AdmarkScanSummary.Status.FAILED;
            boolean canShowAds = summary != null && summary.getStatus() == AdmarkScanSummary.Status.READY
                    && summary.isAudioReady() && summary.getSegmentCount() > 0
                    && item.getMedia() != null;
            if (failed) {
                anchor.setOnClickListener(v -> showErrorDetails(summary, canAnalyze));
            } else if (canAnalyze) {
                anchor.setOnClickListener(v -> analyze());
            } else if (canDownload) {
                anchor.setOnClickListener(v -> downloadAudio());
            } else if (canShowAds) {
                anchor.setOnClickListener(v -> showAdSegments());
            } else {
                anchor.setOnClickListener(null);
            }
            anchor.setClickable(failed || canAnalyze || canDownload || canShowAds);
            anchor.setOnLongClickListener(summary == null ? null : v -> {
                showErrorDetails(summary, canAnalyze);
                return true;
            });
            if (onApplied != null) {
                onApplied.run();
            }
        }

        void analyze() {
            anchor.setEnabled(false);
            anchor.setText(R.string.admark_submitting);
            AdmarkIntegration.analyzeEpisode(item, result -> activity.runOnUiThread(() -> {
                if (!current()) {
                    return;
                }
                anchor.setEnabled(true);
                show(result);
                schedule();
            }));
        }

        /** Technical details (selectable + copyable) with Retry. */
        void showErrorDetails(@NonNull AdmarkScanSummary summary, boolean canRetry) {
            String details = summary.getErrorDetails();
            if (details == null && summary.getStatus() == AdmarkScanSummary.Status.FAILED) {
                details = AdmarkIntegration.getScanErrorDetails(item);
            }
            StringBuilder text = new StringBuilder();
            text.append("Status: ").append(summary.getStatus());
            if (summary.getStage() != null) {
                text.append(" (stage ").append(summary.getStage());
                if (summary.getPercent() >= 0) {
                    text.append(", ").append(summary.getPercent()).append('%');
                }
                text.append(')');
            }
            text.append('\n');
            if (summary.getStatus() == AdmarkScanSummary.Status.READY) {
                text.append("Segments: ").append(summary.getSegmentCount()).append(", ad time ")
                        .append(summary.getTotalAdMs() / 1000).append(" s, audio verified: ")
                        .append(summary.isAudioReady()).append('\n');
            }
            if (summary.getTranscriptEngine() != null) {
                text.append("Transcript engine: ").append(summary.getTranscriptEngine()).append('\n');
            }
            if (summary.isDeduped()) {
                text.append("Analysis reused (deduped with an existing run)").append('\n');
            }
            text.append('\n').append(details != null ? details
                    : activity.getString(R.string.admark_error_no_details));
            final String report = text.toString();
            Log.i(TAG, "AdMark status for " + item.getTitle() + "\n" + report);
            TextView view = new TextView(activity);
            int pad = (int) (20 * activity.getResources().getDisplayMetrics().density);
            view.setPadding(pad, pad / 2, pad, 0);
            view.setText(report);
            view.setTextIsSelectable(true);
            view.setTypeface(Typeface.MONOSPACE);
            view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            ScrollView scroll = new ScrollView(activity);
            scroll.addView(view);
            MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(activity)
                    .setTitle(summary.getStatus() == AdmarkScanSummary.Status.FAILED
                            ? R.string.admark_error_title : R.string.admark_status_title)
                    .setView(scroll)
                    .setNeutralButton(R.string.admark_copy_details, (dialog, which) -> {
                        ClipboardManager clipboard =
                                (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
                        if (clipboard != null) {
                            clipboard.setPrimaryClip(ClipData.newPlainText("AdMark error", report));
                            Toast.makeText(activity, R.string.copied_to_clipboard, Toast.LENGTH_SHORT).show();
                        }
                    })
                    .setNegativeButton(R.string.close_label, null);
            boolean authProblem = details != null && (details.contains("NOT_SIGNED_IN")
                    || details.contains("AUTH_REDIRECT")
                    || details.contains("HTTP 401")
                    || details.contains("Sign in with Alto")
                    || details.contains("Alto sign-in")
                    || details.contains("token refresh"));
            if (authProblem) {
                builder.setPositiveButton(R.string.pref_admark_sign_in_title, (dialog, which) -> {
                    AdmarkIntegration.queueAuthRetry(item);
                    AdmarkAuth.launchSignIn(activity, false);
                });
            } else if (canRetry) {
                builder.setPositiveButton(R.string.admark_retry, (dialog, which) -> analyze());
            }
            builder.show();
        }

        void showAdSegments() {
            AdmarkIntegration.loadRangesForDisplay(item, ranges -> {
                if (!current() || ranges.isEmpty()) {
                    return;
                }
                List<String> labels = new ArrayList<>();
                List<AdmarkSkipRange> valid = new ArrayList<>();
                int index = 1;
                for (AdmarkSkipRange range : ranges) {
                    if (!range.isValid()) {
                        continue;
                    }
                    String start = Converter.getDurationStringShort((int) range.getStartMs(), false);
                    String end = Converter.getDurationStringShort((int) range.getEndMs(), false);
                    long durationMs = Math.max(0, range.getEndMs() - range.getStartMs());
                    String length = durationMs >= 3600000
                            ? Converter.getDurationStringLong((int) durationMs)
                            : Converter.getDurationStringShort((int) durationMs, false);
                    labels.add(activity.getString(R.string.admark_ad_segment_row, index, start, end, length));
                    valid.add(range);
                    index++;
                }
                if (valid.isEmpty()) {
                    return;
                }
                new MaterialAlertDialogBuilder(activity)
                        .setTitle(R.string.admark_seek_hint)
                        .setItems(labels.toArray(new String[0]), (dialog, which) -> {
                            if (item.getMedia() == null) {
                                return;
                            }
                            new PlaybackServiceStarter(activity, item.getMedia())
                                    .withStartPosition(valid.get(which).getEndMs())
                                    .start();
                        })
                        .setNegativeButton(R.string.close_label, null)
                        .show();
            });
        }

        void downloadAudio() {
            if (!item.getMedia().isDownloaded()) {
                new DownloadActionButton(item).onClick(activity);
                schedule();
                return;
            }
            new MaterialAlertDialogBuilder(activity)
                    .setTitle(R.string.admark_replace_audio)
                    .setMessage(R.string.admark_replace_audio_message)
                    .setNegativeButton(R.string.cancel_label, null)
                    .setPositiveButton(R.string.download_label, (dialog, which) ->
                            Single.fromCallable(() -> {
                                DBWriter.deleteFeedMediaOfItem(activity.getApplicationContext(), item.getMedia()).get();
                                return DBReader.getFeedItem(item.getId());
                            }).subscribeOn(Schedulers.io())
                                    .observeOn(AndroidSchedulers.mainThread())
                                    .subscribe(updated -> {
                                        if (!activity.isDestroyed()) {
                                            new DownloadActionButton(updated).onClick(activity);
                                        } else {
                                            DownloadServiceInterface.get().downloadNow(
                                                    activity.getApplicationContext(), updated, false);
                                        }
                                    }, error -> Toast.makeText(activity, R.string.admark_download_failed,
                                            Toast.LENGTH_LONG).show()))
                    .show();
        }

        void schedule() {
            anchor.removeCallbacks(this);
            if (stopped || !current() || !anchor.isAttachedToWindow()
                    || !AdmarkIntegration.shouldQueryScan(item)) {
                return;
            }
            if (polls >= MAX_POLLS) {
                return;
            }
            polls++;
            // Jitter keeps a long episode list from re-querying in one herd
            long delay = POLL_DELAY_MS + (long) (Math.random() * POLL_JITTER_MS);
            anchor.postDelayed(this, delay);
        }

        @Override
        public void run() {
            if (!current() || !AdmarkIntegration.shouldQueryScan(item)) {
                return;
            }
            AdmarkIntegration.refreshStoredScan(item, summary -> activity.runOnUiThread(() -> {
                show(summary);
                schedule();
            }));
        }

        void stop() {
            stopped = true;
            anchor.removeCallbacks(this);
            anchor.removeOnAttachStateChangeListener(this);
            if (activity instanceof androidx.lifecycle.LifecycleOwner) {
                ((androidx.lifecycle.LifecycleOwner) activity).getLifecycle()
                        .removeObserver(lifecycleObserver);
            }
        }

        @Override
        public void onViewAttachedToWindow(View view) {
            run();
        }

        @Override
        public void onViewDetachedFromWindow(View view) {
            anchor.removeCallbacks(this);
        }
    }

    private static void apply(@Nullable TextView badge, @Nullable TextView detail,
                              @Nullable AdmarkScanSummary scan, @NonNull Context context) {
        if (scan == null) {
            if (badge != null) {
                badge.setVisibility(View.GONE);
            }
            if (detail != null) {
                detail.setVisibility(View.GONE);
            }
            return;
        }
        String text = detailText(context, scan);
        int color = scan.getTrafficLightColor();
        TextView indicatorView = detail == null ? badge : detail;
        if (indicatorView != null) {
            float density = indicatorView.getResources().getDisplayMetrics().density;
            GradientDrawable light = new GradientDrawable();
            light.setShape(GradientDrawable.OVAL);
            light.setColor(color);
            light.setSize((int) (10 * density), (int) (10 * density));
            indicatorView.setCompoundDrawablesRelativeWithIntrinsicBounds(light, null, null, null);
            indicatorView.setCompoundDrawablePadding((int) (6 * density));
        }
        if (badge != null) {
            badge.setVisibility(View.VISIBLE);
            badge.setText(listBadgeText(context, scan));
            badge.setTextColor(ThemeUtils.getColorFromAttr(context, R.attr.colorOnSurface));
            badge.setContentDescription(text);
            float density = badge.getResources().getDisplayMetrics().density;
            GradientDrawable drawable = new GradientDrawable();
            drawable.setCornerRadius(8f * density);
            drawable.setStroke(Math.max(1, (int) density), color);
            badge.setBackground(drawable);
        }
        if (detail != null) {
            detail.setVisibility(View.VISIBLE);
            detail.setText(text);
            detail.setTextColor(ThemeUtils.getColorFromAttr(context, R.attr.colorOnSurface));
            detail.setContentDescription(text);
        }
    }

    @NonNull
    private static String listBadgeText(@NonNull Context context, @NonNull AdmarkScanSummary scan) {
        if (scan.getStatus() == AdmarkScanSummary.Status.READY && scan.isAudioReady()) {
            int count = scan.getSegmentCount();
            if (count == 0) {
                return context.getString(R.string.admark_badge_no_ads);
            }
            return context.getString(R.string.admark_badge_count, count, formatAdTime(scan.getTotalAdMs()));
        }
        return detailText(context, scan);
    }

    @NonNull
    private static String formatAdTime(long totalAdMs) {
        int ms = (int) Math.min(Math.max(0, totalAdMs), Integer.MAX_VALUE);
        if (ms >= 3600000) {
            return Converter.getDurationStringLong(ms);
        }
        return Converter.getDurationStringShort(ms, false);
    }

    @NonNull
    private static String detailText(@NonNull Context context, @NonNull AdmarkScanSummary scan) {
        String badge = context.getString(R.string.admark_badge);
        if (scan.getStatus() == AdmarkScanSummary.Status.READY) {
            if (!scan.isAudioReady()) {
                return context.getString(R.string.admark_download_audio);
            }
            int count = scan.getSegmentCount();
            if (count == 0) {
                return context.getString(R.string.admark_no_ads);
            }
            String segments = context.getResources().getQuantityString(
                    R.plurals.admark_segments, count, count);
            return context.getString(R.string.admark_detail_ready, badge, segments, formatAdTime(scan.getTotalAdMs()));
        }
        if (scan.isStarting()) {
            long seconds = Math.max(0, scan.getStartingElapsedMs() / 1000);
            return context.getString(R.string.admark_starting_up, badge, seconds);
        }
        if (scan.getStatus() == AdmarkScanSummary.Status.PENDING) {
            int stageId;
            String stage = scan.getStage();
            if ("queued".equals(stage)) {
                stageId = R.string.admark_queued;
            } else if ("transcribing".equals(stage)) {
                stageId = R.string.admark_transcribing;
            } else if ("detecting_ads".equals(stage)) {
                stageId = R.string.admark_detecting;
            } else if ("saving".equals(stage)) {
                stageId = R.string.admark_saving;
            } else {
                stageId = R.string.admark_running;
            }
            String stageText = context.getString(stageId);
            return scan.getPercent() < 0 ? stageText
                    : context.getString(R.string.admark_stage_percent, stageText, scan.getPercent());
        }
        if (scan.getErrorSummary() != null) {
            return context.getString(R.string.admark_detail_failed_reason, badge, scan.getErrorSummary());
        }
        return context.getString(R.string.admark_detail_failed, badge);
    }
}
