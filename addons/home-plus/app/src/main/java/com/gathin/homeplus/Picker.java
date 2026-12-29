package com.gathin.homeplus;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.view.View;

import java.util.List;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/**
 * A small button at the bottom of the screensaver and the list that opens above it: the surahs with their numbers, or
 * the reciters. The surahs of the default list are marked "Default". CalendarDream passes it the remote's keys. Drawn in pixels of a 1920 x 1080 screen.
 */
final class Picker extends View {
    static final int WIDTH = 600, HEIGHT = 780;
    private static final int HINT = 44;
    private static final int ROW = 60, SHOWN = 10, BUTTON = 50, GAP = 12, PAD = 12;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Typeface medium, regular;
    private final Supplier<String> label;
    private final List<String> names, marks;   // marks: the number before each name; null for none
    private final IntSupplier current;
    private final java.util.function.IntPredicate tagged;   // the rows marked "Default"; null for a list without
    private final int fixed;                                 // the button's width; 0: as wide as its words
    private final float scale;
    private boolean focused, open;
    private int chosen, top;

    Picker(Context c, Supplier<String> label, List<String> names, List<String> marks, IntSupplier current,
           java.util.function.IntPredicate tagged, int fixed) {
        super(c);
        this.tagged = tagged;
        this.fixed = fixed;
        this.label = label;
        this.names = names;
        this.marks = marks;
        this.current = current;
        scale = c.getResources().getDisplayMetrics().widthPixels / 1920f;
        medium = c.getResources().getFont(R.font.outfit_medium);
        regular = c.getResources().getFont(R.font.outfit_regular);
        setContentDescription(marks == null ? "Reciter" : "Surahs");
    }

    boolean focused() {
        return focused;
    }

    boolean open() {
        return open;
    }

    /** The remote is on the button, or has left it; the list closes with it. */
    void focus(boolean on) {
        focused = on;
        if (!on) open = false;
        invalidate();
    }

    void open(boolean on) {
        open = on && !names.isEmpty();
        if (open) {   // closing keeps the row that was chosen, for whoever asks next
            chosen = Math.max(0, current.getAsInt());
            top = Math.max(0, Math.min(chosen - SHOWN / 2, names.size() - SHOWN));
        }
        invalidate();
    }

    void move(int by) {
        int n = names.size();
        chosen = Math.floorMod(chosen + by, n);
        // One more row stays in sight on each side, so that it shows the list goes on.
        if (chosen < top + 1) top = chosen - 1;
        if (chosen > top + SHOWN - 2) top = chosen - SHOWN + 2;
        top = Math.max(0, Math.min(top, n - SHOWN));
        invalidate();
    }

    int chosen() {
        return chosen;
    }

    private void box(Canvas c, float x, float y, float w, float h, float r, int colour, boolean edge) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(colour);
        c.drawRoundRect(x, y, x + w, y + h, r, r, p);
        if (!edge) return;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(4);
        p.setColor(0xFFF2B640);
        c.drawRoundRect(x + 2, y + 2, x + w - 2, y + h - 2, r - 2, r - 2, p);
        p.setStyle(Paint.Style.FILL);
    }

    private void text(Canvas c, String s, float x, float y, float size, int colour, Typeface font) {
        p.setTypeface(font);
        p.setTextSize(size);
        p.setColor(colour);
        c.drawText(s, x, y, p);
    }

    @Override
    protected void onDraw(Canvas c) {
        c.scale(scale, scale);
        float y = HEIGHT - BUTTON;
        String title = label.get();
        p.setTypeface(medium);
        p.setTextSize(26);
        p.setTextAlign(Paint.Align.LEFT);
        float wide = fixed > 0 ? fixed : p.measureText(title) + 75;
        box(c, 0, y, wide, BUTTON, 14, open ? 0xFF1FB5AE : 0xB3042A2E, focused && !open);
        text(c, title, 20, y + 34, 26, 0xFFFFFFFF, medium);
        Path arrow = new Path();   // up while closed: the list opens above
        float ax = wide - 30, ay = y + 25, d = open ? 1 : -1;
        arrow.moveTo(ax - 9, ay - 5 * d);
        arrow.lineTo(ax + 9, ay - 5 * d);
        arrow.lineTo(ax, ay + 6 * d);
        arrow.close();
        c.drawPath(arrow, p);
        if (!open) return;

        int rows = Math.min(SHOWN, names.size()), now = current.getAsInt();
        float below = tagged == null ? 0 : HINT;
        float h = rows * ROW + 2 * PAD + below, y0 = y - GAP - h, listWidth = marks == null ? 500 : 580;
        box(c, 0, y0, listWidth, h, 20, 0xF2052B2E, false);
        for (int i = 0; i < rows; i++) {
            int k = top + i;
            float ry = y0 + PAD + i * ROW;
            if (k == now || k == chosen) box(c, PAD, ry + 2, listWidth - 2 * PAD - 14, ROW - 4, 12, k == now ? 0xFF1FB5AE : 0xFF0E4A4E, k == chosen);
            if (marks != null) {
                p.setTextAlign(Paint.Align.RIGHT);
                text(c, marks.get(k), 76, ry + 41, 26, k == now ? 0xFFFFFFFF : 0xFFFFD98A, regular);
                p.setTextAlign(Paint.Align.LEFT);
            }
            text(c, names.get(k), marks == null ? 32 : 100, ry + 41, 30, 0xFFFFFFFF, medium);
            if (tagged != null && tagged.test(k)) {
                p.setTextAlign(Paint.Align.RIGHT);
                text(c, "Default", listWidth - 40, ry + 40, 24, k == now ? 0xFFFFFFFF : 0xFFFFD98A, regular);
                p.setTextAlign(Paint.Align.LEFT);
            }
        }
        if (tagged != null) text(c, "OK: play   ·   Right: add to Default or remove", PAD + 16, y0 + h - 20, 22, 0xCCFFFFFF, regular);
        if (names.size() <= rows) return;
        float track = h - 2 * PAD - below, bar = track * rows / names.size();
        box(c, listWidth - 17, y0 + PAD, 6, track, 3, 0x33FFFFFF, false);
        box(c, listWidth - 17, y0 + PAD + (track - bar) * top / (names.size() - rows), 6, bar, 3, 0xB3FFFFFF, false);
    }
}
