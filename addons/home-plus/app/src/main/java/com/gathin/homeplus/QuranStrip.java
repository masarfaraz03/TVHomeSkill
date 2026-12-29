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
 * Surahs over the picture, only letters. One ayah at a time, held still: the Arabic with its whole English
 * meaning below, both centred. The two change together, with a soft fade, when the next ayah's recitation starts.
 * While it is recited, each Arabic word turns gold as it is said. With the sound off nothing is marked, and each ayah
 * stays long enough to read both. A very long ayah comes in parts, each with its own English, which turn while the
 * recording goes on; the parts end at pause marks (assets/calendar/quran, one file for each surah). Where an ayah is
 * too long for the screen and has no parts, both are written smaller.
 *
 * By itself it goes round the surahs of the default list: Al-Fatihah and the short ones from 86 to the end, until the
 * owner adds or removes some. A surah chosen from the list is recited too, however long, and the default ones follow.
 *
 * The Arabic is Tanzil's text, unchanged; the English is Talal Itani's (ClearQuran.com), unchanged. The reciter is
 * chosen from a list (Reciters). Mishary Alafasy's short surahs can be in the app (assets/calendar/audio, not in the
 * repository; word times from quran-align, CC BY 4.0); everything else is streamed. Drawn in pixels of a 1920 x 1080
 * screen.
 */
final class QuranStrip extends View implements Choreographer.FrameCallback {
    private static final String TAG = "HomeCalendar";
    private static final float AR = 74, EN = 36, ROW = 112, ROOM = 1640, TALL = 520;
    private static final int FIRST_SHORT = 86;
    private static final long FADE_IN = 450, FADE_OUT = 350;

    /** An ayah, or the Bismillah before a surah. Its letters are drawn once into pictures and then only moved. */
    private static final class Line {
        int surah, ayah;    // ayah 0: the Bismillah before a surah
        String[] words;
        String mark, en, title, audio, url;   // the recording: in the app, or streamed
        boolean timed = true;                 // the time of each word is known
        int begin, end;     // the part of the recording it covers, in milliseconds; end 0: to the end
        String[] rows;      // the Arabic, on one line, or two or three if it is long; the last ends with its number
        float[] rowW;
        float size = 1;     // smaller for an ayah too long for the screen
        int[] row;          // the line each word is on
        float[] from, to;   // where each word is on its line, measured from the line's right end
        int[] start;        // when each word begins in the recitation, in milliseconds
        long length;        // of the recording, in milliseconds
        Bitmap white, gold;
        StaticLayout english;
        boolean drawing;
    }

    /** The surahs there are, in the Quran's order: number and name. */
    private final List<Integer> numbers = new ArrayList<>();
    private final List<String> names = new ArrayList<>();
    /** The surah on screen and, near its end, the one after it. */
    private final List<Line> lines = new ArrayList<>();
    private int loading;           // counts the requests, so that a late answer to an old one is dropped
    private boolean waiting;
    private boolean asked;         // for the surah after the last one in lines
    private int seek = -1;         // where the player has been sent; its position isn't true until it gets there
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
    private boolean preparing;     // the recording is still being fetched
    private boolean opening;       // another surah is being read; the lines on screen are about to go
    private int picked;            // the surah chosen from the list, or 0
    private volatile java.util.Set<Integer> defaults = shortSurahs();   // replaced, never changed: two threads read it
    private Runnable onSurah;
    private Reciters.Reciter reciter = Reciters.ALL[0];
    private Runnable onUnreachable;
    private final ExecutorService fetch = Executors.newCachedThreadPool();   // reading a surah may wait for the network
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

    private static java.util.TreeSet<Integer> shortSurahs() {
        java.util.TreeSet<Integer> all = new java.util.TreeSet<>();
        all.add(1);
        for (int s = FIRST_SHORT; s <= 114; s++) all.add(s);
        return all;
    }

    /** The default list as it was saved: numbers with commas. Null or empty: the short surahs. */
    void defaults(String saved) {
        java.util.TreeSet<Integer> all = new java.util.TreeSet<>();
        for (String s : saved == null ? new String[0] : saved.split(",")) if (!s.isEmpty()) all.add(Integer.parseInt(s));
        defaults = all.isEmpty() ? shortSurahs() : all;
    }

