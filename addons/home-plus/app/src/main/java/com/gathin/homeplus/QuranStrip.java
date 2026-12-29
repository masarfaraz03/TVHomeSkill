package com.gathin.homeplus;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.os.SystemClock;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.util.Log;
import android.view.Choreographer;
import android.view.View;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Short surahs over the picture, only letters. One ayah at a time, held still: the Arabic with its whole English
 * meaning below, both centred. The two change together, with a soft fade, when the next ayah's recitation starts.
 * While it is recited, each Arabic word turns gold as it is said. With the sound off nothing is marked, and each ayah
 * stays long enough to read both.
 *
 * The Arabic is Tanzil's text, unchanged; the English is Talal Itani's (ClearQuran.com), unchanged; the recitation is
 * Mishary Rashid Alafasy's (assets/calendar/audio, not in the repository), and the time of each word in it comes from
 * quran-align (CC BY 4.0). Drawn in pixels of a 1920 x 1080 screen.
 */
final class QuranStrip extends View implements Choreographer.FrameCallback {
    private static final String TAG = "HomeCalendar";
    private static final float AR = 74, EN = 36, ROW = 112, ROOM = 1640;
    private static final long FADE_IN = 450, FADE_OUT = 350;

    /** An ayah, or the Bismillah before a surah. Its letters are drawn once into pictures and then only moved. */
    private static final class Line {
        String en, title, audio;
        String[] rows;      // the Arabic, on one line, or two or three if it is long; the last ends with its number
        float[] rowW;
        int[] row;          // the line each word is on
        float[] from, to;   // where each word is on its line, measured from the line's right end
        int[] start;        // when each word begins in the recitation, in milliseconds
        long length;        // of the recording, in milliseconds
        Bitmap white, gold;
        StaticLayout english;
        boolean drawing;
    }

    private final List<Line> lines = new ArrayList<>();
    private final ExecutorService draw = Executors.newSingleThreadExecutor();
    private final TextPaint english = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arabic = new Paint(Paint.ANTI_ALIAS_FLAG), label = new Paint(Paint.ANTI_ALIAS_FLAG), copy = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final float scale;
    private final AudioManager audio;
    private final AudioFocusRequest focus;
    private int at;
    private Line leaving;          // the ayah before, while it fades
    private long shown;            // when the current ayah came, on the uptime clock
    private double clock;          // where the reading is in the ayah, in milliseconds of the recording
    private long lastFrame;
    private int said = -1;
    private boolean running, sound, focused;
    private MediaPlayer player;
    private long ownEnd = -10_000;
    private Runnable onAudioLost;

