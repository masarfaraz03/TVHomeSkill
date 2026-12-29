package com.gathin.homeinfo;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.util.Log;
import android.view.View;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

/**
 * The learning guide inside the adhan panel. It follows the recording that is playing: the phrase being called
 * (Arabic, transliteration, meaning), how high the voice is (high, normal, low) as a moving line, and how the phrase
 * is given.
 *
 * Two things are kept apart on purpose. The line is this muezzin's melody, measured from the recording
 * (assets/guide_*.json: phrase times and pitch every 0.1 s, the three levels being equal thirds of the recording's own
 * range); melody differs between muezzins and is no rule. The "How to give it" line holds what the fiqh sources teach:
 * islamqa.info 21376 (wording), 489254 (measured pace, a breath after each phrase), 10523 (lengthening), 154777
 * (turning right and left); islamweb.net fatwa 281743 (takbirs in pairs or one by one); islamqa.org 153957 (15 phrases, qiblah, fingers in the ears).
 */
final class AdhanGuide extends View {
    private static final int HIGH = 0xFFFF9B7A, NORMAL = 0xFFE9C46A, LOW = 0xFF7CC4E8;
    private static final int WHITE = 0xFFFFFFFF, SOFT = 0xFFB9C7C0, INK = 0xFF0B1A14;
    /** The size the panel is drawn for, in dp; it is scaled to the window. */
    static final int WIDTH = 640, HEIGHT = 360;
    /** The caller's column on the right. */
    static final int COLUMN = 184;
    /**
     * The caller's pictures (tools/adhan_boy.py): his body, his hands (over the head), and a sheet of heads: a row for
     * each turn from full right to full left (his own; he faces the viewer, so his right is on the viewer's left), a
     * column for each mouth, closed (0) to wide open. The numbers are the script's: the head's box in the body picture.
     */
    private static final int MOUTHS = 8, TURNS = 3;
    private static final float HEAD_L = 134 / 552f, HEAD_R = 418 / 552f, HEAD_T = 6 / 1110f, HEAD_B = 482 / 1110f;
    private final Bitmap body, hands, heads;

    /** One called phrase of the recording, a to b in seconds. */
    private static final class Phrase {
        char kind;
        int n, of;
        double a, b;
        float[] y;      // 0 lowest to 1 highest, -1 where the voice is silent
        String level;   // L, N, H or . for each 0.1 s
    }

    private final Phrase[] phrases;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d;
    private boolean broken;
    /** How open the caller's mouth is drawn, easing towards the measured voice. */
    private float mouth;

