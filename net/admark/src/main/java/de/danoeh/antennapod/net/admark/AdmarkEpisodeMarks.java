package de.danoeh.antennapod.net.admark;

import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.List;

public class AdmarkEpisodeMarks {
    public enum Status {
        READY,
        PENDING,
        MISSING,
        FAILED,
        UNKNOWN
    }

    private final Status status;
    private final List<AdmarkSkipRange> ranges;
    private final String jobId;
    private final String audioSha256;
    private String stage;
    private int percent = -1;
    private String errorCode;
    private String errorMessage;
    private String errorDetail;
    private String transcriptEngine;
    private String transcriptModel;
    private boolean deduped;
    private boolean cached;

    public AdmarkEpisodeMarks(Status status, List<AdmarkSkipRange> ranges) {
        this(status, ranges, null, null);
    }

    public AdmarkEpisodeMarks(Status status, List<AdmarkSkipRange> ranges, String jobId) {
        this(status, ranges, jobId, null);
    }

    public AdmarkEpisodeMarks(Status status, List<AdmarkSkipRange> ranges, String jobId, String audioSha256) {
        this.status = status == null ? Status.UNKNOWN : status;
        this.ranges = ranges == null ? Collections.emptyList() : ranges;
        this.jobId = jobId;
        this.audioSha256 = audioSha256;
    }

    public AdmarkEpisodeMarks withProgress(String stage, int percent) {
        this.stage = stage;
        this.percent = percent >= 0 && percent <= 100 ? percent : -1;
        return this;
    }

    /** Server-side failure info from /api/lookup or /api/jobs (error_code, error, error_detail). */
    public AdmarkEpisodeMarks withError(String code, String message, String detail) {
        this.errorCode = code;
        this.errorMessage = message;
        this.errorDetail = detail;
        return this;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public String getErrorDetail() {
        return errorDetail;
    }

    public boolean hasErrorInfo() {
        return errorCode != null || errorMessage != null || errorDetail != null;
    }

    public String getStage() {
        return stage;
    }

    public int getPercent() {
        return percent;
    }

    public AdmarkEpisodeMarks withAnalysisInfo(@Nullable String engine, @Nullable String model,
                                               boolean deduped, boolean cached) {
        this.transcriptEngine = engine;
        this.transcriptModel = model;
        this.deduped = deduped;
        this.cached = cached;
        return this;
    }

    @Nullable
    public String getTranscriptEngine() {
        return transcriptEngine;
    }

    @Nullable
    public String getTranscriptModel() {
        return transcriptModel;
    }

    /** True when AdMark reused an analysis already running or finished for this episode. */
    public boolean isDeduped() {
        return deduped;
    }

    public boolean isCached() {
        return cached;
    }

    public Status getStatus() {
        return status;
    }

    public List<AdmarkSkipRange> getRanges() {
        return ranges;
    }

    public String getJobId() {
        return jobId;
    }

    public String getAudioSha256() {
        return audioSha256;
    }

    public boolean hasSkippableRanges() {
        return status == Status.READY && !ranges.isEmpty();
    }

    public int getSegmentCount() {
        int count = 0;
        for (AdmarkSkipRange range : ranges) {
            if (range.isValid()) {
                count++;
            }
        }
        return count;
    }

    public long getTotalAdMs() {
        long total = 0;
        for (AdmarkSkipRange range : ranges) {
            if (range.isValid()) {
                total += range.getEndMs() - range.getStartMs();
            }
        }
        return total;
    }

    public static AdmarkEpisodeMarks missing() {
        return new AdmarkEpisodeMarks(Status.MISSING, Collections.emptyList());
    }

    public static AdmarkEpisodeMarks failed() {
        return new AdmarkEpisodeMarks(Status.FAILED, Collections.emptyList());
    }
}
