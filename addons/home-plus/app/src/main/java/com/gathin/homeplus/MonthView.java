package com.gathin.homeplus;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.View;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.chrono.HijrahDate;
import java.time.temporal.ChronoField;

/**
 * One month, Sunday to Saturday: each day's date and Islamic date, large, today marked, Ramadan and the main Islamic
 * days shaded and named, and the Jumu'ah times on Fridays. No other times. Drawn in pixels of a 1920 x 1080 screen.
 */
final class MonthView extends View {
    private static final String[] WEEK = {"Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday"};
    private static final float HEAD = 44, NOTE = 44;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Typeface regular, medium;
    private YearMonth month = YearMonth.now();
    private int hijriAdjust;
    private String note = "";

    MonthView(Context c) {
        super(c);
        regular = c.getResources().getFont(R.font.outfit_regular);
        medium = c.getResources().getFont(R.font.outfit_medium);
    }

    void show(YearMonth m, int adjust, String noteLine) {
        month = m;
        hijriAdjust = adjust;
        note = noteLine;
        invalidate();
    }

    private void text(Canvas c, String s, float x, float y, float size, int colour, Typeface f, Paint.Align a) {
        p.setTypeface(f);
        p.setTextSize(size);
        p.setColor(colour);
        p.setTextAlign(a);
        c.drawText(s, x, y, p);
    }

    /** The day's name if it is one of the calendar's marked days. */
    private static String event(int m, int d) {
        if (m == 9 && d == 1) return "Ramadan begins";
        if (m == 9) {
            // A night comes before its day: the odd nights of the last ten begin on the evening of an even day.
            if (d >= 20 && d <= 28 && d % 2 == 0) return "Possible Qadr tonight";
            return d > 20 ? "Last 10 nights" : "Ramadan";
        }
        if (m == 8 && d == 14) return "Shab-e-Barat tonight";   // the night of the 14th to the 15th
        return Hijri.name(m, d);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float s = getResources().getDisplayMetrics().widthPixels / 1920f;
        canvas.save();
        canvas.scale(s, s);
        float w = getWidth() / s, h = getHeight() / s, cw = w / 7;
        int first = month.atDay(1).getDayOfWeek().getValue() % 7, n = month.lengthOfMonth(), rows = (first + n + 6) / 7;
        float ch = (h - HEAD - NOTE) / rows;
        canvas.drawColor(0xFFFFFFFF);
        p.setColor(0xFF0D8A86);
        canvas.drawRect(0, 0, w, HEAD, p);
        for (int i = 0; i < 7; i++) text(canvas, WEEK[i], cw * (i + 0.5f), 31, 26, 0xFFFFFFFF, medium, Paint.Align.CENTER);
        LocalDate today = LocalDate.now();
        for (int i = 0; i < rows * 7; i++) {
            float x = i % 7 * cw, y = HEAD + i / 7 * ch;
            int k = i - first + 1;
            if (k < 1 || k > n) {
                p.setColor(0xFFEEF7F6);
                canvas.drawRect(x, y, x + cw, y + ch, p);
                continue;
            }
            LocalDate d = month.atDay(k);
            boolean friday = d.getDayOfWeek() == DayOfWeek.FRIDAY, now = d.equals(today);
            HijrahDate hd = HijrahDate.from(d.plusDays(hijriAdjust));
            int hm = hd.get(ChronoField.MONTH_OF_YEAR), hk = hd.get(ChronoField.DAY_OF_MONTH);
            String event = event(hm, hk);
            boolean big = event != null && !event.equals("Ramadan");
            if (now || event != null || friday) {
                p.setColor(now ? 0xFF0D8A86 : big ? 0xFFFFE3A6 : event != null ? 0xFFFFF5DC : 0xFFE1F3F1);
                canvas.drawRect(x, y, x + cw, y + ch, p);
            }
            float date = Math.min(98, ch * 0.56f);
            text(canvas, String.valueOf(k), x + 18, y + 10 + date * 0.78f, date, now ? 0xFFFFFFFF : 0xFF0B6B68, medium, Paint.Align.LEFT);
            String hijri = hk == 1 || k == 1 ? hk + " " + Hijri.monthName(hm) : String.valueOf(hk);
            float hs = Math.min(38, ch * 0.25f);
            p.setTypeface(medium);
            p.setTextSize(hs);
            // Beside the date when it is a number; a month's name needs the line below on narrow dates.
            p.setTextSize(date);
            float taken = friday || event != null ? p.measureText(String.valueOf(k)) + 14 : 0;
            p.setTextSize(hs);
            float room = cw - 36 - taken, width = p.measureText(hijri);
            if (width > room) hs *= room / width;
            float line = y + ch - 14;
            text(canvas, hijri, x + cw - 16, friday || event != null ? line - hs * 0.95f : line, hs, now ? 0xFFFFE2A0 : 0xFFA0660C, medium, Paint.Align.RIGHT);
            if (friday && !big && MasjidTimes.jumuah(d) != null) {
                String[] j = MasjidTimes.jumuah(d);
                fit(canvas, "Jumu'ah " + j[0] + " & " + j[1], x + cw - 16, line, 25, cw - 30, now ? 0xFFFFFFFF : 0xFF0B6B68);
            } else if (event != null) {
                fit(canvas, event, x + cw - 16, line, 25, cw - 30, now ? 0xFFFFFFFF : 0xFF7A4A00);
            }
            if (friday && big && MasjidTimes.jumuah(d) != null) {
                String[] j = MasjidTimes.jumuah(d);
                fit(canvas, "Jumu'ah " + j[0] + " & " + j[1], x + cw - 16, y + 32, 20, cw - 130, now ? 0xFFFFFFFF : 0xFF0B6B68);
            }
            if (now) text(canvas, "TODAY", x + cw - 16, y + 36, 22, 0xFFFFE2A0, medium, Paint.Align.RIGHT);
        }
        p.setColor(0xFFB5DBD8);
        p.setStrokeWidth(1.5f);
        for (int i = 1; i < 7; i++) canvas.drawLine(i * cw, HEAD, i * cw, h - NOTE, p);
        for (int i = 1; i <= rows; i++) canvas.drawLine(0, HEAD + i * ch, w, HEAD + i * ch, p);
        if (YearMonth.from(today).equals(month)) {
            int i = first + today.getDayOfMonth() - 1;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(6);
            p.setColor(0xFFF2B640);
            canvas.drawRect(i % 7 * cw + 3, HEAD + i / 7 * ch + 3, (i % 7 + 1) * cw - 3, HEAD + (i / 7 + 1) * ch - 3, p);
            p.setStyle(Paint.Style.FILL);
        }
        fit(canvas, note, w - 20, h - 14, 23, w - 40, 0xFF24565A);
        canvas.restore();
    }

    private void fit(Canvas c, String s, float right, float y, float size, float room, int colour) {
        p.setTypeface(regular);
        p.setTextSize(size);
        float width = p.measureText(s);
        text(c, s, right, y, width > room ? size * room / width : size, colour, medium, Paint.Align.RIGHT);
    }
}
