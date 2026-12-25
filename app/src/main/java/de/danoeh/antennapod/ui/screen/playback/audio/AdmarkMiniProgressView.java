package de.danoeh.antennapod.ui.screen.playback.audio;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;

import de.danoeh.antennapod.net.admark.AdmarkSkipRange;
import de.danoeh.antennapod.ui.common.ThemeUtils;
import de.danoeh.antennapod.R;

import java.util.Collections;
import java.util.List;

public class AdmarkMiniProgressView extends View {
    private final Paint paintTrack = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint paintProgress = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint paintAds = new Paint(Paint.ANTI_ALIAS_FLAG);
    private List<AdmarkSkipRange> adRanges = Collections.emptyList();
    private long durationMs;
    private float progressFraction;

    public AdmarkMiniProgressView(Context context) {
        super(context);
        init();
    }

    public AdmarkMiniProgressView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public AdmarkMiniProgressView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        paintTrack.setColor(ThemeUtils.getColorFromAttr(getContext(), R.attr.colorSurfaceVariant));
        paintProgress.setColor(ThemeUtils.getColorFromAttr(getContext(), R.attr.colorPrimary));
        paintAds.setColor(0xFFFF9800);
    }

    public void setProgressFraction(float fraction) {
        this.progressFraction = Math.max(0f, Math.min(1f, fraction));
        invalidate();
    }

    public void setAdRanges(@Nullable List<AdmarkSkipRange> ranges, long durationMs) {
        this.adRanges = ranges == null ? Collections.emptyList() : ranges;
        this.durationMs = durationMs;
        int adCount = 0;
        for (AdmarkSkipRange range : this.adRanges) {
            if (range.isValid()) {
                adCount++;
            }
        }
        if (adCount > 0) {
            setContentDescription(getContext().getString(R.string.admark_mini_progress_ads, adCount));
        } else {
            setContentDescription(getContext().getString(R.string.admark_mini_progress_no_ads));
        }
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float height = getHeight();
        float width = getWidth();
        float top = height * 0.25f;
        float bottom = height * 0.75f;
        canvas.drawRect(0, top, width, bottom, paintTrack);
        canvas.drawRect(0, top, width * progressFraction, bottom, paintProgress);
        if (durationMs > 0 && !adRanges.isEmpty()) {
            for (AdmarkSkipRange range : adRanges) {
                if (!range.isValid()) {
                    continue;
                }
                float left = Math.max(0, Math.min(1, range.getStartMs() / (float) durationMs)) * width;
                float right = Math.max(0, Math.min(1, range.getEndMs() / (float) durationMs)) * width;
                canvas.drawRect(left, 0, right, height, paintAds);
            }
        }
    }
}
