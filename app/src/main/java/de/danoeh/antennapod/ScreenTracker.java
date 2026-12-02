package de.danoeh.antennapod;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;

import de.danoeh.antennapod.net.telemetry.Telemetry;

/**
 * FORK: telemetry. Anonymous screen views for OpenPanel: the class name of each resumed activity and
 * top-level fragment (e.g. "MainActivity", "QueueFragment"), never what the screen shows.
 * Repeats of the same screen are skipped. Telemetry drops them when usage statistics are off.
 */
class ScreenTracker implements Application.ActivityLifecycleCallbacks {
    private String lastScreen;

    private final FragmentManager.FragmentLifecycleCallbacks fragmentCallbacks =
            new FragmentManager.FragmentLifecycleCallbacks() {
                @Override
                public void onFragmentResumed(@NonNull FragmentManager fm, @NonNull Fragment fragment) {
                    if (fragment.getParentFragment() == null) {
                        screen(fragment.getClass().getSimpleName());
                    }
                }
            };

    private void screen(String name) {
        if (name.isEmpty() || name.equals(lastScreen)) {
            return;
        }
        lastScreen = name;
        Telemetry.screen(name);
    }

    @Override
    public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle savedInstanceState) {
        if (activity instanceof FragmentActivity) {
            ((FragmentActivity) activity).getSupportFragmentManager()
                    .registerFragmentLifecycleCallbacks(fragmentCallbacks, false);
        }
    }

    @Override
    public void onActivityResumed(@NonNull Activity activity) {
        screen(activity.getClass().getSimpleName());
    }

    @Override
    public void onActivityStarted(@NonNull Activity activity) {
    }

    @Override
    public void onActivityPaused(@NonNull Activity activity) {
    }

    @Override
    public void onActivityStopped(@NonNull Activity activity) {
    }

    @Override
    public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle outState) {
    }

    @Override
    public void onActivityDestroyed(@NonNull Activity activity) {
    }
}
