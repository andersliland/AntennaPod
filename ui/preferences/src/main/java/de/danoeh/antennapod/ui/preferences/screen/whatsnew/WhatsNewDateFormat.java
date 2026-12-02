package de.danoeh.antennapod.ui.preferences.screen.whatsnew;

import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class WhatsNewDateFormat {
    private static final TimeZone OSLO = TimeZone.getTimeZone("Europe/Oslo");
    private static final String[] WEEKDAYS = {"Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"};
    private static final String[] MONTHS = {
            "Jan", "Feb", "Mar", "Apr", "May", "Jun",
            "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"
    };
    private static final Pattern ISO = Pattern.compile(
            "^(\\d{4})-(\\d{2})-(\\d{2})[T ](\\d{2}):(\\d{2}):(\\d{2})(?:\\.\\d+)?"
                    + "(Z|[+-](\\d{2}):?(\\d{2}))?$");

    private WhatsNewDateFormat() {
    }

    public static String formatMergedAt(String iso) {
        Date date = parseIso(iso);
        if (date == null) {
            return iso == null ? "" : iso;
        }
        Calendar calendar = Calendar.getInstance(OSLO, Locale.US);
        calendar.setTime(date);
        return String.format(Locale.US, "%s %02d. %s %d %02d:%02d",
                WEEKDAYS[calendar.get(Calendar.DAY_OF_WEEK) - 1],
                calendar.get(Calendar.DAY_OF_MONTH),
                MONTHS[calendar.get(Calendar.MONTH)],
                calendar.get(Calendar.YEAR),
                calendar.get(Calendar.HOUR_OF_DAY),
                calendar.get(Calendar.MINUTE));
    }

    static Date parseIso(String iso) {
        if (iso == null) {
            return null;
        }
        Matcher matcher = ISO.matcher(iso.trim());
        if (!matcher.matches()) {
            return null;
        }
        int year = Integer.parseInt(matcher.group(1));
        int month = Integer.parseInt(matcher.group(2));
        int day = Integer.parseInt(matcher.group(3));
        int hour = Integer.parseInt(matcher.group(4));
        int minute = Integer.parseInt(matcher.group(5));
        int second = Integer.parseInt(matcher.group(6));
        int offsetMillis = 0;
        String zone = matcher.group(7);
        if (zone != null && !zone.equals("Z")) {
            int offsetHour = Integer.parseInt(matcher.group(8));
            int offsetMinute = Integer.parseInt(matcher.group(9));
            offsetMillis = (offsetHour * 60 + offsetMinute) * 60 * 1000;
            if (zone.charAt(0) == '-') {
                offsetMillis = -offsetMillis;
            }
        }
        Calendar calendar = Calendar.getInstance(TimeZone.getTimeZone("GMT"), Locale.US);
        calendar.setLenient(false);
        try {
            calendar.set(year, month - 1, day, hour, minute, second);
            calendar.set(Calendar.MILLISECOND, 0);
            return new Date(calendar.getTimeInMillis() - offsetMillis);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }
}