    /** The guide for a recording, or null when there is none (another recording is bundled) or it cannot be read. */
    static AdhanGuide create(Context c, String recording) {
        if (recording == null) return null;
        try (InputStream in = c.getAssets().open("guide_" + recording + ".json")) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            JSONArray list = new JSONObject(out.toString("UTF-8")).getJSONArray("phrases");
            Phrase[] all = new Phrase[list.length()];
            for (int i = 0; i < all.length; i++) {
                JSONObject o = list.getJSONObject(i);
                Phrase f = all[i] = new Phrase();
                f.kind = o.getString("k").charAt(0);
                f.n = o.getInt("n");
                f.of = o.getInt("of");
                f.a = o.getDouble("a");
                f.b = o.getDouble("b");
                f.level = o.getString("l");
                JSONArray y = o.getJSONArray("y");
                f.y = new float[y.length()];
                for (int j = 0; j < f.y.length; j++) f.y[j] = (float) y.getDouble(j);
            }
            return all.length == 0 ? null : new AdhanGuide(c, all);
        } catch (Exception none) {
            return null;
        }
    }

    private AdhanGuide(Context c, Phrase[] all) {
        super(c);
        phrases = all;
        d = getResources().getDisplayMetrics().density;
        setFocusable(false);
        body = picture(R.drawable.adhan_boy_body);
        hands = picture(R.drawable.adhan_boy_hands);
        heads = picture(R.drawable.adhan_boy_heads);
    }

    private Bitmap picture(int id) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inScaled = false;
        return BitmapFactory.decodeResource(getResources(), id, o);
    }

    /**
     * How far his head is turned at a moment: -1 full to his right (for ḥayya ʿala ṣ-ṣalāh), 1 full to his left (for ḥayya
     * ʿala l-falāḥ), 0 to the front. He is turned as the words begin and comes back to the front in the pause after them.
     */
    private float turn(double t) {
        for (Phrase f : phrases) {
            if (f.kind != 'H' && f.kind != 'F') continue;
            if (t < f.a - 0.4 || t > f.b + 0.5) continue;
            double in = Math.min(1, (t - (f.a - 0.4)) / 0.5), out = Math.min(1, (f.b + 0.5 - t) / 0.5);
            double v = Math.max(0, Math.min(in, out));
            v = v * v * (3 - 2 * v);
            return (float) (f.kind == 'H' ? -v : v);
        }
        return 0;
    }

    private static String arabic(char k) {
        switch (k) {
            case 'S': return "أَشْهَدُ أَنْ لَا إِلٰهَ إِلَّا اللّٰهُ";
            case 'R': return "أَشْهَدُ أَنَّ مُحَمَّدًا رَسُولُ اللّٰهِ";
            case 'H': return "حَيَّ عَلَى الصَّلَاةِ";
            case 'F': return "حَيَّ عَلَى الْفَلَاحِ";
            case 'N': return "الصَّلَاةُ خَيْرٌ مِنَ النَّوْمِ";
            case 'L': return "لَا إِلٰهَ إِلَّا اللّٰهُ";
            default: return "اللّٰهُ أَكْبَرُ اللّٰهُ أَكْبَرُ";
        }
    }

    private static String latin(char k) {
        switch (k) {
            case 'S': return "Ash-hadu an lā ilāha illa-llāh";
            case 'R': return "Ash-hadu anna Muḥammadan rasūlu-llāh";
            case 'H': return "Ḥayya ʿala ṣ-ṣalāh";
            case 'F': return "Ḥayya ʿala l-falāḥ";
            case 'N': return "Aṣ-ṣalātu khayrun mina n-nawm";
            case 'L': return "Lā ilāha illa-llāh";
            default: return "Allāhu akbar, Allāhu akbar";
        }
    }

    private static String meaning(char k) {
        switch (k) {
            case 'S': return "I bear witness that there is no god but Allah";
            case 'R': return "I bear witness that Muhammad is the Messenger of Allah";
            case 'H': return "Come to prayer";
            case 'F': return "Come to success";
            case 'N': return "Prayer is better than sleep";
            case 'L': return "There is no god but Allah";
            default: return "Allah is the Greatest";
        }
    }

    private static String rule(char k) {
        switch (k) {
            case 'S':
            case 'R': return "Say it twice, clearly, with a breath after each.";
            case 'H': return "Turn your face to the RIGHT, feet still. Say it twice.";
            case 'F': return "Turn your face to the LEFT, feet still. Say it twice.";
            case 'N': return "Only in the Fajr Azaan. Say it twice.";
            case 'L': return "Say it once. This ends the Azaan.";
            default: return "Say the two together, then take a breath.";
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        if (broken) return;
        try {
            float k = Math.min(getWidth() / (WIDTH * d), getHeight() / (HEIGHT * d));
            c.save();
            c.scale(k, k);
            paint(c, Math.max(0, AdhanService.positionMs()) / 1000.0);
            c.restore();
            postInvalidateDelayed(33);
        } catch (RuntimeException e) {
            // The adhan plays in this same process: a drawing fault must never cut it off.
            broken = true;
            Log.e(Fetch.TAG, "adhan guide stopped", e);
        }
    }

    private void paint(Canvas c, double t) {
        int i = 0;
        while (i < phrases.length - 1 && t >= phrases[i].b) i++;
        Phrase f = phrases[i];
        boolean over = t >= f.b;
        boolean pause = t < f.a && !over;
        // The caller stands in a column on the right, full height; everything else is left of him.
        float full = WIDTH * d, x = 22 * d, w = full - (COLUMN + 18) * d, cx = (x + w) / 2, wide = w - x;
        int at = (int) Math.floor((t - f.a) * 10);
        char now = pause || over || at < 0 || at >= f.level.length() ? '.' : f.level.charAt(at);
        int active = now == 'H' ? 0 : now == 'N' ? 1 : now == 'L' ? 2 : -1;

        // Progress: one bar for each phrase.
        float step = wide / phrases.length;
        for (int k = 0; k < phrases.length; k++) {
            double done = Math.max(0, Math.min(1, (t - phrases[k].a) / (phrases[k].b - phrases[k].a)));
            float l = x + k * step + 1.5f * d, r = x + (k + 1) * step - 1.5f * d;
            bar(c, l, 52 * d, r, 57 * d, 2.5f * d, 0x33FFFFFF);
            if (done > 0) bar(c, l, 52 * d, l + (float) done * (r - l), 57 * d, 2.5f * d, NORMAL);
        }

        fit(c, arabic(f.kind), cx, 115 * d, 50, wide, WHITE, false);
        fit(c, latin(f.kind), cx, 150 * d, 25, wide, NORMAL, true);
        fit(c, meaning(f.kind) + (f.of == 2 ? (f.n == 1 ? "  ·  1st of 2" : "  ·  2nd of 2") : "  ·  once"),
                cx, 170 * d, 15, wide, SOFT, false);

        // The melody: three bands, high on top; the lit one is where the voice is now.
        float left = x + 112 * d, right = w, top = 180 * d, bottom = 310 * d, band = (bottom - top) / 3;
        String[] names = {"HIGH", "NORMAL", "LOW"};
        int[] colours = {HIGH, NORMAL, LOW};
        for (int b = 0; b < 3; b++) {
            float mid = top + (b + 0.5f) * band;
            boolean lit = b == active;
            bar(c, x, top + b * band + 1.5f * d, right, top + (b + 1) * band - 1.5f * d, 9 * d,
                    (colours[b] & 0xFFFFFF) | (lit ? 0x66000000 : 0x1C000000));
            arrow(c, b, x + 16 * d, mid, 8 * d, colours[b]);
            text(c, names[b], x + 31 * d, mid + 6 * d, 17, lit ? WHITE : colours[b], Paint.Align.LEFT, true);
        }
        int n = f.y.length;
        float x0 = left + 12 * d, x1 = right - 14 * d, pad = 9 * d;
        Path line = new Path();
        boolean open = false;
        for (int k = 0; k < n; k++) {
            float v = smooth(f.y, k);
            if (v < 0) {
                open = false;
                continue;
            }
            float px = x0 + (x1 - x0) * k / n, py = y(v, top + pad, bottom - pad);
            if (open) line.lineTo(px, py);
            else line.moveTo(px, py);
            open = true;
        }
        float a = top + band, b2 = bottom - band, h = bottom - top;
        p.setShader(new LinearGradient(0, top, 0, bottom, new int[] {HIGH, HIGH, NORMAL, NORMAL, LOW, LOW},
                new float[] {0, (a - top) / h, (a - top) / h, (b2 - top) / h, (b2 - top) / h, 1}, Shader.TileMode.CLAMP));
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeWidth(5 * d);
        p.setAlpha(110);
        c.drawPath(line, p);
        float where = pause ? 0 : over ? 1 : (float) Math.min(1, (t - f.a) * 10 / n);
        float dot = x0 + (x1 - x0) * where;
        if (where > 0) {
            c.save();
            c.clipRect(0, top, dot, bottom);
            p.setAlpha(255);
            p.setStrokeWidth(8 * d);
            c.drawPath(line, p);
            c.restore();
        }
        p.setShader(null);
        p.setAlpha(255);
        if (active >= 0) {
            float v = Math.max(0, smooth(f.y, at)), v2 = at + 1 < n ? smooth(f.y, at + 1) : v;
            if (v2 >= 0) v += (v2 - v) * (float) ((t - f.a) * 10 - at);
            float yy = y(v, top + pad, bottom - pad);
            p.setStyle(Paint.Style.FILL);
            p.setColor((colours[active] & 0xFFFFFF) | 0x55000000);
            c.drawCircle(dot, yy, 18 * d, p);
            p.setColor(WHITE);
            c.drawCircle(dot, yy, 11 * d, p);
            p.setColor(colours[active]);
            c.drawCircle(dot, yy, 7 * d, p);
        }

        // The caller: his mouth opens with the voice, wider the higher it goes, and closes in the pauses.
        float sx = full - COLUMN * d, mid = (sx + full) / 2, foot = HEIGHT * d, strip = foot - 38 * d;
        int glow = active >= 0 ? colours[active] : 0xFF3A5247;
        float target = active < 0 ? 0 : 0.2f + 0.8f * Math.max(0, smooth(f.y, at));
        mouth += (target - mouth) * 0.4f;
        c.save();
        Path frame = new Path();
        float r = 24 * d;
        frame.addRoundRect(new RectF(sx, 0, full, foot), new float[] {0, 0, r, r, r, r, 0, 0}, Path.Direction.CW);
        c.clipPath(frame);
        c.drawColor(glow);
        p.setStyle(Paint.Style.FILL);
        p.setShader(new RadialGradient(mid, 110 * d, 190 * d, 0x66FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        c.drawRect(sx, 0, full, strip, p);
        p.setShader(null);
        float turn = turn(t);
        if (body != null && hands != null && heads != null) {
            float bt = 8 * d, bh = strip - 10 * d, bw = bh * body.getWidth() / body.getHeight(), bl = mid - bw / 2;
            int hw = heads.getWidth() / MOUTHS, hh = heads.getHeight() / (2 * TURNS + 1);
            int col = Math.max(0, Math.min(MOUTHS - 1, Math.round(mouth * (MOUTHS - 1)))) * hw;
            int row = (Math.round(turn * TURNS) + TURNS) * hh;
            p.setColor(WHITE);
            p.setFilterBitmap(true);
            c.drawBitmap(body, null, new RectF(bl, bt, bl + bw, bt + bh), p);
            c.drawBitmap(heads, new Rect(col, row, col + hw, row + hh), new RectF(bl + bw * HEAD_L, bt + bh * HEAD_T,
                    bl + bw * HEAD_R, bt + bh * HEAD_B), p);
            c.drawBitmap(hands, null, new RectF(bl, bt, bl + bw, bt + bh * hands.getHeight() / body.getHeight()), p);
        }
        // He faces the viewer, so his right is on the left of the screen: say whose side it is.
        if (Math.abs(turn) > 0.5f) {
            boolean his = turn < 0;   // his right
            float at0 = his ? sx + 32 * d : full - 32 * d;
            text(c, "HIS", at0, 24 * d, 13, active >= 0 ? INK : WHITE, Paint.Align.CENTER, true);
            text(c, his ? "RIGHT" : "LEFT", at0, 39 * d, 13, active >= 0 ? INK : WHITE, Paint.Align.CENTER, true);
        }
        p.setColor(INK);
        c.drawRect(sx, strip, full, foot, p);
        c.restore();
        if (active >= 0) {
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextSize(26 * d);
            float half = (p.measureText(names[active]) + 30 * d) / 2;
            arrow(c, active, mid - half + 10 * d, foot - 19 * d, 10 * d, colours[active]);
            text(c, names[active], mid - half + 30 * d, foot - 10 * d, 26, colours[active], Paint.Align.LEFT, true);
        } else {
            text(c, over ? "THE END" : pause && i > 0 ? "BREATHE" : "READY", mid, foot - 11 * d, 22, WHITE,
                    Paint.Align.CENTER, true);
        }

        // The rule, kept apart from the melody.
        fit(c, rule(f.kind), cx, 331 * d, 17, wide, WHITE, true);
        fit(c, "The line is this muezzin's melody, not a rule.", cx, 349 * d, 13, wide, SOFT, false);
    }

    /** Up triangle for high, a level bar for normal, down triangle for low: the shape tells it without the colour. */
    private void arrow(Canvas c, int level, float x, float y, float r, int colour) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(colour);
        if (level == 1) {
            c.drawRoundRect(new RectF(x - r, y - r * 0.28f, x + r, y + r * 0.28f), r * 0.2f, r * 0.2f, p);
            return;
        }
        float s = level == 0 ? 1 : -1;
        Path t = new Path();
        t.moveTo(x, y - s * r * 0.85f);
        t.lineTo(x + r, y + s * r * 0.75f);
        t.lineTo(x - r, y + s * r * 0.75f);
        t.close();
        c.drawPath(t, p);
    }

    private void bar(Canvas c, float l, float t, float r, float b, float radius, int colour) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(colour);
        c.drawRoundRect(new RectF(l, t, r, b), radius, radius, p);
    }

    /** The pitch at a step, averaged with its voiced neighbours so the line flows; -1 where the voice is silent. */
    private static float smooth(float[] y, int k) {
        if (y[k] < 0) return -1;
        float sum = 0, weight = 0;
        for (int o = -2; o <= 2; o++) {
            if (k + o < 0 || k + o >= y.length || y[k + o] < 0) continue;
            float g = 3 - Math.abs(o);
            sum += g * y[k + o];
            weight += g;
        }
        return sum / weight;
    }

    private static float y(float v, float top, float bottom) {
        return bottom - v * (bottom - top);
    }

    /** Centred text, made smaller only if it would not fit the width. */
    private void fit(Canvas c, String s, float x, float y, int sp, float width, int colour, boolean bold) {
        p.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        p.setTextSize(sp * d);
        float m = p.measureText(s);
        text(c, s, x, y, m > width ? (int) Math.floor(sp * width / m) : sp, colour, Paint.Align.CENTER, bold);
    }

    private void text(Canvas c, String s, float x, float y, int sp, int colour, Paint.Align align, boolean bold) {
        p.setStyle(Paint.Style.FILL);
        p.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        p.setTextSize(sp * d);
        p.setTextAlign(align);
        p.setColor(colour);
        c.drawText(s, x, y, p);
    }
}
