package de.danoeh.antennapod.ui.preferences.screen.whatsnew;

import android.content.Context;
import android.util.Log;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class WhatsNewCatalog {
    private static final String TAG = "WhatsNewCatalog";
    private static final String ASSET_NAME = "whats_new.json";

    private WhatsNewCatalog() {
    }

    public static List<WhatsNewEntry> load(Context context) {
        try (InputStream input = context.getAssets().open(ASSET_NAME)) {
            return parse(readFully(input));
        } catch (IOException | JSONException exception) {
            Log.e(TAG, "Failed to load What's new catalog", exception);
            return Collections.emptyList();
        }
    }

    public static List<WhatsNewEntry> parse(String json) throws JSONException {
        JSONObject root = new JSONObject(json);
        JSONArray items = root.optJSONArray("entries");
        if (items == null) {
            return Collections.emptyList();
        }
        List<WhatsNewEntry> entries = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.getJSONObject(i);
            String id = item.optString("id", "").trim();
            String title = item.optString("title", "").trim();
            if (id.isEmpty() || title.isEmpty() || !seen.add(id)) {
                continue;
            }
            entries.add(new WhatsNewEntry(
                    id,
                    title,
                    item.optString("description", "").trim(),
                    item.optString("author", "").trim(),
                    item.optString("mergedAt", "").trim(),
                    item.optString("url", "").trim()));
        }
        return entries;
    }

    public static List<WhatsNewEntry> unseen(List<WhatsNewEntry> entries, Set<String> seenIds) {
        if (seenIds == null) {
            return Collections.emptyList();
        }
        List<WhatsNewEntry> unseen = new ArrayList<>();
        for (WhatsNewEntry entry : entries) {
            if (!seenIds.contains(entry.id)) {
                unseen.add(entry);
            }
        }
        return unseen;
    }

    private static String readFully(InputStream input) throws IOException {
        StringBuilder builder = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(input, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                builder.append(line).append('\n');
            }
        }
        return builder.toString();
    }
}
