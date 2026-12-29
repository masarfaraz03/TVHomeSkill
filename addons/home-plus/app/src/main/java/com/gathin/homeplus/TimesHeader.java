package com.gathin.homeplus;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.View;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.chrono.HijrahDate;
import java.time.format.TextStyle;
import java.time.temporal.ChronoField;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The line on top of CalendarDream: the month with its Islamic months, then the adhan and iqama time of each prayer
 * and the Jumu'ah times. Over the photos and for the current month the adhan times are today's; another month shows
 * its first and last day's. Drawn in pixels of a 1920 x 1080 screen.
 */
final class TimesHeader extends View {
    static final float HEIGHT = 132;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Typeface regular, medium;
    private MasjidTimes times;
    private YearMonth month = YearMonth.now();
    private boolean photo = true;
    private int adjust;

    TimesHeader(Context c) {
        super(c);
        regular = c.getResources().getFont(R.font.outfit_regular);
        medium = c.getResources().getFont(R.font.outfit_medium);
    }

    void show(MasjidTimes t, YearMonth m, boolean overPhoto, int hijriAdjust) {
        times = t;
        month = m;
        photo = overPhoto;
        adjust = hijriAdjust;
        invalidate();
    }

    private float text(Canvas c, String s, float x, float y, float size, float room, int colour, Typeface f) {
        p.setTypeface(f);
        p.setTextSize(size);
        float w = p.measureText(s);
        if (w > room) p.setTextSize(size * room / w);
        p.setColor(colour);
        c.drawText(s, x, y, p);
        return Math.min(w, room);
    }

    private String islamic() {
        HijrahDate a = HijrahDate.from(month.atDay(1).plusDays(adjust)), b = HijrahDate.from(month.atEndOfMonth().plusDays(adjust));
        List<String> names = new ArrayList<>();
        for (int k = 1; k <= month.lengthOfMonth(); k++) {
            String n = Hijri.monthName(HijrahDate.from(month.atDay(k).plusDays(adjust)).get(ChronoField.MONTH_OF_YEAR));
            if (!names.contains(n)) names.add(n);
        }
        int y = a.get(ChronoField.YEAR), z = b.get(ChronoField.YEAR);
        return String.join(" – ", names) + "  " + y + (y == z ? "" : "–" + z) + " AH";
    }

    /** A month's iqama times for a prayer: "4:15 (1–15)", "4:30 (16–31)", or just "6:30". */
    private List<String> iqamas(int prayer) {
        List<String> out = new ArrayList<>();
        int n = month.lengthOfMonth(), from = 1;
        for (int k = 1; k <= n; k++) {
            int now = times.iqama(month.atDay(k), prayer);
            if (k < n && times.iqama(month.atDay(k + 1), prayer) == now) continue;
            out.add(MasjidTimes.clock(now) + (from == 1 && k == n ? "" : from == k ? " (" + k + ")" : " (" + from + "–" + k + ")"));
            from = k + 1;
        }
        return out;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (times == null) return;
        float s = getResources().getDisplayMetrics().widthPixels / 1920f;
        canvas.save();
        canvas.scale(s, s);
        float w = getWidth() / s;
        LocalDate today = LocalDate.now();
        boolean current = YearMonth.from(today).equals(month);
        if (photo) p.setShadowLayer(8, 0, 2, 0xE0000000);
        else {
            p.clearShadowLayer();
            canvas.drawColor(0xFF0A5F5D);
        }
        text(canvas, month.getMonth().getDisplayName(TextStyle.FULL, Locale.ENGLISH) + " " + month.getYear(), 28, 66, 52, 450, 0xFFFFFFFF, medium);
        text(canvas, islamic(), 30, 106, 25, 450, 0xFFD3F5F1, regular);
        if (MasjidTimes.unset) {
            text(canvas, "Prayer times: set your location on Home", 540, 80, 34, w - 560, 0xFFFFD98A, medium);
            canvas.restore();
            return;
        }
        boolean iqama = !MasjidTimes.calculated;

        float x = 520, label = 96, cw = (w - x - label - 10) / (iqama ? 6 : 5);
        text(canvas, "Adhan", x, 77, 24, label - 8, 0xFFFFD98A, medium);
        if (iqama) text(canvas, "Iqama", x, 113, 24, label - 8, 0xFFFFD98A, medium);
        if (current) text(canvas, "Today", x, 34, 22, label - 8, 0xFFB4E9E4, regular);
        for (int i = 0; i < (iqama ? 6 : 5); i++) {
            float cx = x + label + i * cw, room = cw - 14;
            text(canvas, i == 5 ? "Jumu'ah" : MasjidTimes.PRAYERS[i], cx, 34, 23, room, 0xFFB4E9E4, regular);
            if (i == 5) {
                jumuah(canvas, cx, room, today);
                continue;
            }
            String adhan = current ? MasjidTimes.clock(times.adhan(today, i))
                    : MasjidTimes.clock(times.adhan(month.atDay(1), i)) + " – " + MasjidTimes.clock(times.adhan(month.atEndOfMonth(), i));
            text(canvas, adhan, cx, 77, current ? 34 : 28, room, 0xFFFFFFFF, medium);
            if (!iqama) continue;
            List<String> q = photo && current ? null : iqamas(i);
            if (q != null && i == 3 && times.maghribSevenAfter(month)) {   // it moves with the sun, day by day
                text(canvas, "7 min after", cx, 113, 28, room, 0xFFFFFFFF, medium);
                continue;
            }
            if (q == null) text(canvas, MasjidTimes.clock(times.iqama(today, i)), cx, 113, 34, room, 0xFFFFFFFF, medium);
            else if (q.size() == 1) text(canvas, q.get(0), cx, 113, current ? 34 : 28, room, 0xFFFFFFFF, medium);
            else {
                float line = q.size() == 2 ? 23 : 18, y = q.size() == 2 ? 102 : 92;
                for (String one : q) {
                    text(canvas, one, cx, y, line, room, 0xFFFFFFFF, medium);
                    y += line;
                }
            }
        }
        canvas.restore();
    }

    private void jumuah(Canvas c, float x, float room, LocalDate today) {
        String[] a = MasjidTimes.jumuah(month.atDay(1)), b = MasjidTimes.jumuah(month.atEndOfMonth());
        if (a[0].equals(b[0]) || photo) {
            String[] j = photo ? MasjidTimes.jumuah(today) : a;
            text(c, "1st  " + j[0], x, 77, 30, room, 0xFFFFFFFF, medium);
            text(c, "2nd  " + j[1], x, 113, 30, room, 0xFFFFFFFF, medium);
            return;
        }
        int change = 1;
        while (MasjidTimes.jumuah(month.atDay(change))[0].equals(a[0])) change++;
        text(c, a[0] + " & " + a[1] + " (1–" + (change - 1) + ")", x, 77, 19, room, 0xFFFFFFFF, medium);
        text(c, b[0] + " & " + b[1] + " (" + change + "–" + month.lengthOfMonth() + ")", x, 113, 19, room, 0xFFFFFFFF, medium);
    }
}