    String defaults() {
        StringBuilder s = new StringBuilder();
        for (int n : defaults) s.append(n).append(',');
        return s.toString();
    }

    boolean isDefault(int index) {
        return defaults.contains(numbers.get(index));
    }

    /** Puts a surah in the default list, or takes it out. False for the only one left, which stays. */
    boolean toggleDefault(int index) {
        java.util.TreeSet<Integer> all = new java.util.TreeSet<>(defaults);
        int surah = numbers.get(index);
        if (!all.remove(surah)) all.add(surah);
        if (all.isEmpty()) return false;
        defaults = all;
        if (!opening && !lines.isEmpty()) {   // whatever was read ahead may not be next any more
            int now = lines.get(at).surah;
            while (lines.get(lines.size() - 1).surah != now) lines.remove(lines.size() - 1);
            asked = false;
            loading++;
        }
        return true;
    }

    /** Run when the surah on screen may have changed. */
    void onSurah(Runnable r) {
        onSurah = r;
    }

    /** "18 · Al-Kahf", for the surah on screen. */
    String title() {
        return numbers.isEmpty() ? "Surahs" : numbers.get(current()) + "  ·  " + names.get(current());
    }

    /** Run when a streamed recitation can't be had. */
    void onUnreachable(Runnable r) {
        onUnreachable = r;
    }

    String reciterName() {
        return reciter.name;
    }

    int reciter() {
        return java.util.Arrays.asList(Reciters.ALL).indexOf(reciter);
    }

