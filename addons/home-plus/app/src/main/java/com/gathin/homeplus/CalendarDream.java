package com.gathin.homeplus;

import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.service.dreams.DreamService;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The prayer calendar screensaver. Mosques from around the world fill the screen, each with its name and place; the
 * month with the masjid's adhan and iqama times lies on top, a tile for each month on the right, and surahs are
 * read along the bottom. Up and Down choose a tile and OK opens it: a month's calendar, or the speaker, which turns the
 * recitation on and off. Left goes to the Surahs and Reciter buttons, whose lists choose what is heard and by whom;
 * choosing turns the recitation on. In the list of surahs, Right puts one in the default list or takes it out. On a
 * Friday morning, by the TV's own clock, the first surah is Al-Kahf. Right from the buttons goes back to the tiles.
 * Any other key closes the screensaver (on a calendar, Back returns to the photos; in the list, Back closes the list).
 *
 * Android draws a screensaver above every app, so this one closes itself just before each adhan: the prayer app's
 * pop-up must never be hidden, and nothing may play over it.
 */
public class CalendarDream extends DreamService {
    private static final String TAG = "HomeCalendar";
    private static final Uri INFO = Uri.parse("content://com.gathin.homeinfo/items");
    private static final long PHOTO_MS = 22_000, FADE_MS = 2200, CALENDAR_MS = 60_000, TILES_MS = 12_000, LIST_MS = 30_000;
    private static final int KAHF = 18;
    private static final long QUIET_BEFORE_MS = 60_000, CLOSE_BEFORE_MS = 4_000, AFTER_MS = 6 * 60_000;
    /** True while it is on screen, so that Home's idle timer does not start it a second time. */
    static volatile boolean showing;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Random random = new Random();
    private final List<String[]> photos = new ArrayList<>();   // file, name, place, credit
    private final List<TextView> tiles = new ArrayList<>();
    private final List<YearMonth> months = new ArrayList<>();
    private MasjidTimes times;
    private float px;
    private FrameLayout root, words;
    private ImageView a, b;
    private View shade;
    private LinearLayout column;
    private TextView name, place, credit, message;
    private TimesHeader header;
    private MonthView calendar;
    private QuranStrip quran;
    private Picker surahs, reciters;
    private boolean bOnTop, running, choosing;
    private int photo, chosen;
    private YearMonth open;   // the month whose calendar shows, or null for the photos
    /** Today's and tomorrow's adhan starts, from the prayer app and from the calendar's own times. */
    private volatile List<Long> adhans = new ArrayList<>();

    private final Runnable nextPhoto = this::nextPhoto, showPhotos = () -> openMonth(null), restTiles = this::restTiles;
    private final Runnable minute = this::minute, close = this::closeForAdhan, quiet = this::quietForAdhan;

    @Override
    public void onAttachedToWindow() {
        super.onAttachedToWindow();
        setInteractive(true);
        setFullscreen(true);
        setScreenBright(true);
        px = getResources().getDisplayMetrics().widthPixels / 1920f;
        times = new MasjidTimes(this);
        readPhotos();
        build();
        setContentView(root);
    }

    private SharedPreferences prefs() {
        return getSharedPreferences("calendar", MODE_PRIVATE);
    }

    private int hijriAdjust() {
        return getSharedPreferences("home", MODE_PRIVATE).getInt("hijri_adjust", getResources().getInteger(R.integer.hijri_adjust));
    }

    // ---- the screen ----------------------------------------------------------------------------------------

    private FrameLayout.LayoutParams at(float x, float y, float w, float h) {
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(w < 0 ? (int) w : Math.round(w * px), h < 0 ? (int) h : Math.round(h * px));
        p.leftMargin = Math.round(x * px);
        p.topMargin = Math.round(y * px);
        return p;
    }

