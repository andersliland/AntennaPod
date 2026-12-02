package de.danoeh.antennapod.net.admark;

import android.Manifest;
import android.app.ActivityManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;
import androidx.core.app.NotificationManagerCompat;
import de.danoeh.antennapod.model.feed.FeedItem;
import de.danoeh.antennapod.storage.preferences.AdmarkPreferences;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Prompts for "Sign in with Alto" when analysis or lookup hits an auth problem,
 * instead of only failing. In the foreground this launches the sign-in flow
 * immediately; otherwise a notification opens the same flow. After a successful
 * sign-in, {@link AdmarkService#retryPendingAuthFailures()} reruns the queued
 * episodes.
 */
public final class AdmarkAuthPrompt {
    private static final String TAG = "AdmarkAuthPrompt";
    static final String CHANNEL_ID = "admark_auth";
    private static final int NOTIFICATION_ID = 71001;
    private static final long DEBOUNCE_MS = 60_000L;
    private static final AtomicLong lastPromptElapsed = new AtomicLong(0);

    private AdmarkAuthPrompt() {
    }

    /**
     * Queue the episode (if any) and prompt for sign-in when {@code error} is an auth problem.
     */
    public static void consider(@Nullable Throwable error, @Nullable FeedItem item) {
        if (!AdmarkHttpException.isAuthProblem(error)) {
            return;
        }
        if (item != null && item.getId() > 0) {
            AdmarkPreferences.addPendingAuthItemId(item.getId());
        }
        prompt();
    }

    /**
     * Launch "Sign in with Alto" now (foreground) or via a notification (background).
     */
    public static void prompt() {
        Context context = AdmarkPreferences.getContext();
        if (context == null) {
            return;
        }
        long now = android.os.SystemClock.elapsedRealtime();
        long previous = lastPromptElapsed.get();
        if (now - previous < DEBOUNCE_MS && previous != 0) {
            return;
        }
        lastPromptElapsed.set(now);
        Handler handler = new Handler(Looper.getMainLooper());
        handler.post(() -> {
            if (isAppInForeground()) {
                AdmarkAuth.launchSignIn(context, false);
            } else {
                postNotification(context);
            }
        });
    }

    static void resetDebounceForTests() {
        lastPromptElapsed.set(0);
    }

    static boolean isAppInForeground() {
        ActivityManager.RunningAppProcessInfo info = new ActivityManager.RunningAppProcessInfo();
        ActivityManager.getMyMemoryState(info);
        return info.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
                || info.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE;
    }

    private static void postNotification(@NonNull Context context) {
        ensureChannel(context);
        Intent intent = AdmarkAuth.signInIntent(context, false);
        if (intent == null) {
            Log.w(TAG, "Cannot post sign-in notification: no Sign in with Alto activity");
            return;
        }
        PendingIntent pending = PendingIntent.getActivity(context, NOTIFICATION_ID, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(context.getApplicationInfo().icon)
                .setContentTitle("Sign in with Alto")
                .setContentText("AdMark needs you to sign in again to continue analysis.")
                .setStyle(new NotificationCompat.BigTextStyle()
                        .bigText("AdMark needs you to sign in again to continue analysis."))
                .setContentIntent(pending)
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_ERROR);
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, builder.build());
        } catch (SecurityException e) {
            Log.w(TAG, "Notification permission denied; sign in from Settings > admark", e);
        }
    }

    public static void cancelNotification() {
        Context context = AdmarkPreferences.getContext();
        if (context != null) {
            NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID);
        }
    }

    private static void ensureChannel(@NonNull Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager == null || manager.getNotificationChannel(CHANNEL_ID) != null) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(CHANNEL_ID,
                "AdMark sign-in", NotificationManager.IMPORTANCE_HIGH);
        channel.setDescription("Prompts you to Sign in with Alto when AdMark needs a session.");
        channel.setGroup("group_errors");
        manager.createNotificationChannel(channel);
    }
}
