package de.danoeh.antennapod.playback.service.admark;

import android.content.Context;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.media3.common.DeviceInfo;
import androidx.media3.common.Player;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.exoplayer.ExoPlayer;
import de.danoeh.antennapod.net.admark.AdmarkSkipPingLogic;
import de.danoeh.antennapod.net.admark.AdmarkSkipPingPlayer;
import de.danoeh.antennapod.net.admark.AdmarkSkipRange;
import de.danoeh.antennapod.storage.preferences.AdmarkPreferences;

import java.util.ArrayList;
import java.util.List;

/** FORK: admark - connects automatic ad skips to the ping player. */
@OptIn(markerClass = UnstableApi.class)
public final class AdmarkSkipPingController {
    private static final long POLL_MS = 100L;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final AdmarkSkipPingLogic logic = new AdmarkSkipPingLogic();
    private final AdmarkSkipPingPlayer sounds;
    private final AudioManager audioManager;
    private final Player player;
    private final ExoPlayer localPlayer;
    private boolean released;

    private final Runnable poll = this::check;

    private final Player.Listener listener = new Player.Listener() {
        @Override
        public void onEvents(@NonNull Player p, @NonNull Player.Events events) {
            check();
        }
    };

    public AdmarkSkipPingController(Context context, Player player, ExoPlayer localPlayer) {
        this.player = player;
        this.localPlayer = localPlayer;
        this.sounds = new AdmarkSkipPingPlayer(context);
        this.audioManager = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        player.addListener(listener);
    }

    private static boolean enabled() {
        return AdmarkPreferences.isEnabled() && AdmarkPreferences.isAutoSkipEnabled()
                && AdmarkPreferences.isSkipPingEnabled();
    }

    private boolean casting() {
        return player.getDeviceInfo().playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE;
    }

    private boolean wantsToPlay() {
        int playback = player.getPlaybackState();
        return player.getPlayWhenReady() && playback != Player.STATE_ENDED && playback != Player.STATE_IDLE;
    }

    private boolean focusBlocked() {
        return player.getPlaybackSuppressionReason() != Player.PLAYBACK_SUPPRESSION_REASON_NONE
                || (audioManager != null && audioManager.getMode() != AudioManager.MODE_NORMAL);
    }

    public void onBeforeSkip(long target, List<AdmarkSkipRange> ranges) {
        if (released) {
            return;
        }
        boolean enabled = enabled();
        AdmarkSkipPingLogic.State state = state();
        sound(logic.onSkip(target, new ArrayList<>(ranges), enabled, state, SystemClock.elapsedRealtime()));
        if (!allowed()) {
            sounds.stop();
        }
        schedule();
    }

    private AdmarkSkipPingLogic.State state() {
        return new AdmarkSkipPingLogic.State(player.isPlaying(), wantsToPlay(), casting(), focusBlocked(),
                player.getCurrentPosition());
    }

    private boolean allowed() {
        return enabled() && wantsToPlay() && !casting() && !focusBlocked();
    }

    private void check() {
        if (released) {
            return;
        }
        if (!allowed()) {
            logic.cancel();
            sounds.stop();
            handler.removeCallbacks(poll);
            return;
        }
        if (logic.isActive()) {
            sound(logic.poll(true, state(), SystemClock.elapsedRealtime()));
        }
        schedule();
    }

    private void schedule() {
        handler.removeCallbacks(poll);
        if (!released && logic.isActive()) {
            handler.postDelayed(poll, POLL_MS);
        }
    }

    private void sound(AdmarkSkipPingLogic.Sound sound) {
        if (sound == AdmarkSkipPingLogic.Sound.NONE) {
            return;
        }
        // Use the podcast's own audio attributes and never request separate audio focus.
        androidx.media3.common.AudioAttributes podcast = localPlayer.getAudioAttributes();
        android.media.AudioAttributes.Builder attributes = new android.media.AudioAttributes.Builder()
                .setUsage(podcast.usage)
                .setContentType(podcast.contentType)
                .setFlags(podcast.flags);
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            attributes.setAllowedCapturePolicy(podcast.allowedCapturePolicy);
        }
        sounds.play(sound, AdmarkPreferences.isSameSkipPing(), attributes.build(), localPlayer.getVolume());
    }

    public void reset() {
        handler.removeCallbacks(poll);
        logic.reset();
        sounds.stop();
    }

    public void release() {
        if (released) {
            return;
        }
        released = true;
        player.removeListener(listener);
        reset();
    }
}