    private TextView text(float size, int colour, int font) {
        TextView t = new TextView(this);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * px);
        t.setTextColor(colour);
        t.setTypeface(getResources().getFont(font));
        t.setIncludeFontPadding(false);
        t.setShadowLayer(9 * px, 0, 2 * px, 0xF0000000);
        return t;
    }

    private void build() {
        root = new FrameLayout(this);
        root.setBackgroundColor(0xFF04201F);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        for (int i = 0; i < 2; i++) {
            ImageView v = new ImageView(this);
            v.setScaleType(ImageView.ScaleType.CENTER_CROP);
            root.addView(v, new FrameLayout.LayoutParams(-1, -1));
            if (i == 0) a = v;
            else b = v;
        }
        b.setAlpha(0f);
        shade = new View(this);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {0});
        g.setColors(new int[] {0xD0021D20, 0x8C021D20, 0x00021D20, 0x00021D20, 0x00021D20, 0xA8021D20, 0xEC021D20},
                new float[] {0f, 0.11f, 0.22f, 0.42f, 0.5f, 0.74f, 1f});
        shade.setBackground(g);
        root.addView(shade, new FrameLayout.LayoutParams(-1, -1));

        words = new FrameLayout(this);
        name = text(38, 0xFFFFFFFF, R.font.outfit_medium);
        place = text(26, 0xFFFFFFFF, R.font.outfit_regular);
        credit = text(15, 0xB8FFFFFF, R.font.outfit_regular);
        words.addView(name, at(30, 152, -2, -2));
        words.addView(place, at(30, 200, -2, -2));
        words.addView(credit, at(30, 1050, 1760, -2));
        quran = new QuranStrip(this);
        quran.onAudioLost(this::soundEnded);
        words.addView(quran, at(0, 372, 1810, 600));
        quran.onUnreachable(() -> say("Can't reach the recitation just now"));
        List<String> names = new ArrayList<>(), numbers = new ArrayList<>(), who = new ArrayList<>();
        for (int i = 0; i < quran.numbers().size(); i++) {
            numbers.add(String.valueOf(quran.numbers().get(i)));
            names.add(quran.name(i));
        }
        for (Reciters.Reciter r : Reciters.ALL) who.add(r.name);
        quran.defaults(prefs().getString("defaults", null));
        surahs = new Picker(this, quran::title, names, numbers, quran::current, quran::isDefault, 340);
        words.addView(surahs, at(30, 1036 - Picker.HEIGHT, Picker.WIDTH, Picker.HEIGHT));
        reciters = new Picker(this, quran::reciterName, who, null, quran::reciter, null, 0);
        words.addView(reciters, at(386, 1036 - Picker.HEIGHT, Picker.WIDTH, Picker.HEIGHT));
        quran.onSurah(surahs::invalidate);
        root.addView(words, new FrameLayout.LayoutParams(-1, -1));

        calendar = new MonthView(this);
        calendar.setVisibility(View.GONE);
        root.addView(calendar, at(0, TimesHeader.HEIGHT, 1810, 1080 - TimesHeader.HEIGHT));
        header = new TimesHeader(this);
        root.addView(header, at(0, 0, 1810, TimesHeader.HEIGHT));

        column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(10 * px);
        column.setPadding(pad, pad, pad, Math.round(4 * px));
        for (YearMonth m = MasjidTimes.FIRST; !m.isAfter(MasjidTimes.LAST); m = m.plusMonths(1)) {
            months.add(m);
            String s = m.getMonth().getDisplayName(TextStyle.SHORT, Locale.ENGLISH);
            boolean year = m.equals(MasjidTimes.FIRST) || m.getMonthValue() == 1 || m.equals(MasjidTimes.LAST);
            android.text.SpannableString t = new android.text.SpannableString(year ? s + "\n" + m.getYear() : s);
            if (year) t.setSpan(new android.text.style.RelativeSizeSpan(0.6f), s.length(), t.length(), 0);
            tile(t);
        }
        tile("");   // the speaker
        root.addView(column, at(1810, 0, 110, 1080));

        message = text(30, 0xFFFFFFFF, R.font.outfit_medium);
        message.setAlpha(0f);
        GradientDrawable m = new GradientDrawable();
        m.setColor(0xD9052B2E);
        m.setCornerRadius(28 * px);
        message.setBackground(m);
        message.setPadding(Math.round(30 * px), Math.round(18 * px), Math.round(30 * px), Math.round(18 * px));
        FrameLayout.LayoutParams mp = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER);
        root.addView(message, mp);
    }

    private void tile(CharSequence s) {
        TextView t = text(26, 0xFFFFFFFF, R.font.outfit_medium);
        t.setShadowLayer(0, 0, 0, 0);
        t.setGravity(Gravity.CENTER);
        t.setText(s);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, 0, 1);
        p.bottomMargin = Math.round(6 * px);
        column.addView(t, p);
        tiles.add(t);
    }

    /** Teal: the month on screen. Gold edge: the tile the remote is on. */
    private void paintTiles() {
        YearMonth shown = open != null ? open : YearMonth.now();
        for (int i = 0; i < tiles.size(); i++) {
            boolean speaker = i == months.size(), on = speaker ? sound() : months.get(i).equals(shown);
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(14 * px);
            g.setColor(on ? 0xFF1FB5AE : open != null ? 0xFF1D4E51 : 0x73042A2E);
            if (choosing && i == chosen) g.setStroke(Math.round(5 * px), 0xFFF2B640);
            tiles.get(i).setBackground(g);
            if (speaker) {
                android.graphics.drawable.Drawable d = getDrawable(on ? R.drawable.speaker_on : R.drawable.speaker_off);
                int side = Math.round(44 * px);
                if (d != null) d.setBounds(0, 0, side, side);
                android.text.SpannableString s = new android.text.SpannableString(" ");
                if (d != null) s.setSpan(new android.text.style.ImageSpan(d, android.text.style.ImageSpan.ALIGN_BOTTOM), 0, 1, 0);
                tiles.get(i).setText(s);
                tiles.get(i).setContentDescription(on ? "Recitation on" : "Recitation off");
            }
        }
        column.setBackgroundColor(open != null ? 0xFF06363A : 0);
    }

    /** Over the photos, the tiles step back a little once nobody is choosing. */
    private void restTiles() {
        choosing = false;
        for (Picker p : new Picker[] {surahs, reciters}) {
            p.focus(false);
            p.animate().alpha(0.7f).setDuration(1200).start();
        }
        paintTiles();
        column.animate().alpha(open == null ? 0.62f : 1f).setDuration(1200).start();
    }

    private void refreshHeader() {
        header.show(times, open != null ? open : clamp(YearMonth.now()), open == null, hijriAdjust());
    }

    private static YearMonth clamp(YearMonth m) {
        return m.isBefore(MasjidTimes.FIRST) ? MasjidTimes.FIRST : m.isAfter(MasjidTimes.LAST) ? MasjidTimes.LAST : m;
    }

    private void openMonth(YearMonth m) {
        main.removeCallbacks(showPhotos);
        open = m;
        if (m != null) {
            main.postDelayed(showPhotos, CALENDAR_MS);
            surahs.focus(false);
            reciters.focus(false);
            calendar.show(m, hijriAdjust(), note(m));
        }
        boolean cal = m != null;
        if (cal && calendar.getVisibility() != View.VISIBLE) {
            calendar.setAlpha(0f);
            calendar.setVisibility(View.VISIBLE);
            calendar.animate().alpha(1f).setDuration(350).withEndAction(null).start();
        } else if (!cal) {
            calendar.animate().alpha(0f).setDuration(350).withEndAction(() -> calendar.setVisibility(View.GONE)).start();
        }
        words.setVisibility(cal ? View.INVISIBLE : View.VISIBLE);
        quran.setVisibility(cal ? View.INVISIBLE : View.VISIBLE);   // it goes on, but never over the dates
        column.animate().cancel();
        column.setAlpha(1f);
        refreshHeader();
        paintTiles();
        main.removeCallbacks(restTiles);
        main.postDelayed(restTiles, TILES_MS);
    }

    /** The printed calendar's note: Maghrib's on every month, and the Jumu'ah times (both sets where they change). */
    private String note(YearMonth m) {
        String s = times.maghribSevenAfter(m) ? "Maghrib Iqama is 7 minutes after Adhan" : "";
        String[] x = MasjidTimes.jumuah(m.atDay(1)), y = MasjidTimes.jumuah(m.atEndOfMonth());
        if (x == null) return s;
        if (x[0].equals(y[0])) return s + (s.isEmpty() ? "" : "   ·   ") + "1st Jumu'ah: " + x[0] + "pm   2nd Jumu'ah: " + x[1] + "pm";
        int k = 1;
        while (MasjidTimes.jumuah(m.atDay(k))[0].equals(x[0])) k++;
        String day = m.getMonth().getDisplayName(TextStyle.FULL, Locale.ENGLISH) + " " + k + "th";
        return s + "   ·   Before " + day + "  1st Jumu'ah: " + x[0] + "pm  2nd Jumu'ah: " + x[1] + "pm   ·   After " + day
                + "  1st Jumu'ah: " + y[0] + "pm  2nd Jumu'ah: " + y[1] + "pm";
    }

    // ---- starting and stopping -----------------------------------------------------------------------------

    @Override
    public void onDreamingStarted() {
        super.onDreamingStarted();
        running = true;
        showing = true;
        adhans = ownAdhans();
        if (adhanNow()) {   // one has just begun: leave the screen to the prayer app
            leave("an adhan is on");
            return;
        }
        Collections.shuffle(photos, random);
        openMonth(null);
        showPhoto(a, 0);
        main.postDelayed(nextPhoto, PHOTO_MS);
        if (kahfDue()) quran.start(KAHF, 0, KAHF, prefs().getInt("reciter", 0));
        else quran.start(prefs().getInt("surah", 1), prefs().getInt("ayah", 0), prefs().getInt("picked", 0), prefs().getInt("reciter", 0));
        playing = prefs().getBoolean("sound", false) && !nearAdhan() && quran.sound(true);
        paintTiles();
        main.post(minute);
        io.execute(() -> {
            boolean changed = times.refresh();
            main.post(() -> {
                if (!running || !changed) return;
                refreshHeader();
                if (open != null) calendar.show(open, hijriAdjust(), note(open));
                adhans = ownAdhans();
                minute();
            });
        });
        Log.i(TAG, "started, " + photos.size() + " photos");
    }

    /**
     * True once each Friday, from 4 in the morning to noon by the TV's clock: Al-Kahf comes first. After that the
     * screensaver goes on from where it was left, as on any day. To try it on another day:
     * adb shell setprop log.tag.KahfTest DEBUG
     */
    private boolean kahfDue() {
        java.time.LocalDateTime now = java.time.LocalDateTime.now();
        boolean morning = now.getDayOfWeek() == java.time.DayOfWeek.FRIDAY && now.getHour() >= 4 && now.getHour() < 12;
        String today = now.toLocalDate().toString();
        if (!(morning || Log.isLoggable("KahfTest", Log.DEBUG)) || today.equals(prefs().getString("kahf_day", ""))) return false;
        prefs().edit().putString("kahf_day", today).apply();
        return true;
    }

    private void stop() {
        if (!running) return;
        running = false;
        showing = false;
        main.removeCallbacksAndMessages(null);
        int[] at = quran.stop();
        prefs().edit().remove("quran_at").putInt("surah", at[0]).putInt("ayah", at[1])
                .putInt("picked", quran.picked()).putInt("reciter", quran.reciter()).apply();
    }

    @Override
    public void onDreamingStopped() {
        stop();
        super.onDreamingStopped();
    }

    @Override
    public void onDetachedFromWindow() {
        stop();
        io.shutdownNow();
        super.onDetachedFromWindow();
    }

    private void leave(String why) {
        Log.i(TAG, "closing: " + why);
        stop();
        wakeUp();
    }

    // ---- the adhan -----------------------------------------------------------------------------------------

    private List<Long> ownAdhans() {
        List<Long> out = new ArrayList<>();
        for (int d = 0; d < 2; d++) {
            LocalDate day = LocalDate.now().plusDays(d);
            for (int i = 0; i < 5; i++) {
                int t = times.adhan(day, i);
                if (t >= 0) out.add(millis(day, LocalTime.of(t / 60, t % 60)));
            }
        }
        return out;
    }

    private static long millis(LocalDate d, LocalTime t) {
        return d.atTime(t).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    private boolean adhanNow() {
        long now = System.currentTimeMillis();
        AudioManager am = getSystemService(AudioManager.class);
        for (long t : adhans) {
            if (now >= t - CLOSE_BEFORE_MS && now < t + 15_000) return true;
            if (now >= t && now < t + AFTER_MS && am.isMusicActive()) return true;
        }
        return false;
    }

    /** Every minute: today's adhan times from the prayer app itself, the date, and a small shift against burn-in. */
    private void minute() {
        if (running && kahfDue()) quran.go(quran.numbers().indexOf(KAHF));
        if (!running) return;
        main.removeCallbacks(minute);
        main.postDelayed(minute, 60_000);
        refreshHeader();
        header.setTranslationY(open == null ? (random.nextFloat() * 8 - 4) * px : 0);
        column.setTranslationX(open == null ? (random.nextFloat() * 6 - 3) * px : 0);
        schedule();
        io.execute(() -> {
            List<Long> all = ownAdhans();
            try (Cursor c = getContentResolver().query(INFO, new String[] {"kind", "text"}, null, null, null)) {
                while (c != null && c.moveToNext()) {
                    boolean tomorrow = "prayer_tomorrow".equals(c.getString(0));
                    if (!tomorrow && !"prayer".equals(c.getString(0))) continue;
                    String[] p = c.getString(1).split("\\|");
                    if (p.length < 2 || p[0].equals("Sunrise")) continue;
                    all.add(millis(LocalDate.now().plusDays(tomorrow ? 1 : 0), LocalTime.parse(p[1])));
                }
            } catch (RuntimeException e) {
                Log.w(TAG, "prayer app not read, using the calendar's own times: " + e);
            }
            main.post(() -> {
                adhans = all;
                if (running) schedule();
            });
        });
    }

    private void schedule() {
        long now = System.currentTimeMillis(), next = Long.MAX_VALUE;
        for (long t : adhans) if (t - CLOSE_BEFORE_MS > now) next = Math.min(next, t);
        main.removeCallbacks(quiet);
        main.removeCallbacks(close);
        if (next == Long.MAX_VALUE) return;
        main.postDelayed(quiet, Math.max(0, next - QUIET_BEFORE_MS - now));
        main.postDelayed(close, next - CLOSE_BEFORE_MS - now);
    }

    private void quietForAdhan() {
        if (running && sound()) {
            quran.sound(false);
            playing = false;
            paintTiles();
        }
    }

    private void closeForAdhan() {
        if (running) leave("the adhan is about to begin");
    }

    // ---- sound ---------------------------------------------------------------------------------------------

    /** The recitation is on now. The choice itself is remembered in "sound". */
    private boolean playing;

    private boolean sound() {
        return playing;
    }

    /** Another app or the adhan took the sound: it stays off until the calendar opens again. */
    private void soundEnded() {
        playing = false;
        paintTiles();
    }

    private void toggleSound() {
        if (!sound()) {
            startSound();
            return;
        }
        quran.sound(false);
        playing = false;
        prefs().edit().putBoolean("sound", false).apply();
        paintTiles();
        say("Recitation off");
    }

    /** Turns the recitation on, unless the adhan is near or another app is playing. */
    private void startSound() {
        if (nearAdhan()) {
            say("The Azaan is about to begin");
            return;
        }
        if (!quran.sound(true)) {
            say("Another app is playing, so the recitation stays off");
            return;
        }
        playing = true;
        prefs().edit().putBoolean("sound", true).apply();
        paintTiles();
        say("Recitation on  ·  " + quran.reciterName());
    }

    private boolean nearAdhan() {
        long now = System.currentTimeMillis();
        for (long t : adhans) if (now > t - QUIET_BEFORE_MS && now < t) return true;
        return false;
    }

    private void say(String s) {
        message.animate().cancel();
        message.setText(s);
        message.setAlpha(1f);
        message.animate().alpha(0f).setStartDelay(2600).setDuration(500).start();
    }

    // ---- the remote ----------------------------------------------------------------------------------------

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        boolean volume = k == KeyEvent.KEYCODE_VOLUME_UP || k == KeyEvent.KEYCODE_VOLUME_DOWN || k == KeyEvent.KEYCODE_VOLUME_MUTE;
        if (volume && sound()) return super.dispatchKeyEvent(e);   // the recitation's own volume
        if (e.getAction() != KeyEvent.ACTION_DOWN) return true;
        if (!running) return true;
        if (Log.isLoggable(TAG, Log.DEBUG)) Log.d(TAG, "key " + k + " on " + (surahs.open() || reciters.open() ? "a list" : surahs.focused() ? "Surahs" : reciters.focused() ? "Reciter" : choosing ? "tile " + chosen : "nothing"));
        if (surahs.open() || reciters.open()) return listKey(k, e.getRepeatCount());
        switch (k) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (e.getRepeatCount() > 0) return true;
                if (open != null) openMonth(null);
                choosing = false;
                surahs.focus(true);
                reciters.focus(false);
                stay();
                return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (k == KeyEvent.KEYCODE_DPAD_RIGHT && surahs.focused()) {
                    surahs.focus(false);
                    reciters.focus(true);
                    stay();
                    return true;
                }
                surahs.focus(false);
                reciters.focus(false);
                if (k == KeyEvent.KEYCODE_DPAD_RIGHT && choosing) {
                    stay();
                    return true;
                }
                if (!choosing) {
                    choosing = true;
                    chosen = months.indexOf(open != null ? open : clamp(YearMonth.now()));
                } else {
                    chosen = Math.floorMod(chosen + (k == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1), tiles.size());
                }
                stay();
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                if (surahs.focused() || reciters.focused()) {
                    if (e.getRepeatCount() == 0) (surahs.focused() ? surahs : reciters).open(true);
                    stay();
                    return true;
                }
                if (!choosing || e.getRepeatCount() > 0) break;
                if (chosen == months.size()) {
                    toggleSound();
                    stay();
                } else {
                    openMonth(months.get(chosen));
                }
                return true;
            case KeyEvent.KEYCODE_BACK:
                if (open == null) break;
                openMonth(null);
                return true;
            default:
        }
        if (e.getRepeatCount() == 0) leave("key " + k);
        return true;
    }

    /** A list is open: it has all the keys, and none of them closes the screensaver. */
    private boolean listKey(int k, int repeat) {
        Picker list = surahs.open() ? surahs : reciters;
        if (list == surahs && k == KeyEvent.KEYCODE_DPAD_RIGHT) {
            if (repeat == 0) toggleDefault(list.chosen());
        } else if (k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN) {
            list.move(k == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1);
        } else if (repeat == 0) {
            boolean ok = k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_NUMPAD_ENTER;
            list.open(false);
            if (ok) {
                if (list == surahs) quran.go(list.chosen());
                else {
                    quran.reciter(list.chosen());
                    credit();
                    reciters.invalidate();
                }
                if (!sound()) startSound();   // what was chosen is to be heard
            }
        }
        stay();
        return true;
    }

    private void toggleDefault(int index) {
        if (!quran.toggleDefault(index)) {
            say("At least one surah stays in the default list");
            return;
        }
        prefs().edit().putString("defaults", quran.defaults()).apply();
        surahs.invalidate();
        say(quran.name(index) + (quran.isDefault(index) ? " added to the default list" : " taken off the default list"));
    }

    private void stay() {
        for (Picker p : new Picker[] {surahs, reciters}) {
            p.animate().cancel();
            p.setAlpha(1f);
        }
        column.animate().cancel();
        column.setAlpha(1f);
        paintTiles();
        main.removeCallbacks(restTiles);
        main.postDelayed(restTiles, surahs.open() || reciters.open() ? LIST_MS : TILES_MS);
        if (open != null) {
            main.removeCallbacks(showPhotos);
            main.postDelayed(showPhotos, CALENDAR_MS);
        }
    }

    // ---- photos --------------------------------------------------------------------------------------------

    private void readPhotos() {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(getAssets().open("calendar/PHOTOS.txt"), "UTF-8"))) {
            for (String line; (line = r.readLine()) != null; ) {
                if (line.startsWith("#") || line.trim().isEmpty()) continue;
                String[] c = line.split("\\|");
                if (c.length >= 5) photos.add(new String[] {"calendar/photos/" + c[0], c[1], c[2], c[3] + ", " + c[4]});
            }
        } catch (Exception e) {
            Log.e(TAG, "photo list unreadable: " + e);
        }
    }

    private void showPhoto(ImageView view, int index) {
        if (photos.isEmpty()) return;
        String[] f = photos.get(index % photos.size());
        io.execute(() -> {
            Bitmap picture;
            try (InputStream in = getAssets().open(f[0])) {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inPreferredConfig = Bitmap.Config.ARGB_8888;
                picture = BitmapFactory.decodeStream(in, null, o);
            } catch (Exception | OutOfMemoryError e) {
                Log.w(TAG, f[0] + " not shown: " + e);
                return;
            }
            if (picture != null) picture.prepareToDraw();
            main.post(() -> {
                if (running && picture != null) reveal(view, picture, f);
            });
        });
    }

    /** The new photo fades in over the old one (or the old one fades away from it) while it slowly comes closer. */
    private void reveal(ImageView view, Bitmap picture, String[] f) {
        view.setImageBitmap(picture);
        view.animate().cancel();
        boolean in = random.nextBoolean();
        float from = in ? 1.0f : 1.07f, to = in ? 1.07f : 1.0f;
        view.setScaleX(from);
        view.setScaleY(from);
        view.animate().scaleX(to).scaleY(to).setDuration(PHOTO_MS + FADE_MS + 800)
                .setInterpolator(new android.view.animation.LinearInterpolator()).start();
        if (view == b) ViewFade.in(b, FADE_MS, () -> a.setImageDrawable(null));
        else ViewFade.out(b, FADE_MS, () -> b.setImageDrawable(null));
        for (TextView t : new TextView[] {name, place, credit}) {
            t.animate().alpha(0f).setDuration(500).withEndAction(() -> {
                name.setText(f[1]);
                place.setText(f[2]);
                photoBy = f[3];
                credit();
                t.animate().alpha(1f).setDuration(900).start();
            }).start();
        }
    }

    private String photoBy = "";

    private void credit() {
        credit.setText("Photo: " + photoBy + ", Wikimedia Commons   ·   Quran: tanzil.net   ·   Translation: Talal Itani, ClearQuran.com   ·   Recitation: "
                + quran.reciterName() + ", Quran.com / QuranicAudio   ·   Word timings: Quran.com, quran-align");
    }

    private void nextPhoto() {
        if (!running || photos.size() < 2) return;
        main.postDelayed(nextPhoto, PHOTO_MS);
        photo++;
        bOnTop = !bOnTop;
        showPhoto(bOnTop ? b : a, photo);
    }
}
