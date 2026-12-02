package de.danoeh.antennapod.ui.preferences.screen.whatsnew;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

public class WhatsNewSeenStore {
    private static final String PREFS_NAME = "WhatsNewPrefs";
    private static final String KEY_SEEN_IDS = "seen_ids";
    private static final String KEY_SUPPRESS = "suppress";

    private final SharedPreferences preferences;

    public WhatsNewSeenStore(Context context) {
        preferences = context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public Set<String> getSeenIds() {
        Set<String> stored = preferences.getStringSet(KEY_SEEN_IDS, null);
        if (stored == null) {
            return new HashSet<>();
        }
        return new HashSet<>(stored);
    }

    public void markSeen(Collection<String> ids) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        Set<String> next = getSeenIds();
        next.addAll(ids);
        preferences.edit().putStringSet(KEY_SEEN_IDS, next).apply();
    }

    public boolean isSuppressed() {
        return preferences.getBoolean(KEY_SUPPRESS, false);
    }

    public void setSuppressed(boolean suppressed) {
        preferences.edit().putBoolean(KEY_SUPPRESS, suppressed).commit();
    }
}