    QuranStrip(Context c) {
        super(c);
        scale = c.getResources().getDisplayMetrics().widthPixels / 1920f;
        arabic.setTypeface(c.getResources().getFont(R.font.amiri_quran));
        arabic.setTextSize(AR);
        english.setTypeface(c.getResources().getFont(R.font.outfit_medium));
        english.setTextSize(EN);
        label.setTypeface(c.getResources().getFont(R.font.outfit_medium));
        label.setTextSize(23);
        label.setColor(0xFFFFD98A);
        label.setTextAlign(Paint.Align.CENTER);
        label.setShadowLayer(8, 0, 2, 0xFF000000);
        for (Paint p : new Paint[] {arabic, english}) {
            p.setColor(0xFFFFFFFF);
            p.setShadowLayer(9, 0, 2, 0xF0000000);
        }
        audio = c.getSystemService(AudioManager.class);
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attributes())
                .setOnAudioFocusChangeListener(change -> {
                    if (change != AudioManager.AUDIOFOCUS_GAIN) {
                        // The Azaan, or another app: stop at once, and do not start again by itself.
                        focused = false;
                        silence();
                        if (onAudioLost != null) onAudioLost.run();
                    }
                }).build();
        load(c);
    }

    private static AudioAttributes attributes() {
        return new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
    }

    void onAudioLost(Runnable r) {
        onAudioLost = r;
    }

    private void load(Context c) {
        try (InputStream in = c.getAssets().open("calendar/surahs.json")) {
            JSONArray all = new JSONObject(MasjidTimes.read(in)).getJSONArray("surahs");
            JSONArray bismillah = all.getJSONObject(0).getJSONArray("ayat").getJSONArray(0);
            for (int i = 0; i < all.length(); i++) {
                JSONObject s = all.getJSONObject(i);
                JSONArray ayat = s.getJSONArray("ayat");
                int n = s.getInt("s");
                String title = "SURAH " + s.getString("name").toUpperCase(Locale.ENGLISH) + "  ·  " + n;
                if (n != 1) add(title, bismillah, 1, 1, false);
                for (int k = 0; k < ayat.length(); k++) add(title, ayat.getJSONArray(k), n, k + 1, true);
            }
        } catch (Exception e) {
            Log.e(TAG, "surahs unreadable: " + e);
        }
    }

    private void add(String title, JSONArray a, int surah, int ayah, boolean numbered) throws Exception {
        Line l = new Line();
        JSONArray words = a.getJSONArray(0), times = a.getJSONArray(2);
        int n = words.length();
        String mark = numbered ? " \uFD3F" + arabicDigits(ayah) + "\uFD3E" : "";
        l.title = title;
        l.start = new int[n];
        l.row = new int[n];
        l.from = new float[n];
        l.to = new float[n];
        float all = mark.isEmpty() ? 0 : arabic.measureText(mark);
        for (int i = 0; i < n; i++) all += arabic.measureText((i > 0 ? " " : "") + words.getString(i));
        int rows = (int) Math.ceil(all / ROOM);
        l.rows = new String[rows];
        l.rowW = new float[rows];
        float goal = all / rows;
        int row = 0;
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < n; i++) {
            String w = words.getString(i);
            float before = arabic.measureText(s.toString()), with = arabic.measureText(s + (s.length() > 0 ? " " : "") + w);
            // Lines of about the same length: on to the next one when this word would lie mostly past its share.
            if (s.length() > 0 && row < rows - 1 && (with > ROOM || (before + with) / 2 > goal)) {
                l.rows[row] = s.toString();
                l.rowW[row++] = before;
                s.setLength(0);
            }
            if (s.length() > 0) s.append(' ');
            l.row[i] = row;
            l.from[i] = arabic.measureText(s.toString());
            l.start[i] = times.getInt(i);
            s.append(w);
            l.to[i] = arabic.measureText(s.toString());
        }
        s.append(mark);
        l.rows[row] = s.toString();
        l.rowW[row] = arabic.measureText(l.rows[row]);
        l.en = numbered ? a.getString(1) + "  (" + ayah + ")" : a.getString(1);
        l.audio = String.format(Locale.ENGLISH, "calendar/audio/%03d%03d.mp3", surah, ayah);
        l.length = l.start[n - 1] + 2500;   // until the recording itself has been opened
        lines.add(l);
    }

    private static String arabicDigits(int n) {
        StringBuilder s = new StringBuilder();
        for (char c : String.valueOf(n).toCharArray()) s.append((char) (c - '0' + 0x0660));
        return s.toString();
    }

    // ---- running -------------------------------------------------------------------------------------------

    void start(int from) {
        if (lines.isEmpty() || running) return;
        running = true;
        // Always from the beginning of a surah.
        at = Math.floorMod(from, lines.size());
        while (at > 0 && lines.get(at - 1).title.equals(lines.get(at).title)) at--;
        lastFrame = SystemClock.uptimeMillis();
        begin();
        Choreographer.getInstance().postFrameCallback(this);
    }

    /** Stops for good; returns where it was, to go on from that surah next time. */
    int stop() {
        running = false;
        sound = false;
        silence();
        if (focused) audio.abandonAudioFocusRequest(focus);
        focused = false;
        Choreographer.getInstance().removeFrameCallback(this);
        draw.shutdownNow();
        return at;
    }

    /** Turns the recitation on or off. False if it can't play now because another app is playing. */
    boolean sound(boolean on) {
        if (!on) {
            sound = false;
            silence();
            if (focused) audio.abandonAudioFocusRequest(focus);
            focused = false;
            return true;
        }
        if (!running || sound) return sound;
        // Its own last sound may still count as playing for a moment.
        boolean other = audio.isMusicActive() && SystemClock.uptimeMillis() - ownEnd > 4000;
        if (other || audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false;
        focused = true;
        sound = true;
        begin();
        return true;
    }

    /** Ends the sound where it is; the ayah stays for as long as it takes to read. */
    private void silence() {
        sound = false;
        release();
    }

    private void release() {
        if (player == null) return;
        player.setOnCompletionListener(null);
        player.setOnErrorListener(null);
        player.release();
        player = null;
        ownEnd = SystemClock.uptimeMillis();
    }

    /** How long an ayah stays without sound: calmly longer than its recitation, and enough to read both. */
    private static long silentMs(Line l) {
        return Math.max(Math.round(l.length * 1.4) + 1500, 3500 + l.start.length * 350L + l.en.length() * 75L);
    }

    private void begin() {
        release();
        Line l = lines.get(at);
        clock = 0;
        shown = SystemClock.uptimeMillis();
        if (sound) play(l);
        for (int i = 0; i < lines.size(); i++) {
            Line x = lines.get(i);
            if (Math.floorMod(i - at, lines.size()) <= 2) picture(x);
            else if (x != leaving) x.white = x.gold = null;
        }
    }

    private void play(Line l) {
        try (AssetFileDescriptor f = getContext().getAssets().openFd(l.audio)) {
            MediaPlayer m = new MediaPlayer();
            player = m;
            m.setAudioAttributes(attributes());
            m.setDataSource(f.getFileDescriptor(), f.getStartOffset(), f.getLength());
            m.setOnCompletionListener(x -> next());
            m.setOnErrorListener((x, what, extra) -> {
                silence();
                return true;
            });
            m.prepare();
            l.length = m.getDuration();
            m.start();
        } catch (Exception e) {
            Log.w(TAG, "no recitation for " + l.audio + ": " + e);
            silence();
        }
    }

    private void next() {
        if (!running) return;
        leaving = lines.get(at);
        at = (at + 1) % lines.size();
        begin();
    }

    @Override
    public void doFrame(long nanos) {
        if (!running) return;
        long now = SystemClock.uptimeMillis(), step = Math.min(100, now - lastFrame);
        lastFrame = now;
        Line l = lines.get(at);
        if (player != null) {
            // Runs on between the player's own reports, which come in steps, and is drawn to them all the time.
            clock += step;
            try {
                double off = player.getCurrentPosition() - clock;
                clock += Math.abs(off) > 250 ? off : off * 0.1;
            } catch (IllegalStateException ignored) {
            }
        } else {
            clock += step;
            if (clock >= silentMs(l)) next();
        }
        int w = word(lines.get(at), clock);
        if (w != said && Log.isLoggable(TAG, Log.DEBUG)) {
            Log.d(TAG, lines.get(at).audio + " word " + w + " clock " + Math.round(clock) + " player " + (player == null ? -1 : player.getCurrentPosition()) + " should " + lines.get(at).start[w]);
        }
        said = w;
        if (getVisibility() == VISIBLE) invalidate();
        Choreographer.getInstance().postFrameCallback(this);
    }

    /** The word being recited. */
    private static int word(Line l, double ms) {
        int w = 0;
        while (w + 1 < l.start.length && l.start[w + 1] <= ms) w++;
        return w;
    }

    // ---- drawing -------------------------------------------------------------------------------------------

    private void picture(Line l) {
        if (l.white != null || l.drawing || draw.isShutdown()) return;
        l.drawing = true;
        float w = getWidth() > 0 ? getWidth() / scale : 1810;
        draw.execute(() -> {
            Paint white = new Paint(arabic), gold = new Paint(arabic);
            gold.clearShadowLayer();
            gold.setColor(0xFFFFCB5C);
            Bitmap a = write(l, white), b = write(l, gold);
            TextPaint p = new TextPaint(english);
            StaticLayout e = wrap(l.en, p, w);
            if (e.getLineCount() > 3) {
                p.setTextSize(27);
                e = wrap(l.en, p, w);
            }
            StaticLayout done = e;
            long length = 0;
            try (AssetFileDescriptor f = getContext().getAssets().openFd(l.audio); MediaMetadataRetriever r = new MediaMetadataRetriever()) {
                r.setDataSource(f.getFileDescriptor(), f.getStartOffset(), f.getLength());
                length = Long.parseLong(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
            } catch (Exception | NoSuchMethodError ignored) {
            }
            long ms = length;
            post(() -> {
                l.white = a;
                l.gold = b;
                l.english = done;
                if (ms > 0) l.length = ms;
                l.drawing = false;
            });
        });
    }

    private static StaticLayout wrap(String s, TextPaint p, float width) {
        return StaticLayout.Builder.obtain(s, 0, s.length(), p, Math.round(width - 160))
                .setAlignment(Layout.Alignment.ALIGN_CENTER).setIncludePad(false)
                .setBreakStrategy(Layout.BREAK_STRATEGY_BALANCED).build();
    }

    /** The Arabic as a picture as wide as the longest line, with a margin of 20. */
    private Bitmap write(Line l, Paint p) {
        float w = widest(l) + 40;
        Bitmap out = Bitmap.createBitmap((int) Math.ceil(w * scale), Math.round((l.rows.length * ROW + 40) * scale), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        c.scale(scale, scale);
        for (int i = 0; i < l.rows.length; i++) c.drawText(l.rows[i], (w - l.rowW[i]) / 2, i * ROW + 98, p);
        return out;
    }

    private static float widest(Line l) {
        float w = 0;
        for (float x : l.rowW) w = Math.max(w, x);
        return w;
    }

    private void show(Canvas c, Line l, double ms, float alpha, boolean voice) {
        if (l.white == null || alpha <= 0) return;
        float w = getWidth() / scale, wide = widest(l) + 40, left = (w - wide) / 2, below = l.english.getHeight();
        float top = getHeight() / scale - below - 24 - l.rows.length * ROW - 22;
        int a = Math.round(Math.min(1, alpha) * 255);
        c.save();
        c.scale(scale, scale);
        label.setAlpha(a);
        c.drawText(l.title, w / 2, top - 2, label);
        c.translate(80, getHeight() / scale - below - 12);
        l.english.getPaint().setAlpha(a);
        l.english.draw(c);
        c.restore();
        copy.setAlpha(a);
        float x = Math.round(left * scale), y = Math.round(top * scale);
        c.drawBitmap(l.white, x, y, copy);
        int k = word(l, ms);
        if (!voice || ms < l.start[k] - 40) return;
        float right = left + (wide + l.rowW[l.row[k]]) / 2, gap = 7;   // under half a space, so no letter's edge is cut
        c.save();
        c.clipRect((right - l.to[k] - gap) * scale, y + (l.row[k] * ROW + 14) * scale, (right - l.from[k] + gap) * scale, y + (l.row[k] * ROW + 14 + ROW) * scale);
        c.drawBitmap(l.gold, x, y, copy);
        c.restore();
    }

    @Override
    protected void onDraw(Canvas c) {
        if (lines.isEmpty()) return;
        long age = SystemClock.uptimeMillis() - shown;
        if (leaving != null && age < FADE_OUT) show(c, leaving, 0, 1 - age / (float) FADE_OUT, false);
        // With the voice the new ayah must be there at once; its first word is being said already.
        long wait = leaving != null && !sound ? FADE_OUT : 0;
        if (leaving != null && age >= FADE_OUT + FADE_IN) leaving = null;
        show(c, lines.get(at), clock, leaving == null && age > FADE_OUT + FADE_IN ? 1 : (age - wait) / (float) FADE_IN, sound);
    }
}