    /** The surah chosen from the list, or 0. */
    int picked() {
        return picked;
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
            for (int i = 0; i < all.length(); i++) {
                numbers.add(all.getJSONObject(i).getInt("s"));
                names.add(all.getJSONObject(i).getString("name"));
            }
        } catch (Exception e) {
            Log.e(TAG, "surahs unreadable: " + e);
        }
    }

    List<Integer> numbers() {
        return numbers;
    }

    String name(int index) {
        return names.get(index);
    }

    /** The place in numbers() of the surah on screen. */
    int current() {
        return lines.isEmpty() || opening ? Math.max(0, numbers.indexOf(wanted)) : numbers.indexOf(lines.get(at).surah);
    }

    private JSONArray file(int surah) throws Exception {
        try (InputStream in = getContext().getAssets().open(String.format(Locale.ENGLISH, "calendar/quran/%03d.json", surah))) {
            return new JSONArray(MasjidTimes.read(in));
        }
    }

    /** All lines of a surah; not on the main thread, the longest has 286 ayat. */
    private List<Line> read(int surah, Reciters.Reciter who, int chosen) throws Exception {
        List<Line> out = new ArrayList<>();
        JSONArray ayat = file(surah);
        String title = "SURAH " + names.get(numbers.indexOf(surah)).toUpperCase(Locale.ENGLISH) + "  ·  " + surah;
        boolean heard = byDefault(surah) || surah == chosen;
        boolean own = heard && who == Reciters.ALL[0] && inApp(surah);
        Reciters.Track track = null;
        if (heard && !own) try {
            int[] count = new int[ayat.length()];
            for (int k = 0; k < count.length; k++) count[k] = ayat.getJSONArray(k).getJSONArray(0).length();
            track = Reciters.track(getContext(), who, surah, count);
        } catch (Exception e) {
            Log.w(TAG, who.name + " has no recitation of surah " + surah + " now: " + e);
        }
        // A streamed recording without the Bismillah in it gets no Bismillah line: it would wait in silence.
        if (surah != 1 && surah != 9 && (track == null || track.url[0] != null)) add(out, title, file(1).getJSONArray(0), surah, 0, own, track);
        for (int k = 0; k < ayat.length(); k++) add(out, title, ayat.getJSONArray(k), surah, k + 1, own, track);
        return out;
    }

    private boolean byDefault(int surah) {
        return defaults.contains(surah);
    }

    private static boolean isShort(int surah) {
        return surah == 1 || surah >= FIRST_SHORT;
    }

    /** Mishary's short surahs are only in a build whose owner has the recordings. */
    private boolean inApp(int surah) {
        try (AssetFileDescriptor f = getContext().getAssets().openFd(String.format(Locale.ENGLISH, "calendar/audio/%03d001.mp3", surah))) {
            return true;
        } catch (Exception none) {
            return false;
        }
    }

    private static void add(List<Line> out, String title, JSONArray a, int surah, int ayah, boolean own, Reciters.Track track) throws Exception {
        JSONArray words = a.getJSONArray(0), times = a.optJSONArray(2), parts = a.optJSONArray(3);
        String en = a.getString(1);
        String url = track == null ? null : track.url[ayah];
        int[] at = url == null ? null : track.words[ayah];
        if (at != null && at.length != words.length()) at = null;
        // Parts turn by the words' times, which only a recording of the whole surah can give.
        if (url != null && (at == null || track.to[ayah] == 0)) parts = null;
        int count = parts == null ? 1 : parts.length(), w = 0, c = 0;
        for (int p = 0; p < count; p++) {
            int toW = parts == null ? words.length() : parts.getJSONArray(p).getInt(0);
            int toC = parts == null ? en.length() : parts.getJSONArray(p).getInt(1);
            boolean last = p == count - 1;
            Line l = new Line();
            l.surah = surah;
            l.ayah = ayah;
            l.title = count == 1 ? title : title + "  ·  AYAH " + ayah + "  ·  PART " + (p + 1) + " OF " + count;
            l.words = new String[toW - w];
            l.start = new int[toW - w];
            for (int i = w; i < toW; i++) {
                l.words[i - w] = words.getString(i);
                if (url != null) l.start[i - w] = at != null ? at[i] : track.from[ayah];
                else if (times != null) l.start[i - w] = times.getInt(i);
            }
            l.mark = ayah > 0 && last ? " \uFD3F" + arabicDigits(ayah) + "\uFD3E" : "";
            l.en = en.substring(c, toC).trim() + (ayah > 0 && last ? "  (" + ayah + ")" : "");
            if (url != null) {
                l.url = url;
                l.timed = at != null;
                l.begin = p == 0 ? track.from[ayah] : at[w];
                l.end = last ? track.to[ayah] : at[toW];
                l.length = l.end > 0 ? l.end - l.begin : at != null ? at[at.length - 1] + 2500 - l.begin : 4000 + 700L * l.words.length;
            } else {
                if (own) l.audio = String.format(Locale.ENGLISH, "calendar/audio/%03d%03d.mp3", ayah == 0 ? 1 : surah, ayah == 0 ? 1 : ayah);
                l.begin = p == 0 ? 0 : l.start[0];
                l.end = last ? 0 : times.getInt(toW);
                l.length = (last ? l.start[l.start.length - 1] + 2500 : l.end) - l.begin;   // the last until its recording has been opened
            }
            out.add(l);
            w = toW;
            c = toC;
        }
    }

    /** Which word goes where: on one line, or on two or three of about the same length. */
    private static void arrange(Line l, Paint arabic) {
        int n = l.words.length;
        l.row = new int[n];
        l.from = new float[n];
        l.to = new float[n];
        float all = l.mark.isEmpty() ? 0 : arabic.measureText(l.mark);
        for (int i = 0; i < n; i++) all += arabic.measureText((i > 0 ? " " : "") + l.words[i]);
        int rows = (int) Math.ceil(all / ROOM);
        l.rows = new String[rows];
        l.rowW = new float[rows];
        float goal = all / rows;
        int row = 0;
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < n; i++) {
            String w = l.words[i];
            float before = arabic.measureText(s.toString()), with = arabic.measureText(s + (s.length() > 0 ? " " : "") + w);
            // On to the next one when this word would lie mostly past its share.
            if (s.length() > 0 && row < rows - 1 && (with > ROOM || (before + with) / 2 > goal)) {
                l.rows[row] = s.toString();
                l.rowW[row++] = before;
                s.setLength(0);
            }
            if (s.length() > 0) s.append(' ');
            l.row[i] = row;
            l.from[i] = arabic.measureText(s.toString());
            s.append(w);
            l.to[i] = arabic.measureText(s.toString());
        }
        s.append(l.mark);
        l.rows[row] = s.toString();
        l.rowW[row] = arabic.measureText(l.rows[row]);
        if (row < rows - 1) {   // fewer lines were enough
            l.rows = java.util.Arrays.copyOf(l.rows, row + 1);
            l.rowW = java.util.Arrays.copyOf(l.rowW, row + 1);
        }
    }

    private static String arabicDigits(int n) {
        StringBuilder s = new StringBuilder();
        for (char c : String.valueOf(n).toCharArray()) s.append((char) (c - '0' + 0x0660));
        return s.toString();
    }

    // ---- running -------------------------------------------------------------------------------------------

    private int wanted = 1, wantedAyah;

    /**
     * Starts where it was left: a short surah from its beginning, a long one from the ayah it was at. One that is
     * neither chosen nor in the default list gives way to the first of that list.
     */
    void start(int surah, int ayah, int chosen, int who) {
        if (numbers.isEmpty() || running) return;
        running = true;
        picked = chosen;
        reciter = Reciters.ALL[who >= 0 && who < Reciters.ALL.length ? who : 0];
        boolean stays = numbers.contains(surah) && (byDefault(surah) || surah == picked);
        wanted = stays ? surah : ((java.util.TreeSet<Integer>) defaults).first();
        wantedAyah = isShort(wanted) || !stays ? 0 : ayah;
        lastFrame = SystemClock.uptimeMillis();
        open();
        Choreographer.getInstance().postFrameCallback(this);
    }

    /** Goes to the beginning of a surah, a place in numbers(). */
    void go(int index) {
        if (!running) return;
        wanted = picked = numbers.get(index);
        wantedAyah = 0;
        release();
        open();
    }

    /** Another reciter takes over at the ayah on screen. */
    void reciter(int index) {
        if (!running) return;
        reciter = Reciters.ALL[index];
        if (!opening && !lines.isEmpty()) {
            wanted = picked = lines.get(at).surah;   // choosing a reciter for a surah is choosing to hear it
            wantedAyah = lines.get(at).ayah;
        }
        release();
        open();
    }

    private void open() {
        int id = ++loading, surah = wanted, ayah = wantedAyah;
        asked = false;
        opening = true;
        Reciters.Reciter who = reciter;
        int chosen = picked;
        fetch.execute(() -> {
            try {
                List<Line> all = read(surah, who, chosen);
                post(() -> {
                    if (!running || id != loading) return;
                    leaving = lines.isEmpty() ? null : lines.get(at);
                    lines.clear();
                    lines.addAll(all);
                    at = 0;
                    opening = false;
                    if (sound && (byDefault(surah) || surah == chosen) && all.get(0).url == null && all.get(0).audio == null) unreachable();
                    for (int i = 0; i < all.size() && ayah > 0; i++) {
                        if (all.get(i).ayah == ayah) {
                            at = i;
                            break;
                        }
                    }
                    begin();
                });
            } catch (Exception e) {
                Log.e(TAG, "surah " + surah + " unreadable: " + e);
            }
        });
    }

    /** Reads the surah after this one shortly before it is needed. */
    private void ahead() {
        if (asked || at < lines.size() - 4) return;
        asked = true;
        // The next of the default list; after one that is not in it, or after its last, the list from the start.
        int last = lines.get(lines.size() - 1).surah;
        java.util.TreeSet<Integer> all = (java.util.TreeSet<Integer>) defaults;
        Integer next = all.contains(last) ? all.higher(last) : null;
        int after = next != null ? next : all.first();
        int id = loading, chosen = picked;
        Reciters.Reciter who = reciter;
        fetch.execute(() -> {
            try {
                List<Line> read = read(after, who, chosen);
                post(() -> {
                    if (!running || id != loading) return;
                    lines.addAll(read);
                    look();
                });
            } catch (Exception e) {
                Log.e(TAG, "surah " + after + " unreadable: " + e);
            }
        });
    }

    /** Stops for good; returns the surah and the ayah it was at, to go on from there next time. */
    int[] stop() {
        running = false;
        sound = false;
        silence();
        if (focused) audio.abandonAudioFocusRequest(focus);
        focused = false;
        Choreographer.getInstance().removeFrameCallback(this);
        draw.shutdownNow();
        fetch.shutdownNow();
        return lines.isEmpty() || opening ? new int[] {wanted, wantedAyah} : new int[] {lines.get(at).surah, lines.get(at).ayah};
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
        if (!lines.isEmpty() && !opening) begin();
        return true;
    }

    /** Ends the sound where it is; the ayah stays for as long as it takes to read. */
    private void silence() {
        sound = false;
        release();
    }

    private void release() {
        if (player == null) return;
        player.setOnPreparedListener(null);
        player.setOnCompletionListener(null);
        player.setOnErrorListener(null);
        player.release();
        player = null;
        seek = -1;
        preparing = false;
        ownEnd = SystemClock.uptimeMillis();
    }

    /** How long an ayah stays without sound: calmly longer than its recitation, and enough to read both. */
    private static long silentMs(Line l) {
        return Math.max(Math.round(l.length * 1.4) + 1500, 3500 + l.words.length * 350L + l.en.length() * 75L);
    }

    private void begin() {
        release();
        waiting = false;
        Line l = lines.get(at);
        clock = l.begin;
        shown = SystemClock.uptimeMillis();
        if (sound) play(l);
        look();
    }

    /** Draws this ayah and the next two, and lets go of the others. */
    private void look() {
        for (int i = 0; i < lines.size(); i++) {
            Line x = lines.get(i);
            if (i >= at && i <= at + 2) picture(x);
            else if (x != leaving) x.white = x.gold = null;
        }
        ahead();
        if (onSurah != null) onSurah.run();
    }

    private void play(Line l) {
        if (l.audio == null && l.url == null) return;   // only read
        try {
            MediaPlayer m = new MediaPlayer();
            player = m;
            m.setAudioAttributes(attributes());
            m.setOnCompletionListener(x -> next());
            m.setOnErrorListener((x, what, extra) -> {
                Log.w(TAG, "recitation stopped: " + what + " " + extra);
                if (l.url != null) unreachable();
                else silence();
                return true;
            });
            if (l.url == null) {
                try (AssetFileDescriptor f = getContext().getAssets().openFd(l.audio)) {
                    m.setDataSource(f.getFileDescriptor(), f.getStartOffset(), f.getLength());
                }
                m.prepare();
                ready(m, l);
            } else {
                m.setDataSource(l.url);
                preparing = true;
                m.setOnPreparedListener(x -> {
                    if (player != m || !sound) return;   // switched off, or the adhan came, while it was on its way
                    preparing = false;
                    shown = SystemClock.uptimeMillis();
                    ready(m, l);
                });
                m.prepareAsync();
            }
        } catch (Exception e) {
            Log.w(TAG, "no recitation for " + (l.url != null ? l.url : l.audio) + ": " + e);
            silence();
        }
    }

    private void ready(MediaPlayer m, Line l) {
        if (l.end == 0) l.length = m.getDuration() - l.begin;
        if (l.begin > 0) {   // a later ayah, or switched on in the middle of a long one
            seek = l.begin;
            m.setOnSeekCompleteListener(x -> seek = -1);
            m.seekTo(l.begin, MediaPlayer.SEEK_CLOSEST);
        }
        m.start();
        Log.i(TAG, "playing " + (l.url != null ? l.url : l.audio) + " from " + l.begin);
    }

    /** The stream can't be had: quiet, and say so. */
    private void unreachable() {
        sound(false);
        if (onAudioLost != null) onAudioLost.run();
        if (onUnreachable != null) onUnreachable.run();
    }

    private void next() {
        if (!running) return;
        waiting = at + 1 >= lines.size();   // the next surah is still being read: doFrame asks again
        if (waiting) return;
        step();
        begin();
    }

    private void step() {
        leaving = lines.get(at++);
        if (lines.get(at).surah != leaving.surah) {   // the surah before is over
            lines.subList(0, at).clear();
            at = 0;
            asked = false;
        }
    }

    /** The next part of a long ayah: the recording goes on, only the words change. */
    private void turn() {
        step();
        shown = SystemClock.uptimeMillis();
        look();
    }

    @Override
    public void doFrame(long nanos) {
        if (!running) return;
        long now = SystemClock.uptimeMillis(), step = Math.min(100, now - lastFrame);
        lastFrame = now;
        if (lines.isEmpty()) {
            Choreographer.getInstance().postFrameCallback(this);
            return;
        }
        if (preparing && now - shown > 30_000) unreachable();
        if (waiting && !opening) next();
        Line l = lines.get(at);
        if (opening || preparing) {
            // the words wait for the recording
        } else if (player != null) {
            // Runs on between the player's own reports, which come in steps, and is drawn to them all the time.
            if (seek < 0) clock += step;
            if (seek < 0) try {
                double off = player.getCurrentPosition() - clock;
                clock += Math.abs(off) > 250 ? off : off * 0.1;
            } catch (IllegalStateException ignored) {
            }
            if (l.end > 0 && clock >= l.end - 40) turn();
        } else {
            clock += step;
            if (clock - l.begin >= silentMs(l)) next();
        }
        int w = word(lines.get(at), clock);
        if (w != said && Log.isLoggable(TAG, Log.DEBUG)) {
            Log.d(TAG, (lines.get(at).url != null ? lines.get(at).url : lines.get(at).audio) + " word " + w + " clock " + Math.round(clock) + " player " + (player == null ? -1 : player.getCurrentPosition()) + " should " + lines.get(at).start[w]);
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
            Paint own = new Paint(arabic);
            TextPaint p = new TextPaint(english);
            StaticLayout e;
            float size = 1;
            while (true) {
                own.setTextSize(AR * size);
                arrange(l, own);
                p.setTextSize(Math.max(24, EN * size));
                e = wrap(l.en, p, w);
                if (e.getLineCount() > 4) {
                    p.setTextSize(Math.max(24, 30 * size));
                    e = wrap(l.en, p, w);
                }
                if (l.rows.length * ROW * size + e.getHeight() <= TALL || size < 0.45f) break;
                size -= 0.05f;
            }
            l.size = size;
            Paint white = new Paint(own), gold = new Paint(own);
            gold.clearShadowLayer();
            gold.setColor(0xFFFFCB5C);
            Bitmap a = write(l, white), b = write(l, gold);
            StaticLayout done = e;
            long length = 0;
            if (l.audio != null) try (AssetFileDescriptor f = getContext().getAssets().openFd(l.audio); MediaMetadataRetriever r = new MediaMetadataRetriever()) {
                r.setDataSource(f.getFileDescriptor(), f.getStartOffset(), f.getLength());
                length = Long.parseLong(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
            } catch (Exception | NoSuchMethodError ignored) {
            }
            long ms = length;
            post(() -> {
                l.white = a;
                l.gold = b;
                l.english = done;
                if (ms > 0 && l.end == 0) l.length = ms - l.begin;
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
        Bitmap out = Bitmap.createBitmap((int) Math.ceil(w * scale), Math.round((l.rows.length * ROW * l.size + 40) * scale), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        c.scale(scale, scale);
        for (int i = 0; i < l.rows.length; i++) c.drawText(l.rows[i], (w - l.rowW[i]) / 2, i * ROW * l.size + 20 + 78 * l.size, p);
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
        float top = getHeight() / scale - below - 24 - l.rows.length * ROW * l.size - 22;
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
        if (!voice || !l.timed || ms < l.start[k] - 40) return;
        float right = left + (wide + l.rowW[l.row[k]]) / 2, gap = 7;   // under half a space, so no letter's edge is cut
        c.save();
        c.clipRect((right - l.to[k] - gap) * scale, y + (l.row[k] * ROW * l.size + 20 - 6 * l.size) * scale, (right - l.from[k] + gap) * scale, y + ((l.row[k] + 1) * ROW * l.size + 20 - 6 * l.size) * scale);
        c.drawBitmap(l.gold, x, y, copy);
        c.restore();
    }

    @Override
    protected void onDraw(Canvas c) {
        if (lines.isEmpty()) return;
        long age = SystemClock.uptimeMillis() - shown;
        if (leaving != null && age < FADE_OUT) show(c, leaving, 0, 1 - age / (float) FADE_OUT, false);
        // With the voice the new ayah must be there at once; its first word is being said already.
        long wait = leaving != null && (player == null || preparing) ? FADE_OUT : 0;
        if (leaving != null && age >= FADE_OUT + FADE_IN) leaving = null;
        show(c, lines.get(at), clock, leaving == null && age > FADE_OUT + FADE_IN ? 1 : (age - wait) / (float) FADE_IN, player != null && !preparing);
    }
}
