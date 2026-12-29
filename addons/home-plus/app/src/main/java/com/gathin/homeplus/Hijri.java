package com.gathin.homeplus;

import java.time.LocalDate;
import java.time.chrono.HijrahDate;
import java.time.temporal.ChronoField;
import java.time.temporal.ChronoUnit;

/**
 * Today's Islamic (Hijri) date under the date, and the Islamic day it is or the next one
 * coming. Offline, from Java's Umm al-Qura calendar; hijri_adjust shifts it by whole days where the local moon
 * sighting differs (India and Pakistan are often a day behind Saudi Arabia).
 */
final class Hijri {
    private static final String[] MONTHS = {"Muharram", "Safar", "Rabi al-Awwal", "Rabi al-Thani", "Jumada al-Ula",
            "Jumada al-Akhirah", "Rajab", "Sha'ban", "Ramadan", "Shawwal", "Dhu al-Qadah", "Dhu al-Hijjah"};

    /** {month, day, name}: the dates most families mark, in calendar order. */
    private static final Object[][] DAYS = {
            {1, 1, "Islamic New Year"},
            {1, 10, "Ashura"},
            {3, 12, "Mawlid an-Nabi"},
            {7, 27, "Isra and Mi'raj"},
            {8, 15, "Shab-e-Barat"},
            {9, 1, "Ramadan begins"},
            {9, 27, "Laylat al-Qadr"},
            {10, 1, "Eid al-Fitr"},
            {12, 8, "Hajj begins"},
            {12, 9, "Day of Arafah"},
            {12, 10, "Eid al-Adha"},
    };

    private static LocalDate cachedFor;
    private static String cachedDate, cachedEvent;

    private Hijri() {
    }

    /** "22 Jumada al-Ula 1448 AH". */
    static String today(int adjustDays) {
        refresh(adjustDays);
        return cachedDate;
    }

    /** "Today: Eid al-Fitr", "Tomorrow: Ashura", or "Next: Mawlid an-Nabi · Sat 16th Jan (in 41 days)". */
    static String event(int adjustDays) {
        refresh(adjustDays);
        return cachedEvent;
    }

    private static synchronized void refresh(int adjustDays) {
        LocalDate now = LocalDate.now();
        if (now.equals(cachedFor)) return;
        LocalDate shifted = now.plusDays(adjustDays);
        HijrahDate h;
        try {
            h = HijrahDate.from(shifted);
        } catch (RuntimeException outOfRange) {
            cachedFor = now;
            cachedDate = "";
            cachedEvent = "";
            return;
        }
        int m = h.get(ChronoField.MONTH_OF_YEAR), d = h.get(ChronoField.DAY_OF_MONTH), y = h.get(ChronoField.YEAR);
        cachedDate = d + " " + MONTHS[m - 1] + " " + y + " AH";
        cachedEvent = "";
        for (int ahead = 0; ahead <= 360; ahead++) {
            HijrahDate day = h.plus(ahead, ChronoUnit.DAYS);
            String name = name(day.get(ChronoField.MONTH_OF_YEAR), day.get(ChronoField.DAY_OF_MONTH));
            if (name == null) continue;
            if (ahead == 0) cachedEvent = "Today: " + name;
            else if (ahead == 1) cachedEvent = "Tomorrow: " + name;
            else cachedEvent = "Next: " + name + " · " + calendarDay(now.plusDays(ahead)) + " (in " + ahead + " days)";
            break;
        }
        cachedFor = now;
    }

    /** "Rajab" for 7. */
    static String monthName(int month) {
        return MONTHS[month - 1];
    }

    /** "Sat 16th Jan": the Gregorian day the Islamic date falls on (by the same calendar and adjustment). */
    static String calendarDay(LocalDate d) {
        int n = d.getDayOfMonth();
        String suffix = n >= 11 && n <= 13 ? "th" : n % 10 == 1 ? "st" : n % 10 == 2 ? "nd" : n % 10 == 3 ? "rd" : "th";
        String day = d.getDayOfWeek().getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.ENGLISH);
        String month = d.getMonth().getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.ENGLISH);
        return day + " " + n + suffix + " " + month;
    }

    private static String name(int month, int day) {
        for (Object[] e : DAYS) if ((int) e[0] == month && (int) e[1] == day) return (String) e[2];
        return null;
    }
}
