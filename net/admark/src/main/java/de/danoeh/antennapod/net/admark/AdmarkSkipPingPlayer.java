package de.danoeh.antennapod.net.admark;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.Nullable;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;

/** Plays the bundled AdMark pings on the podcast's media audio stream. */
public final class AdmarkSkipPingPlayer {
    private static final String TAG = "AdmarkSkipPing";
    private static final float VOLUME = 0.25f;
    private static final int SAMPLE_RATE = 22050;
    private static final int WAV_HEADER_BYTES = 44;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Context context;
    @Nullable
    private AudioTrack track;

    public AdmarkSkipPingPlayer(Context context) {
        this.context = context.getApplicationContext();
    }

    public void play(AdmarkSkipPingLogic.Sound sound, boolean samePing, AudioAttributes attributes,
                     float podcastVolume) {
        stop();
        int resource = AdmarkSkipPingLogic.assetFor(sound, samePing) == AdmarkSkipPingLogic.Sound.START
                ? R.raw.admark_skip_start : R.raw.admark_skip_end;
        try (InputStream input = context.getResources().openRawResource(resource)) {
            byte[] wav;
            try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[4096];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    out.write(buffer, 0, count);
                }
                wav = out.toByteArray();
            }
            byte[] pcm = Arrays.copyOfRange(wav, WAV_HEADER_BYTES, wav.length);
            AudioTrack.Builder builder = new AudioTrack.Builder()
                    .setAudioAttributes(attributes)
                    .setAudioFormat(new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build())
                    .setBufferSizeInBytes(pcm.length)
                    .setTransferMode(AudioTrack.MODE_STATIC);
            AudioTrack next = builder.build();
            track = next;
            int written = next.write(pcm, 0, pcm.length);
            if (written != pcm.length) {
                throw new IOException("Wrote " + written + " of " + pcm.length + " ping audio bytes");
            }
            next.setVolume(VOLUME * Math.max(0f, Math.min(1f, podcastVolume)));
            next.play();
            long durationMs = pcm.length * 1000L / (SAMPLE_RATE * 2L);
            handler.postDelayed(() -> {
                if (track == next) {
                    stop();
                }
            }, durationMs + 250L);
        } catch (IOException | RuntimeException e) {
            Log.e(TAG, "Could not play AdMark " + sound + " ping", e);
            stop();
        }
    }

    public void stop() {
        handler.removeCallbacksAndMessages(null);
        AudioTrack current = track;
        track = null;
        if (current != null) {
            try {
                current.pause();
            } catch (IllegalStateException e) {
                Log.d(TAG, "Could not pause AdMark ping", e);
            }
            current.release();
        }
    }
}
