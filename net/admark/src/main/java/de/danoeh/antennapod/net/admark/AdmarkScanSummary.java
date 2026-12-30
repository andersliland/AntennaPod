package de.danoeh.antennapod.net.admark;

import androidx.annotation.Nullable;

public final class AdmarkScanSummary {
    public interface Listener {
        void onScan(@Nullable AdmarkScanSummary summary);
    }

    public enum Status {
        READY,
        PENDING,
        FAILED
    }

    private final Status status;
    private final int segmentCount;
    private final long totalAdMs;
    private String stage;
    private int percent = -1;
    private boolean audioReady;
    private String errorSummary;
    private String errorDetails;
    private long startingElapsedMs = -1;
    private String transcriptEngine;
    private boolean deduped;

    /** Stage reported while the client waits for a cold AdMark (coldstart proxy). */
    public static final String STAGE_STARTING = "starting";

    private AdmarkScanSummary(Status status, int segmentCount, long totalAdMs) {
        this.status = status;
        this.segmentCount = segmentCount;
        this.totalAdMs = totalAdMs;
    }

    @Nullable
    public String getTranscriptEngine() {
        return transcriptEngine;
    }

    public boolean isDeduped() {
        return deduped;
    }

    public boolean isAudioReady() {
        return audioReady;
    }

    public AdmarkScanSummary withAudioReady(boolean ready) {
        AdmarkScanSummary summary = new AdmarkScanSummary(status, segmentCount, totalAdMs);
        summary.stage = stage;
        summary.percent = percent;
        summary.audioReady = ready;
        summary.errorSummary = errorSummary;
        summary.errorDetails = errorDetails;
        summary.startingElapsedMs = startingElapsedMs;
        summary.transcriptEngine = transcriptEngine;
        summary.deduped = deduped;
        return summary;
    }

    /** PENDING summary shown while AdMark scales up from zero. */
    public static AdmarkScanSummary starting(long elapsedMs) {
        AdmarkScanSummary summary = new AdmarkScanSummary(Status.PENDING, 0, 0);
        summary.stage = STAGE_STARTING;
        summary.startingElapsedMs = Math.max(0, elapsedMs);
        return summary;
    }

    /** FAILED summary carrying a short reason and the full technical report. */
    public static AdmarkScanSummary failed(@Nullable String shortReason, @Nullable String details) {
        AdmarkScanSummary summary = new AdmarkScanSummary(Status.FAILED, 0, 0);
        summary.errorSummary = shortReason;
        summary.errorDetails = details;
        return summary;
    }

    public AdmarkScanSummary withError(@Nullable String shortReason, @Nullable String details) {
        AdmarkScanSummary copy = withAudioReady(audioReady);
        copy.errorSummary = shortReason;
        copy.errorDetails = details;
        return copy;
    }

    public boolean isStarting() {
        return status == Status.PENDING && STAGE_STARTING.equals(stage);
    }

    public long getStartingElapsedMs() {
        return startingElapsedMs;
    }

    @Nullable
    public String getErrorSummary() {
        return errorSummary;
    }

    @Nullable
    public String getErrorDetails() {
        return errorDetails;
    }

    public String getStage() {
        return stage;
    }

    public int getPercent() {
        return percent;
    }

    public Status getStatus() {
        return status;
    }

    public int getSegmentCount() {
        return segmentCount;
    }

    public long getTotalAdMs() {
        return totalAdMs;
    }

    public int getTrafficLightColor() {
        switch (status) {
            case READY:
                return audioReady ? 0xFF2E7D32 : 0xFF9E9E9E;
            case PENDING:
                return 0xFFF9A825;
            case FAILED:
                return 0xFFC62828;
            default:
                return 0xFF9E9E9E;
        }
    }

    @Nullable
    public static AdmarkScanSummary fromMarks(@Nullable AdmarkEpisodeMarks marks) {
        if (marks == null) {
            return null;
        }
        Status status = toStatus(marks.getStatus());
        if (status == null) {
            return null;
        }
        AdmarkScanSummary summary = new AdmarkScanSummary(status, marks.getSegmentCount(), marks.getTotalAdMs());
        summary.stage = marks.getStage();
        summary.percent = marks.getPercent();
        summary.transcriptEngine = marks.getTranscriptEngine();
        summary.deduped = marks.isDeduped();
        return summary;
    }

    @Nullable
    public static AdmarkScanSummary parse(@Nullable String raw) {
        if (raw == null) {
            return null;
        }
        String[] parts = raw.split("\\|", -1);
        // Optional 4th/5th fields (transcript engine, deduped) were added later.
        if (parts.length < 3 || parts.length > 5) {
            return null;
        }
        Status status;
        try {
            status = Status.valueOf(parts[0]);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
        try {
            int count = Integer.parseInt(parts[1]);
            long total = Long.parseLong(parts[2]);
            AdmarkScanSummary summary = new AdmarkScanSummary(status, Math.max(0, count), Math.max(0, total));
            if (parts.length > 3 && !parts[3].isEmpty()) {
                summary.transcriptEngine = parts[3];
            }
            if (parts.length > 4) {
                summary.deduped = "1".equals(parts[4]);
            }
            return summary;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    @Nullable
    public static String encode(@Nullable AdmarkEpisodeMarks marks) {
        if (marks == null || marks.getStatus() == null
                || marks.getStatus() == AdmarkEpisodeMarks.Status.UNKNOWN
                || marks.getStatus() == AdmarkEpisodeMarks.Status.MISSING) {
            return null;
        }
        String engine = marks.getTranscriptEngine();
        String safeEngine = engine == null ? "" : engine.replace("|", "");
        return marks.getStatus().name() + "|" + marks.getSegmentCount() + "|" + marks.getTotalAdMs()
                + "|" + safeEngine + "|" + (marks.isDeduped() ? "1" : "0");
    }

    @Nullable
    private static Status toStatus(@Nullable AdmarkEpisodeMarks.Status status) {
        if (status == null) {
            return null;
        }
        switch (status) {
            case READY:
                return Status.READY;
            case PENDING:
                return Status.PENDING;
            case FAILED:
                return Status.FAILED;
            default:
                return null;
        }
    }
}
