package de.danoeh.antennapod.net.admark;

public final class AdmarkApiPaths {
    public static final String LOOKUP_PATH = "/api/lookup";
    public static final String ANALYZE_PATH = "/api/analyze";
    public static final String SUBSCRIPTIONS_PATH = "/api/subscriptions";
    public static final String JOBS_PATH = "/api/jobs/";
    public static final String FEED_STATS_PATH = "/api/stats/feeds";
    public static final String FEEDBACK_PATH = "/api/feedback";

    public static final String QUERY_EPISODE_GUID = "episode_guid";
    public static final String QUERY_FEED_URL = "feed_url";
    public static final String QUERY_PODCAST_ID = "podcast_id";

    public static final String BODY_ENCLOSURE_URL = "enclosure_url";
    public static final String BODY_EPISODE_GUID = "episode_guid";
    public static final String BODY_FEED_URL = "feed_url";
    public static final String BODY_PODCAST_TITLE = "podcast_title";
    public static final String BODY_EPISODE_TITLE = "episode_title";
    public static final String BODY_ACTIVE = "active";
    public static final String BODY_AUTO_ANALYZE_AFTER = "auto_analyze_after";

    public static final String JSON_ID = "id";
    public static final String JSON_FEED_URL = "feed_url";
    public static final String JSON_PROXIED_FEED_URL = "proxied_feed_url";
    public static final String JSON_ACCESS_TOKEN = "access_token";
    public static final String JSON_AUDIO_SHA256 = "audio_sha256";
    public static final String JSON_AD_MODE = "ad_mode";
    public static final String JSON_EDGE_WINDOW_SECONDS = "edge_window_seconds";
    public static final String JSON_SUGGESTION = "suggestion";
    public static final String JSON_CONFIDENCE = "confidence";
    public static final String JSON_REASON = "reason";
    public static final String JSON_SAMPLE_SIZE = "sample_size";
    public static final String BODY_DECISION = "decision";
    public static final String BODY_ACTION = "action";
    public static final String ACTION_NOT_AN_AD = "not_an_ad";
    public static final String ACTION_MISSED_AD = "missed_ad";
    public static final String BODY_POSITION_S = "position_s";
    public static final String BODY_DURATION_S = "duration_s";
    public static final String DECISION_ACCEPT = "accept";
    public static final String DECISION_DISMISS = "dismiss";
    public static final String JSON_ANALYSIS_WINDOWS = "analysis_windows";
    public static final String JSON_ANALYSIS_WINDOWS_SOURCE = "analysis_windows_source";
    public static final String JSON_WINDOWS = "windows";
    public static final String SUGGESTION_PATH_SUFFIX = "/ad-mode-suggestion";
    public static final String WINDOWS_PATH_SUFFIX = "/analysis-windows";
    public static final String WINDOWS_RESET_PATH_SUFFIX = "/analysis-windows/reset";

    public static final String AUTH_HEADER = "X-Alto-Token";
    public static final String AUDIO_SHA256_HEADER = "X-Admark-Audio-SHA256";
    public static final String CANONICAL_HEADER = "X-Admark-Canonical";
    public static final String REQUEST_ARG_AUDIO_SHA256 = "admark_audio_sha256";

    private AdmarkApiPaths() {
    }
}
