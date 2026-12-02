package de.danoeh.antennapod.ui.preferences.screen.whatsnew;

public class WhatsNewEntry {
    public final String id;
    public final String title;
    public final String description;
    public final String author;
    public final String mergedAt;
    public final String url;

    public WhatsNewEntry(String id, String title, String description, String author,
                         String mergedAt, String url) {
        this.id = id;
        this.title = title;
        this.description = description;
        this.author = author;
        this.mergedAt = mergedAt;
        this.url = url;
    }
}
