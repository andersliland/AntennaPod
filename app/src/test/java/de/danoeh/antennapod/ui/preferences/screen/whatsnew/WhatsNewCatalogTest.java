package de.danoeh.antennapod.ui.preferences.screen.whatsnew;

import org.json.JSONException;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
public class WhatsNewCatalogTest {

    @Test
    public void parseReadsEntriesAndSkipsDuplicates() throws JSONException {
        String json = "{"
                + "\"entries\":["
                + "{\"id\":\"pr-16\",\"title\":\"Sign in prompt\",\"description\":\"Opens Alto\","
                + "\"author\":\"Anders Liland\",\"mergedAt\":\"2026-12-02T06:44:01Z\","
                + "\"url\":\"https://github.com/andersliland/AntennaPod/pull/16\"},"
                + "{\"id\":\"pr-16\",\"title\":\"duplicate\"},"
                + "{\"id\":\"\",\"title\":\"missing id\"},"
                + "{\"id\":\"pr-12\",\"title\":\"Refresh immediately\"}"
                + "]}";
        List<WhatsNewEntry> entries = WhatsNewCatalog.parse(json);
        assertEquals(2, entries.size());
        assertEquals("pr-16", entries.get(0).id);
        assertEquals("Sign in prompt", entries.get(0).title);
        assertEquals("Opens Alto", entries.get(0).description);
        assertEquals("Anders Liland", entries.get(0).author);
        assertEquals("2026-12-02T06:44:01Z", entries.get(0).mergedAt);
        assertEquals("https://github.com/andersliland/AntennaPod/pull/16", entries.get(0).url);
        assertEquals("pr-12", entries.get(1).id);
    }

    @Test
    public void unseenReturnsOnlyNewEntriesInCatalogOrder() throws JSONException {
        List<WhatsNewEntry> entries = WhatsNewCatalog.parse("{"
                + "\"entries\":["
                + "{\"id\":\"pr-16\",\"title\":\"Newer\"},"
                + "{\"id\":\"pr-12\",\"title\":\"Older\"}"
                + "]}");
        List<WhatsNewEntry> unseen = WhatsNewCatalog.unseen(
                entries, new HashSet<>(Arrays.asList("pr-12")));
        assertEquals(1, unseen.size());
        assertEquals("pr-16", unseen.get(0).id);
    }

    @Test
    public void unseenIsEmptyUntilSeenIdsAreLoaded() throws JSONException {
        List<WhatsNewEntry> entries = WhatsNewCatalog.parse(
                "{\"entries\":[{\"id\":\"pr-16\",\"title\":\"Newer\"}]}");
        assertTrue(WhatsNewCatalog.unseen(entries, null).isEmpty());
    }
}
