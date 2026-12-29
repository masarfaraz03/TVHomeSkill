package com.gathin.homeplus;

import android.util.Log;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.ContentObserver;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.net.Uri;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.FocusFinder;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Home Plus: a calm home screen with no app grid. Clock, Gregorian and Hijri dates and the next Islamic day; slowly
 * stepping headlines; the player, the day's rate and an Arabic word on the right; every app in a rail that slides
 * in from the left edge (Left, Menu or the ☰ button) and can be pinned open.
 */
public class HomeActivity extends Activity {
    private static final Uri NOW = Uri.parse("content://com.gathin.nowplaying/now");
    private static final Uri INFO = Uri.parse("content://com.gathin.homeinfo/items");
    private static final Uri LYRICS = Uri.parse("content://com.gathin.nowplaying/lyrics");
    /** The TV's own Live TV / inputs app: the first of these that is installed (Hisense, Xiaomi, Amlogic, Google). */
    private static final String[] LIVE_TV_APPS = {"com.mediatek.wwtv.tvcenter", "com.mitv.livetv",
            "com.xiaomi.mitv.tvplayer", "com.droidlogic.droidlivetv", "com.google.android.tv", "com.android.tv"};
    private String liveTv;
    private static final String[] DEFAULT_FAVOURITES = {"com.netflix.ninja", "com.google.android.youtube.tv",
            "com.amazon.amazonvideo.livingroom", "com.spotify.tv.android", "com.tgq.irfanulquran",
            "com.google.android.youtube.tvmusic", "com.vt.miracast"};
    /** Not apps a person opens from a list: this Home, the old launcher, and helpers that have their own buttons. */
    private static final Set<String> HIDDEN = new LinkedHashSet<>(Arrays.asList(
            "com.gathin.homeplus", "com.gathin.tvhome"));

    private static final long STEP_MS = 7000, STEP_ANIM_MS = 1500, MINUTE_MS = 60_000;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private SharedPreferences prefs;
    private float density;

    private View content, handle, newsCard, nowCard, nowDot;
    private ViewGroup rail;
    private ScrollView railScroll;
    private LinearLayout appList, newsRows;
    private TextView greeting, hijri, islamicDay, btnWifi, btnPin;
    private TextView nowApp, nowTitle, nowArtist, nowPlay;
    private TextView wordArabic, wordMeaning, quranArabic, quranRef, quranMeaning;
    private ImageView nowArt;
    private View markets;
    private ImageView heroImg;
    private TextView heroTitle, heroSub, heroBadge;
    private String heroKey = "";
    private final List<String[]> heroQueue = new ArrayList<>();
    private boolean heroSlide;
    private final Runnable suggestNext = () -> advanceHero();
    private android.animation.ObjectAnimator heroMotion;
    private android.webkit.WebView heroWeb;
    private final Runnable trailerStart = this::startTrailer;
    private long trailerBackoffUntil;
    private LinearLayout marketItems;
    /** The owner's Indian stocks: prices, day gain and overall P/L, under the markets strip. */
    private LinearLayout stocksCard;
    /** The US stocks and how far each is from its sell price, under that. */
    private LinearLayout usCard;
    /** India, IPL and other notable cricket, under that. */
    private LinearLayout cricketCard;
    // Media rows and the futuristic touches: the sweeping scan line, the markets ticker and the words pane.
    private static final Uri POSTER = Uri.parse("content://com.gathin.homeinfo/poster/");
    private static final Uri STORY = Uri.parse("content://com.gathin.homeinfo/story/");
    private String picksShown = "", storiesShown = "", tickerShown = "";
    private ScrollView contentScroll;
    private android.animation.ObjectAnimator words;
    private final java.util.Random random = new java.util.Random();

    /**
     * One media row that drifts by itself. Its speed eases toward a target that changes every few seconds, and now
     * and then the target points the other way for a while, so the rows slow, stop, turn and pick up again. A row
     * holds still while the remote is in it. A tile that leaves one end goes round to the other, so it never runs out.
     */
    private final class Lane {
        final View block;
        final android.widget.HorizontalScrollView scroll;
        final LinearLayout row;
        final int home;          // +1: content moves right to left; -1: left to right
        float velocity, target, carry;
        long nextChange;

        Lane(View block, android.widget.HorizontalScrollView scroll, LinearLayout row, int home) {
            this.block = block;
            this.scroll = scroll;
            this.row = row;
            this.home = home;
            target = velocity = home * 40;
        }

        void tick(long now) {
            if (block.getVisibility() != View.VISIBLE || row.getChildCount() < 3 || row.getWidth() <= scroll.getWidth()) return;
            if (row.hasFocus()) {
                velocity = 0;
                carry = 0;
                return;
            }
            if (now >= nextChange) {
                boolean turn = random.nextFloat() < 0.18f;
                float speed = 18 + random.nextFloat() * 52;
                target = (turn ? -home : home) * speed * (turn ? 0.6f : 1f);
                nextChange = now + (turn ? 2500 + random.nextInt(2500) : 5000 + random.nextInt(6000));
            }
            velocity += (target - velocity) * 0.03f;
            carry += velocity * density / 60f;
            int step = (int) carry;
            if (step == 0) return;
            carry -= step;
            if (step > 0) {
                scroll.scrollBy(step, 0);
                View first = row.getChildAt(0);
                int span = span(first);
                if (scroll.getScrollX() >= span + row.getPaddingStart()) {
                    row.removeViewAt(0);
                    row.addView(first);
                    scroll.scrollBy(-span, 0);
                }
            } else {
                if (scroll.getScrollX() + step <= row.getPaddingStart()) {
                    View last = row.getChildAt(row.getChildCount() - 1);
                    row.removeViewAt(row.getChildCount() - 1);
                    row.addView(last, 0);
                    scroll.scrollBy(span(last), 0);
                }
                scroll.scrollBy(step, 0);
            }
        }

        private int span(View v) {
            int w = v.getWidth() > 0 ? v.getWidth() : v.getLayoutParams().width;
            return w + ((ViewGroup.MarginLayoutParams) v.getLayoutParams()).getMarginEnd();
        }
    }

    private Lane storiesLane;
    private final List<Lane> lanes = new ArrayList<>();
    private final Runnable laneTick = new Runnable() {
        @Override public void run() {
            if (!resumed) return;
            content.postOnAnimation(this);
            long now = android.os.SystemClock.uptimeMillis();
            for (Lane l : lanes) l.tick(now);
        }
    };
    private android.animation.ObjectAnimator ticker, scan;
    private long artShown = -1;
    /** Pinned rail: the screen is narrower, so the market strip uses a smaller size. */
    private float marketScale = 1f;
    /** Prices on their own thread, so a slow answer never holds up the rest of Home. */
    private final java.util.concurrent.ExecutorService stocksIo = java.util.concurrent.Executors.newSingleThreadExecutor();
    /** "Isha|18:45|2026-11-02" from the Today app: shown after the greeting. */
    private volatile String nextAdhan;
    /** Music stays on Home this long after it stops; a video's still picture for this long. */
    private static final long MUSIC_KEEP_MS = 60_000, VIDEO_KEEP_MS = 3 * 3_600_000L;
    private static final Uri ART = Uri.parse("content://com.gathin.nowplaying/art");
    private View lastContentFocus, lastRailFocus;
    private boolean railOpen, pinned, resumed;
    private String newsShown = "";
    private int rowHeight;

    private final ContentObserver nowObserver = new ContentObserver(main) {
        @Override public void onChange(boolean self) { loadNow(); }
    };
    private final ContentObserver infoObserver = new ContentObserver(main) {
        /** At once after a quiet minute, else once at the end of it: reading makes Home Info refresh what is stale and
            announce it again, so with a source that keeps failing the two would otherwise go round many times a second. */
        @Override public void onChange(boolean self) {
            long wait = infoRead + MINUTE_MS - android.os.SystemClock.uptimeMillis();
            main.removeCallbacks(infoLater);
            if (wait <= 0) infoLater.run(); else main.postDelayed(infoLater, wait);
        }
    };
    private long infoRead = -MINUTE_MS;
    private final Runnable infoLater = () -> { infoRead = android.os.SystemClock.uptimeMillis(); loadInfo(); };
    private final BroadcastReceiver packages = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { loadApps(null); }
    };
    private final Runnable minute = new Runnable() {
        @Override public void run() {
            updateDates();
            if (morning != null) fillMorning();
            loadInfo();
            main.postDelayed(this, MINUTE_MS);
        }
    };
    private final Runnable step = this::stepNews;

    // Background pictures, from the same set as the screensaver (assets/wallpapers), one every minute.
    private static final long BG_MS = 60_000;
    private ImageView bgA, bgB;
    private boolean bgAOnTop = true;
    private String[] bgPictures = new String[0];
    private int bgIndex;
    private final Runnable nextBackground = this::nextBackground;
    private TextView btnAdhan;
    private boolean adhanOn = true;

    // Lyrics: the lines (start ms, or -1 for plain text), and where the track was when last asked.
    private String lyricKey = "", lyricKind = "none";
    private final List<Long> lyricAt = new ArrayList<>();
    private final List<String> lyricText = new ArrayList<>();
    private long lyricPos, lyricPosAt;
    private boolean lyricPlaying;
    private int lyricShown = -2;
    private View lyricWindow;
    private TextView lyricLine;
    private final Runnable lyricTick = this::lyricTick;
    /** A light re-check of the player every few seconds, in case a player changed without telling anyone. */
    private final Runnable nowPoll = new Runnable() {
        @Override public void run() {
            if (!resumed) return;
            loadNow();
            main.postDelayed(this, 5000);
        }
    };

    // ---- lifecycle -------------------------------------------------------------------------------------

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.home);
        prefs = getSharedPreferences("home", MODE_PRIVATE);
        density = getResources().getDisplayMetrics().density;
        rowHeight = dp(78);

        content = findViewById(R.id.content);
        bgA = findViewById(R.id.bgA);
        bgB = findViewById(R.id.bgB);
        try {
            String[] all = getAssets().list("wallpapers");
            if (all != null) {
                Arrays.sort(all);
                bgPictures = all;
            }
        } catch (Exception ignored) {
        }
        bgIndex = (int) ((System.currentTimeMillis() / BG_MS) % Math.max(1, bgPictures.length));
        btnAdhan = findViewById(R.id.btnAdhan);
        btnAdhan.setOnClickListener(v -> toggleAdhan());
        findViewById(R.id.btnDream).setOnClickListener(v -> startScreensaver());
        findViewById(R.id.btnAdhanTest).setOnClickListener(v -> testAdhan());
        rail = findViewById(R.id.rail);
        handle = findViewById(R.id.handle);
        handle.setVisibility(View.GONE);
        railScroll = findViewById(R.id.railScroll);
        appList = findViewById(R.id.appList);
        newsCard = findViewById(R.id.newsCard);
        newsRows = findViewById(R.id.newsRows);
        nowCard = findViewById(R.id.nowCard);
        nowDot = findViewById(R.id.nowDot);
        greeting = findViewById(R.id.greeting);
        hijri = findViewById(R.id.hijri);
        islamicDay = findViewById(R.id.islamicDay);
        btnWifi = findViewById(R.id.btnWifi);
        btnPin = findViewById(R.id.btnPin);
        setupAccent();
        nowApp = findViewById(R.id.nowApp);
        nowTitle = findViewById(R.id.nowTitle);
        nowArtist = findViewById(R.id.nowArtist);
        nowPlay = findViewById(R.id.nowPlay);
        wordArabic = findViewById(R.id.wordArabic);
        wordMeaning = findViewById(R.id.wordMeaning);
        quranArabic = findViewById(R.id.quranArabic);
        quranRef = findViewById(R.id.quranRef);
        quranMeaning = findViewById(R.id.quranMeaning);
        nowArt = findViewById(R.id.nowArt);
        markets = findViewById(R.id.markets);
        heroImg = findViewById(R.id.heroImg);
        heroTitle = findViewById(R.id.heroTitle);
        heroSub = findViewById(R.id.heroSub);
        heroBadge = findViewById(R.id.heroBadge);
        View heroBox = findViewById(R.id.hero);
        heroBox.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(28)); }
        });
        heroBox.setClipToOutline(true);
        heroBox.setFocusable(true);
        android.graphics.drawable.StateListDrawable rim = new android.graphics.drawable.StateListDrawable();
        GradientDrawable lit = new GradientDrawable();
        lit.setCornerRadius(dp(28));
        lit.setStroke(dp(3), Color.WHITE);
        rim.addState(new int[] {android.R.attr.state_focused}, lit);
        heroBox.setForeground(rim);
        heroBox.setOnClickListener(v -> {
            int at = queueIndex();
            if (at >= 0) openPick(heroQueue.get(at)[0], heroQueue.get(at)[3]);
        });
        setupTrailerView((FrameLayout) heroBox);
        getWindow().getDecorView().getViewTreeObserver().addOnGlobalFocusChangeListener((o, n) -> trailerZoneChanged());
        marketItems = findViewById(R.id.marketItems);
        stocksCard = findViewById(R.id.stocksCard);
        usCard = findViewById(R.id.usCard);
        cricketCard = findViewById(R.id.cricketCard);
        HomeOptions.prefs(this).registerOnSharedPreferenceChangeListener(optionsChanged);
        applyOptions();
        stocksCard.setOnClickListener(v -> start(new Intent(this, StocksActivity.class)));
        contentScroll = findViewById(R.id.contentScroll);
        storiesLane = makeLane("Top stories", "World · India · US · Tech, with pictures · OK opens the story", -1);
        findViewById(R.id.wordsLine).addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol) v.post(this::startWords);
        });
        // The "scroll down for apps" capsule sits exactly on the bottom edge of the first screen, whatever the rows
        // above it measure: its top margin takes up any gap.
        contentScroll.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> v.post(this::pinAppsHint));
        content.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (b - t != ob - ot) v.post(this::pinAppsHint);
        });
        // The panes clip to their own rounded shape, so gliding text never draws over the greeting or the buttons.
        findViewById(R.id.wordsWindow).setClipToOutline(true);
        findViewById(R.id.tickerScroll).setClipToOutline(true);
        // A scroll view turns itself focusable whatever the layout says: the remote would stop on it with nothing lit.
        findViewById(R.id.tickerScroll).setFocusable(false);
        findViewById(R.id.wordsWindow).addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol) v.post(this::startWords);
        });
        // A soft cyan glow behind the clock digits.
        ((TextView) findViewById(R.id.clock)).setShadowLayer(dp(16), 0, 0, 0x9922D3EE);
        // The scan line sweeps top to bottom over 9 seconds, then rests; animated on the render thread only.
        View scanLine = findViewById(R.id.scan);
        scanLine.setTranslationY(-dp(160));
        scan = android.animation.ObjectAnimator.ofFloat(scanLine, View.TRANSLATION_Y, -dp(160),
                getResources().getDisplayMetrics().heightPixels + dp(20));
        scan.setDuration(9000);
        scan.setStartDelay(6000);
        scan.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        scan.setInterpolator(new android.view.animation.LinearInterpolator());
        nowArt.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(14)); }
        });
        nowArt.setClipToOutline(true);
        lyricWindow = findViewById(R.id.lyricWindow);
        lyricLine = findViewById(R.id.lyricText);

        findViewById(R.id.btnApps).setOnClickListener(v -> openRail());
        // 🎙 opens the TV's own Google Assistant (the same as the remote's mic button); TV Agent if there is none.
        findViewById(R.id.btnAssistant).setOnClickListener(v -> openAssistant());
        findViewById(R.id.btnInputs).setOnClickListener(v -> showInputs());
        findViewById(R.id.btnCast).setOnClickListener(v -> showCast());
        btnWifi.setOnClickListener(v -> start(new Intent(Settings.ACTION_WIFI_SETTINGS)));
        findViewById(R.id.btnSettings).setOnClickListener(v -> start(new Intent(Settings.ACTION_SETTINGS)));
        newsCard.setOnClickListener(v -> start(new Intent().setComponent(
                new ComponentName("com.gathin.homeinfo", "com.gathin.homeinfo.TodayActivity"))));
        findViewById(R.id.nowPrev).setOnClickListener(v -> media("previous"));
        nowPlay.setOnClickListener(v -> media("toggle"));
        findViewById(R.id.nowNext).setOnClickListener(v -> media("next"));
        findViewById(R.id.nowOpen).setOnClickListener(v -> openPlayer());
        btnPin.setOnClickListener(v -> setPinned(!pinned));

        // Every focusable in the content gently scales up, the "selected" cue across the screen.
        for (int id : new int[] {R.id.btnApps, R.id.btnAssistant, R.id.btnAdhan, R.id.btnDream, R.id.btnAdhanTest, R.id.btnInputs, R.id.btnCast, R.id.btnWifi, R.id.btnSettings,
                R.id.nowPrev, R.id.nowPlay, R.id.nowNext, R.id.nowOpen, R.id.btnPin}) {
            View v = findViewById(id);
            v.setOnFocusChangeListener((view, focused) -> view.animate().scaleX(focused ? 1.08f : 1f)
                    .scaleY(focused ? 1.08f : 1f).setDuration(160).start());
        }
        newsCard.setOnFocusChangeListener((view, focused) -> view.animate().scaleX(focused ? 1.01f : 1f)
                .scaleY(focused ? 1.01f : 1f).setDuration(200).start());

        // Whole headlines only: the rows share the window's height exactly, so none is ever cut in half.
        findViewById(R.id.newsWindow).addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int h = b - t;
            if (h <= 0 || h == ob - ot) return;
            // Two at least: with the picks row below, the card is shorter. A row too short for two lines shows its
            // headline on one line, ending in "…", rather than cut through the middle of the second.
            int rows = Math.max(2, Math.round(h / (float) dp(80)));
            rowHeight = h / rows;
            for (int i = 0; i < newsRows.getChildCount(); i++) {
                View row = newsRows.getChildAt(i);
                row.getLayoutParams().height = rowHeight;
                ((TextView) ((ViewGroup) row).getChildAt(1)).setMaxLines(headlineLines());
            }
            newsRows.requestLayout();
        });
        // The words card shows only when it fits whole under the player card; never squeezed.
        setPinned(prefs.getBoolean("pinned", false));
        getWindow().getDecorView().getViewTreeObserver().addOnGlobalFocusChangeListener((oldF, newF) -> {
            if (newF == null) return;
            if (pinned) setRailWide(inRail(newF));
            // Unpinned, the rail closes as soon as focus leaves it, whichever way it left.
            else if (railOpen && !inRail(newF)) closeRail(false);
        });
        loadApps(null);

        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addAction(Intent.ACTION_PACKAGE_CHANGED);
        f.addDataScheme("package");
        registerReceiver(packages, f);

        // Cards rise in once, the first time Home draws.
        content.setAlpha(0f);
        content.setTranslationY(dp(14));
        content.animate().alpha(1f).translationY(0).setDuration(450).setInterpolator(new DecelerateInterpolator()).start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        KeyService.ensure(this, main);
        io.execute(() -> AppCloser.run(getApplicationContext()));
        updateDates();
        updateWifi();
        try {
            getContentResolver().registerContentObserver(NOW, false, nowObserver);
            getContentResolver().registerContentObserver(INFO, false, infoObserver);
        } catch (SecurityException ignored) {
        }
        loadNow();
        loadInfo();
        loadStocks();
        loadCricket();
        morningIfDue();
        main.removeCallbacks(minute);
        main.postDelayed(minute, MINUTE_MS);
        main.removeCallbacks(step);
        main.postDelayed(step, STEP_MS);
        main.removeCallbacks(nextBackground);
        main.postDelayed(nextBackground, BG_MS);
        main.removeCallbacks(nowPoll);
        main.postDelayed(nowPoll, 5000);
        if (scan.isPaused()) scan.resume();
        else if (!scan.isStarted()) scan.start();
        if (ticker != null && ticker.isPaused()) ticker.resume();
        content.removeCallbacks(laneTick);
        content.postOnAnimation(laneTick);
        if (words != null && words.isPaused()) words.resume();
        if (getCurrentFocus() == null) focusDefault();
        armAmbient();
    }

    // ---- accent colour -----------------------------------------------------------------------------------

    private static final int[] ACCENTS = {0xFFE9C46A, 0xFF22D3EE, 0xFFF472B6, 0xFF34D399, 0xFF60A5FA};
    private static final String[] ACCENT_NAMES = {"Gold", "Teal", "Rose", "Green", "Blue"};

    private int accent() {
        return ACCENTS[Math.max(0, Math.min(ACCENTS.length - 1, prefs.getInt("accent", 0)))];
    }

    /** Colours the avatar, the Islamic-day line, the OK-to-open pill and the lit prayer pill. */
    private void applyAccent() {
        int c = accent();
        TextView av = findViewById(R.id.avatar);
        if (!avatarPhoto()) {
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(c);
            av.setBackground(g);
        }
        islamicDay.setTextColor(c);
        ambientBackground(c);
        GradientDrawable pill = new GradientDrawable();
        pill.setCornerRadius(dp(20));
        pill.setColor(c);
        findViewById(R.id.heroOpen).setBackground(pill);
        if (chipPrayers != null) showPrayerChips(null, null);
    }

    /** Your photo (assets/avatar.jpg, kept out of git) as a round avatar; false when the file is not there. */
    private boolean avatarPhoto() {
        TextView av = findViewById(R.id.avatar);
        try (java.io.InputStream in = getAssets().open("avatar.jpg")) {
            android.graphics.Bitmap bmp = android.graphics.BitmapFactory.decodeStream(in);
            if (bmp == null) return false;
            av.setBackground(new android.graphics.drawable.BitmapDrawable(getResources(), bmp));
            av.setOutlineProvider(new ViewOutlineProvider() {
                @Override public void getOutline(View v, Outline o) { o.setOval(0, 0, v.getWidth(), v.getHeight()); }
            });
            av.setClipToOutline(true);
            av.setText("");
            return true;
        } catch (java.io.IOException noPhoto) {
            return false;
        }
    }

    /** Dark tonal base with two soft glows: the accent top right, a quiet violet bottom left. */
    private void ambientBackground(int accent) {
        GradientDrawable base = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {0xFF16171D, 0xFF0A0B0F});
        GradientDrawable glowA = new GradientDrawable();
        glowA.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        glowA.setGradientCenter(0.88f, 0.08f);
        glowA.setGradientRadius(dp(560));
        glowA.setColors(new int[] {(accent & 0x00FFFFFF) | 0x47000000, accent & 0x00FFFFFF});
        GradientDrawable glowB = new GradientDrawable();
        glowB.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        glowB.setGradientCenter(0.06f, 0.98f);
        glowB.setGradientRadius(dp(560));
        glowB.setColors(new int[] {0x335B5BFF, 0x005B5BFF});
        findViewById(R.id.root).setBackground(new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[] {base, glowA, glowB}));
    }

    private void setupAccent() {
        View av = findViewById(R.id.avatar);
        av.setFocusable(true);
        av.setClickable(true);
        av.setContentDescription("Change accent colour");
        av.setOnFocusChangeListener((v, f) -> v.animate().scaleX(f ? 1.25f : 1f).scaleY(f ? 1.25f : 1f).setDuration(160).start());
        av.setOnClickListener(v -> {
            int next = (prefs.getInt("accent", 0) + 1) % ACCENTS.length;
            prefs.edit().putInt("accent", next).apply();
            applyAccent();
            Toast.makeText(this, "Accent: " + ACCENT_NAMES[next], Toast.LENGTH_SHORT).show();
        });
        applyAccent();
    }

    // ---- left alone: the prayer calendar -----------------------------------------------------------------

    private final Runnable ambientOn = this::showAmbient;

    private static final long IDLE_SLEEP_MS = 10 * 60 * 1000;
    /** True: the TV goes to standby after ten idle minutes, as before 26 December 2026. False: it stays on and the prayer calendar shows. */
    private static final boolean IDLE_OFF = false;
    private static final long SLEEP_LEAD_MS = 70 * 1000;   // the Sleep Timer warns a minute before it sleeps
    private final Runnable idleSleep = this::idleSleep;

    /** Ten minutes with no key on Home: start the Sleep Timer add-on's 70-second countdown (warning, then standby). */
    private void idleSleep() {
        if (!resumed) return;
        android.media.AudioManager am = (android.media.AudioManager) getSystemService(Context.AUDIO_SERVICE);
        if (am.isMusicActive()) {          // the Adhan, music or a trailer is playing: not idle, look again in a minute
            main.postDelayed(idleSleep, 60000);
            return;
        }
        try {
            sendBroadcast(new Intent("io.github.luyzfernando08.sleeptimer.TEST").putExtra("seconds", 70)
                    .setComponent(new ComponentName("io.github.luyzfernando08.sleeptimer", "io.github.luyzfernando08.sleeptimer.AlarmReceiver")));
        } catch (RuntimeException noTimer) {
            // Sleep Timer add-on not installed: nothing to do
        }
    }

    /** (Re)starts the idle timer: on any key, and on coming back to Home. */
    private void armAmbient() {
        main.removeCallbacks(idleSleep);
        if (IDLE_OFF && resumed) main.postDelayed(idleSleep, IDLE_SLEEP_MS - SLEEP_LEAD_MS);
        main.removeCallbacks(ambientOn);
        if (resumed) main.postDelayed(ambientOn, clockMinutes * 60_000L);
    }

    /** Left alone on Home: the prayer calendar. Asked again later in case an adhan closed it or was just on. */
    private void showAmbient() {
        if (!resumed) return;
        main.postDelayed(ambientOn, clockMinutes * 60_000L);
        if (CalendarDream.showing) return;
        stopTrailer();
        startScreensaver();
    }

    @Override
    protected void onPause() {
        main.removeCallbacks(ambientOn);
        main.removeCallbacks(idleSleep);
        closeMorning();
        main.removeCallbacks(cricketTick);
        stopTrailer();
        super.onPause();
        resumed = false;
        getContentResolver().unregisterContentObserver(nowObserver);
        getContentResolver().unregisterContentObserver(infoObserver);
        main.removeCallbacks(infoLater);
        main.removeCallbacks(minute);
        main.removeCallbacks(step);
        main.removeCallbacks(lyricTick);
        main.removeCallbacks(stocksTick);
        main.removeCallbacks(nowPoll);
        main.removeCallbacks(nextBackground);
        lyricLine.animate().cancel();
        lyricShown = -2;
        scan.pause();
        if (ticker != null) ticker.pause();
        content.removeCallbacks(laneTick);
        if (words != null) words.pause();
    }

    @Override
    protected void onDestroy() {
        unregisterReceiver(packages);
        HomeOptions.prefs(this).unregisterOnSharedPreferenceChangeListener(optionsChanged);
        io.shutdownNow();
        stocksIo.shutdownNow();
        super.onDestroy();
    }

    /** Home pressed while on Home: close the rail and go back to the first thing on the screen. */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        closeMorning();
        if (intent.getBooleanExtra("morning", false)) showMorning();   // to see it at any time
        if (railOpen && !pinned) closeRail(false);
        if (appsOpen()) closeApps();
        focusDefault();
        contentScroll.smoothScrollTo(0, 0);
    }

    @Override
    public void onBackPressed() {
        View f = getCurrentFocus();
        if (appsOpen()) closeApps();
        else if (railOpen && !pinned) closeRail(true);
        else if (f != null && inRail(f)) focusContent();
        // Home has nowhere to go back to.
    }

    // ---- keys: the rail ----------------------------------------------------------------------------------

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        armAmbient();
        if (morning != null) {
            if (e.getAction() == KeyEvent.ACTION_DOWN) morningKey = e.getKeyCode();
            else if (morningKey == e.getKeyCode()) closeMorning();   // on the way up, so nothing under it gets half a press
            return true;
        }
        if (movingPkg != null && e.getAction() == KeyEvent.ACTION_DOWN) {
            switch (e.getKeyCode()) {
                case KeyEvent.KEYCODE_DPAD_LEFT: moveBy(-1); return true;
                case KeyEvent.KEYCODE_DPAD_RIGHT: moveBy(1); return true;
                case KeyEvent.KEYCODE_DPAD_UP: moveBy(-APPS_PER_LINE); return true;
                case KeyEvent.KEYCODE_DPAD_DOWN: moveBy(APPS_PER_LINE); return true;
                case KeyEvent.KEYCODE_DPAD_CENTER:
                case KeyEvent.KEYCODE_ENTER:
                case KeyEvent.KEYCODE_BACK: finishMove(); return true;
                default:
            }
        }
        if (movingPkg != null && e.getAction() == KeyEvent.ACTION_UP) return true;
        if (appsOpen()) {
            // The arrows stay inside the page: past its edges are only things that are off the screen.
            int dir = e.getKeyCode() == KeyEvent.KEYCODE_DPAD_LEFT ? View.FOCUS_LEFT
                    : e.getKeyCode() == KeyEvent.KEYCODE_DPAD_RIGHT ? View.FOCUS_RIGHT
                    : e.getKeyCode() == KeyEvent.KEYCODE_DPAD_UP ? View.FOCUS_UP
                    : e.getKeyCode() == KeyEvent.KEYCODE_DPAD_DOWN ? View.FOCUS_DOWN : 0;
            ViewGroup grid = openGrid();
            View f = getCurrentFocus();
            if (dir != 0 && e.getAction() == KeyEvent.ACTION_DOWN && f != null && grid.hasFocus()
                    && FocusFinder.getInstance().findNextFocus(grid, f, dir) == null) return true;
            return super.dispatchKeyEvent(e);
        }
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            View f = getCurrentFocus();
            boolean inRail = f != null && inRail(f);
            // In the rail, keys never leave it by accident: nothing is left of it (tiles scrolled off the screen's
            // left edge would otherwise take the focus and close the rail), and Up/Down stop at its ends.
            if (inRail) {
                int k = e.getKeyCode();
                if (k == KeyEvent.KEYCODE_DPAD_LEFT) return true;
                if ((k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN)
                        && FocusFinder.getInstance().findNextFocus((ViewGroup) rail, f,
                        k == KeyEvent.KEYCODE_DPAD_UP ? View.FOCUS_UP : View.FOCUS_DOWN) == null) return true;
            }
            switch (e.getKeyCode()) {
                case KeyEvent.KEYCODE_DPAD_LEFT:
                    if (!inRail) {
                        // The media rows go round without end, so there is always a tile further left; Left on the
                        // leftmost tile you can see opens the apps instead, the same as from the edge of the screen.
                                        if (atLeftEdgeOfRow(f)) {
                            openRail();
                            return true;
                        }
                        View next = f == null ? null
                                : FocusFinder.getInstance().findNextFocus((ViewGroup) content, f, View.FOCUS_LEFT);
                        if (next == null) {
                            openRail();
                            return true;
                        }
                    }
                    break;
                case KeyEvent.KEYCODE_DPAD_RIGHT:
                    // At the end of a row of tiles the remote stays put; it used to jump up to the settings button.
                    if (f != null && f.getParent() instanceof ViewGroup && f.getParent().getParent() instanceof ViewGroup) {
                        ViewGroup row = (ViewGroup) f.getParent().getParent();
                        if (row.getId() == R.id.appsRow
                                && FocusFinder.getInstance().findNextFocus(row, f, View.FOCUS_RIGHT) == null) return true;
                    }
                    if (inRail && f.getParent() == appList) {
                        if (pinned) focusContent();
                        else closeRail(true);
                        return true;
                    }
                    break;
                case KeyEvent.KEYCODE_MENU:
                    if (railOpen && !pinned) closeRail(true);
                    else openRail();
                    return true;
                default:
            }
        }
        return super.dispatchKeyEvent(e);
    }

    /** A tile in a media row whose left edge is at (or past) the left of what the row shows. */
    private boolean atLeftEdgeOfRow(View f) {
        if (f == null) return false;
        for (Lane l : lanes) {
            if (f.getParent() == l.row) return f.getLeft() - l.scroll.getScrollX() <= dp(30);
        }
        return false;
    }

    private boolean inRail(View v) {
        for (View p = v; p != null; p = p.getParent() instanceof View ? (View) p.getParent() : null) {
            if (p == rail) return true;
        }
        return false;
    }

    private void openRail() {
        if (true) return;   // the left apps rail is gone: apps are the Apps row and grid on the page
        View f = getCurrentFocus();
        if (f != null && !inRail(f)) lastContentFocus = f;
        if (!railOpen) {
            railOpen = true;
            rail.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            rail.animate().translationX(0).setDuration(320).setInterpolator(new PathInterpolator(0.2f, 0.9f, 0.3f, 1f)).start();
            handle.animate().alpha(0f).setDuration(200).start();
            if (!pinned) content.animate().alpha(0.35f).translationX(dp(60)).setDuration(320).start();
        }
        View target = lastRailFocus != null && lastRailFocus.getParent() == appList ? lastRailFocus
                : appList.getChildCount() > 0 ? appList.getChildAt(0) : btnPin;
        target.requestFocus();
    }

    private void closeRail(boolean refocus) {
        if (pinned) return;
        railOpen = false;
        View f = getCurrentFocus();
        if (f != null && inRail(f)) lastRailFocus = f;
        rail.animate().translationX(-dp(340)).setDuration(260).setInterpolator(new DecelerateInterpolator()).start();
        handle.animate().alpha(1f).setDuration(260).start();
        content.animate().alpha(1f).translationX(0).setDuration(260).start();
        rail.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        if (refocus) focusContent();
    }

    private void setPinned(boolean pin) {
        pinned = pin;
        prefs.edit().putBoolean("pinned", pin).apply();
        btnPin.setText(pin ? "Unpin" : "Pin");
        // Pinned, the rail is a slim column of icons beside the screen; it widens while focus is in it.
        content.setPadding(dp(pin ? 150 : 64), content.getPaddingTop(), content.getPaddingRight(), content.getPaddingBottom());
        View f = getCurrentFocus();
        setRailWide(!pin || (f != null && inRail(f)));
        setCompact(pin);
        if (pin) {
            railOpen = true;
            rail.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            rail.animate().translationX(0).setDuration(240).start();
            content.animate().alpha(1f).translationX(0).setDuration(240).start();
            handle.setAlpha(0f);
        } else if (railOpen) {
            railOpen = true;   // stays open until focus leaves it; closeRail does the rest
            content.animate().alpha(0.35f).translationX(dp(60)).setDuration(240).start();
        } else {
            rail.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
            rail.setTranslationX(-dp(340));
            handle.setAlpha(1f);
        }
    }

    /** Wide: names beside the icons (the open rail, or a pinned rail with focus in it). Slim: icons only. */
    private void setRailWide(boolean wide) {
        ViewGroup.LayoutParams lp = rail.getLayoutParams();
        int width = dp(wide ? 320 : 128);
        if (lp.width != width) {
            lp.width = width;
            rail.setLayoutParams(lp);
        }
        findViewById(R.id.railTitle).setVisibility(wide ? View.VISIBLE : View.GONE);
        findViewById(R.id.railHint).setVisibility(wide ? View.VISIBLE : View.GONE);
        for (int i = 0; i < appList.getChildCount(); i++) {
            View label = ((ViewGroup) appList.getChildAt(i)).getChildAt(1);
            label.setVisibility(wide ? View.VISIBLE : View.GONE);
        }
        if (pinned) content.animate().alpha(wide ? 0.45f : 1f).setDuration(200).start();
    }

    /** Pinned, the screen is narrower: the right-hand cards step down a size so the headlines keep their room. */
    private void setCompact(boolean compact) {
        View column = findViewById(R.id.rightColumn);
        ViewGroup.LayoutParams lp = column.getLayoutParams();
        lp.width = dp(compact ? 360 : 420);
        column.setLayoutParams(lp);
        nowTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, compact ? 17 : 20);
        nowArtist.setTextSize(TypedValue.COMPLEX_UNIT_SP, compact ? 13 : 15);
        lyricLine.setTextSize(TypedValue.COMPLEX_UNIT_SP, compact ? 14 : 16);
        wordArabic.setTextSize(TypedValue.COMPLEX_UNIT_SP, compact ? 15 : 17);
        quranArabic.setTextSize(TypedValue.COMPLEX_UNIT_SP, compact ? 15 : 17);
        marketScale = compact ? 0.84f : 1f;
        if (marketItems != null) loadInfo();
        ViewGroup.LayoutParams al = nowArt.getLayoutParams();
        al.height = dp(compact ? 84 : 96);
        nowArt.setLayoutParams(al);
        float s = compact ? 0.86f : 1f;
        for (int id : new int[] {R.id.nowPrev, R.id.nowPlay, R.id.nowNext}) {
            View b = findViewById(id);
            ViewGroup.LayoutParams bl = b.getLayoutParams();
            int base = id == R.id.nowPlay ? 56 : 48;
            bl.width = bl.height = dp(base * s);
            b.setLayoutParams(bl);
        }
    }

    private void focusContent() {
        if (lastContentFocus != null && lastContentFocus.isShown() && lastContentFocus.requestFocus()) return;
        focusDefault();
    }

    /** The first button: the page stays at the top, and no media row is held still by the focus. */
    private void focusDefault() {
        findViewById(R.id.btnAssistant).requestFocus();
    }

    // ---- apps ------------------------------------------------------------------------------------------

    private static final class App {
        String label, pkg;
        ComponentName component;
        Drawable art;
        boolean banner;
    }

    /** Builds the rail off the main thread; keepFocus is a package to focus again after a rebuild. */
    private void loadApps(String keepFocus) {
        io.execute(() -> {
            PackageManager pm = getPackageManager();
            List<App> apps = new ArrayList<>();
            Set<String> seen = new LinkedHashSet<>();
            for (String cat : new String[] {Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
                for (ResolveInfo r : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(cat), 0)) {
                    String pkg = r.activityInfo.packageName;
                    if (HIDDEN.contains(pkg) || !seen.add(pkg)) continue;
                    App a = new App();
                    a.pkg = pkg;
                    a.label = r.loadLabel(pm).toString();
                    a.component = new ComponentName(pkg, r.activityInfo.name);
                    Drawable banner = r.activityInfo.loadBanner(pm);
                    if (banner == null) banner = r.activityInfo.applicationInfo.loadBanner(pm);
                    a.banner = banner != null;
                    a.art = banner != null ? banner : r.loadIcon(pm);
                    apps.add(a);
                }
            }
            List<String> favs = favourites();
            List<String> order = appOrder();
            Collections.sort(apps, (x, y) -> {
                // A saved order (from moving apps) comes first; apps it does not know yet go after, as before.
                int ox = order.indexOf(x.pkg), oy = order.indexOf(y.pkg);
                if (ox >= 0 || oy >= 0) return ox < 0 ? 1 : oy < 0 ? -1 : ox - oy;
                int fx = favs.indexOf(x.pkg), fy = favs.indexOf(y.pkg);
                if (fx >= 0 || fy >= 0) return fx < 0 ? 1 : fy < 0 ? -1 : fx - fy;
                return x.label.compareToIgnoreCase(y.label);
            });
            main.post(() -> showApps(apps, favs, keepFocus));
        });
    }

    private void showApps(List<App> apps, List<String> favs, String keepFocus) {
        shownApps = apps;
        showAppsGrid(apps, favs);
        appList.removeAllViews();
        View focus = null;
        for (App a : apps) {
            View item = appItem(a, favs.contains(a.pkg));
            appList.addView(item);
            if (a.pkg.equals(keepFocus)) focus = item;
        }
        if (focus != null) {
            focus.requestFocus();
            lastRailFocus = focus;
        }
        // Up from the first app is always Pin, and Down from Pin the first app.
        if (appList.getChildCount() > 0) {
            View first = appList.getChildAt(0);
            first.setId(View.generateViewId());
            first.setNextFocusUpId(R.id.btnPin);
            btnPin.setNextFocusDownId(first.getId());
        }
        View f = getCurrentFocus();
        setRailWide(!pinned || (f != null && inRail(f)));
    }

    private View appItem(App a, boolean favourite) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.HORIZONTAL);
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setPadding(dp(8), dp(7), dp(8), dp(7));
        item.setBackgroundResource(R.drawable.rail_item);
        item.setFocusable(true);
        item.setClickable(true);
        item.setClipChildren(false);
        item.setTag(a.pkg);

        FrameLayout frame = new FrameLayout(this);
        GradientDrawable box = new GradientDrawable();
        box.setColor(0xFF1E293B);
        box.setCornerRadius(dp(9));
        frame.setBackground(box);
        frame.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(9)); }
        });
        frame.setClipToOutline(true);
        ImageView art = new ImageView(this);
        art.setImageDrawable(a.art);
        art.setScaleType(a.banner ? ImageView.ScaleType.CENTER_CROP : ImageView.ScaleType.FIT_CENTER);
        int pad = a.banner ? 0 : dp(8);
        art.setPadding(pad, pad, pad, pad);
        frame.addView(art, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(dp(76), dp(43));
        item.addView(frame, fl);
        frame.setPivotX(0);
        frame.setPivotY(dp(43) / 2f);
        frame.setAlpha(0.7f);

        TextView label = new TextView(this);
        label.setText(favourite ? "★  " + a.label : a.label);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        label.setTextColor(0xA6FFFFFF);
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ll.setMarginStart(dp(14));
        item.addView(label, ll);

        // Focus: the app's art grows (from its left edge, so it never covers the list) and its name lights up.
        item.setOnFocusChangeListener((v, focused) -> {
            frame.animate().scaleX(focused ? 1.32f : 1f).scaleY(focused ? 1.32f : 1f).alpha(focused ? 1f : 0.7f)
                    .setDuration(200).setInterpolator(new DecelerateInterpolator()).start();
            label.animate().translationX(focused ? dp(26) : 0).setDuration(200).start();
            label.setTextColor(focused ? Color.WHITE : 0xA6FFFFFF);
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, focused ? 17 : 15);
            if (focused) lastRailFocus = v;
        });
        item.setOnClickListener(v -> {
            if (!pinned) closeRail(false);
            start(new Intent(Intent.ACTION_MAIN).setComponent(a.component));
        });
        item.setOnLongClickListener(v -> {
            toggleFavourite(a.pkg);
            return true;
        });
        return item;
    }

    private List<String> favourites() {
        String saved = prefs.getString("favourites", null);
        if (saved == null) return new ArrayList<>(Arrays.asList(DEFAULT_FAVOURITES));
        List<String> out = new ArrayList<>();
        for (String s : saved.split(",")) if (!s.isEmpty()) out.add(s);
        return out;
    }

    private void toggleFavourite(String pkg) {
        List<String> favs = favourites();
        boolean was = favs.remove(pkg);
        if (!was) favs.add(0, pkg);
        prefs.edit().putString("favourites", TextUtils.join(",", favs)).apply();
        // Kept at the top: first in the saved order too.
        List<String> order = appOrder();
        if (!was && !order.isEmpty()) {
            order.remove(pkg);
            order.add(0, pkg);
            prefs.edit().putString("app_order", TextUtils.join(",", order)).apply();
        }
        Toast.makeText(this, was ? "Removed from the top" : "Kept at the top", Toast.LENGTH_SHORT).show();
        loadApps(pkg);
    }

    // ---- background ------------------------------------------------------------------------------------

    private void loadPicture(ImageView view, int index) {
        if (bgPictures.length == 0) return;
        android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
        o.inPreferredConfig = android.graphics.Bitmap.Config.RGB_565;
        try (java.io.InputStream in = getAssets().open("wallpapers/" + bgPictures[index % bgPictures.length])) {
            view.setImageBitmap(android.graphics.BitmapFactory.decodeStream(in, null, o));
        } catch (Exception ignored) {
        }
    }

    /** B fades in over A, or out to show the next picture loaded into A; the layers never change order. */
    private void nextBackground() {
        if (true) return;   // no pictures behind Home any more: a soft accent glow instead
        if (!resumed || bgPictures.length < 2) return;
        main.postDelayed(nextBackground, BG_MS);
        bgIndex++;
        if (bgAOnTop) {
            loadPicture(bgB, bgIndex);
            bgB.setAlpha(0f);
            bgB.animate().alpha(1f).setDuration(3000).withEndAction(() -> bgA.setImageDrawable(null)).start();
        } else {
            loadPicture(bgA, bgIndex);
            bgB.animate().alpha(0f).setDuration(3000).withEndAction(() -> bgB.setImageDrawable(null)).start();
        }
        bgAOnTop = !bgAOnTop;
    }

    /** The prayer calendar now (the system's own starter shows whichever screensaver is chosen: CalendarDream). */
    private void startScreensaver() {
        try {
            startActivity(new Intent(Intent.ACTION_MAIN)
                    .setComponent(new ComponentName("com.android.systemui", "com.android.systemui.Somnambulator"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException e) {
            start(new Intent(Settings.ACTION_DREAM_SETTINGS));
        }
    }

    // ---- adhan switch ------------------------------------------------------------------------------------

    private String prayerLabel = "Prayer";
    /** The location question was opened once since Home started; after that it waits in the Today app. */
    private boolean askedLocation;

    private void askLocation() {
        if (askedLocation || !resumed) return;
        askedLocation = true;
        try {
            startActivity(new Intent().setClassName("com.gathin.homeinfo", "com.gathin.homeinfo.LocationActivity"));
        } catch (RuntimeException e) {
            Log.w("Home", "location screen not opened: " + e);
        }
    }

    private void showAdhanSwitch(boolean on) {
        adhanOn = on;
        btnAdhan.setText(on ? "🕌" : "🔕");
        btnAdhan.setContentDescription(on ? "Adhan on" : "Adhan off");
        btnAdhan.setAlpha(on ? 1f : 0.6f);
    }

    private void toggleAdhan() {
        boolean want = !adhanOn;
        showAdhanSwitch(want);
        io.execute(() -> {
            boolean now = want;
            try {
                android.os.Bundle r = getContentResolver().call(INFO, "set_adhan", want ? "1" : "0", null);
                if (r != null) now = r.getBoolean("enabled", want);
            } catch (RuntimeException ignored) {
            }
            boolean n = now;
            main.post(() -> {
                showAdhanSwitch(n);
                Toast.makeText(this, n ? "Adhan on · " + prayerLabel + " times" : "Adhan off", Toast.LENGTH_SHORT).show();
                loadInfo();
            });
        });
    }

    /**
     * Plays the Azaan once with its own panel, only when pressed. The prayer app does it all, so this is the real voice
     * and the real panel (Back or Stop there ends it); the alarms are not touched. The button is hidden until the
     * prayer app says it can do this (an "adhan_test" row).
     */
    private void testAdhan() {
        View b = findViewById(R.id.btnAdhanTest);
        b.setEnabled(false);
        main.postDelayed(() -> b.setEnabled(true), 3000);   // one press, one test
        io.execute(() -> {
            boolean ok = false;
            String why = null;
            try {
                android.os.Bundle r = getContentResolver().call(INFO, "test_adhan", null, null);
                ok = r != null && r.getBoolean("started");
                if (r != null) why = r.getString("reason");
            } catch (RuntimeException ignored) {
            }
            String say = "playing".equals(why) ? "The Azaan is already playing"
                    : "prayer".equals(why) ? "A prayer is about to start, so try the test after it" : "The Azaan test couldn't start";
            if (!ok) main.post(() -> Toast.makeText(this, say, Toast.LENGTH_LONG).show());
        });
    }

    // ---- header ----------------------------------------------------------------------------------------

    private void updateDates() {
        int h = LocalTime.now().getHour();
        String hello = h < 5 ? "Good night" : h < 12 ? "Good morning" : h < 17 ? "Good afternoon" : h < 21 ? "Good evening" : "Good night";
        String who = prefs.getString("user_name", BuildConfig.USER_NAME);
        if (!who.isEmpty()) hello += ", " + who;
        TextView avTxt = findViewById(R.id.avatar);
        if (avTxt.getBackground() instanceof GradientDrawable) avTxt.setText(who.isEmpty() ? "☺" : who.substring(0, 1).toUpperCase(Locale.ENGLISH));
        String na = nextAdhan;
        if (!adhanOn) hello += "  ·  Adhan off";
        else if (na != null) {
            String[] p = na.split("\\|");
            if (p.length >= 2) {
                LocalTime t = LocalTime.parse(p[1]);
                int hh = t.getHour() % 12 == 0 ? 12 : t.getHour() % 12;
                hello += String.format(Locale.ENGLISH, "  ·  Adhan %s %d:%02d %s", p[0], hh, t.getMinute(), t.getHour() < 12 ? "AM" : "PM");
            }
        }
        greeting.setText(hello);
        hijri.setText(Hijri.today(prefs.getInt("hijri_adjust", getResources().getInteger(R.integer.hijri_adjust))));
        String event = Hijri.event(prefs.getInt("hijri_adjust", getResources().getInteger(R.integer.hijri_adjust)));
        islamicDay.setText(event);
        islamicDay.setVisibility(event.isEmpty() ? View.GONE : View.VISIBLE);
        findViewById(R.id.islamicDayDot).setVisibility(event.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void updateWifi() {
        String name = null;
        try {
            WifiManager wm = getApplicationContext().getSystemService(WifiManager.class);
            WifiInfo info = wm == null ? null : wm.getConnectionInfo();
            String ssid = info == null ? null : info.getSSID();
            if (ssid != null && !ssid.contains("unknown ssid")) name = ssid.replace("\"", "");
        } catch (SecurityException ignored) {
        }
        btnWifi.setContentDescription(name == null || name.isEmpty() ? "Wi-Fi" : "Wi-Fi: " + name);
    }

    /** HDMI, AV and Live TV from the TV input framework, opened the way Android TV launchers open them. */
    private void showInputs() {
        TvInputManager tim = (TvInputManager) getSystemService(TV_INPUT_SERVICE);
        List<String> labels = new ArrayList<>();
        List<String> ids = new ArrayList<>();
        labels.add("Live TV");
        ids.add(null);
        if (tim != null) {
            for (TvInputInfo info : tim.getTvInputList()) {
                if (!info.isPassthroughInput() || info.isHidden(this) || info.getParentId() != null) continue;
                CharSequence custom = info.loadCustomLabel(this);
                labels.add((custom != null && custom.length() > 0 ? custom : info.loadLabel(this)).toString());
                ids.add(info.getId());
            }
        }
        // The framework lists ports in its own order (HDMI 4, 2, 3, 1); show them as the TV labels them.
        List<Integer> order = new ArrayList<>();
        for (int i = 1; i < labels.size(); i++) order.add(i);
        order.sort((x, y) -> labels.get(x).compareToIgnoreCase(labels.get(y)));
        List<String> sortedLabels = new ArrayList<>(Collections.singletonList(labels.get(0)));
        List<String> sortedIds = new ArrayList<>(Collections.singletonList(ids.get(0)));
        for (int i : order) {
            sortedLabels.add(labels.get(i));
            sortedIds.add(ids.get(i));
        }
        labels.clear();
        labels.addAll(sortedLabels);
        ids.clear();
        ids.addAll(sortedIds);
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Inputs")
                .setItems(labels.toArray(new String[0]), (d, which) -> openInput(ids.get(which)))
                .show();
    }

    private String liveTvApp() {
        if (liveTv == null) {
            liveTv = "";
            for (String p : LIVE_TV_APPS) if (installed(p)) { liveTv = p; break; }
        }
        return liveTv;
    }

    private void openInput(String inputId) {
        String LIVE_TV = liveTvApp();
        if (inputId == null) {
            Intent live = LIVE_TV.isEmpty() ? null : getPackageManager().getLeanbackLaunchIntentForPackage(LIVE_TV);
            if (live == null && !LIVE_TV.isEmpty()) live = getPackageManager().getLaunchIntentForPackage(LIVE_TV);
            if (live != null) start(live);
            return;
        }
        Intent view = new Intent(Intent.ACTION_VIEW)
                .setDataAndType(TvContract.buildChannelUriForPassthroughInput(inputId), "vnd.android.cursor.item/channel")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            if (LIVE_TV.isEmpty()) throw new RuntimeException("no live tv app");
            startActivity(new Intent(view).setPackage(LIVE_TV));
        } catch (RuntimeException e) {
            start(view);
        }
    }

    // ---- now playing -----------------------------------------------------------------------------------

    private void loadNow() {
        io.execute(() -> {
            String[] row = null;
            boolean playing = false;
            long position = 0;
            String kind = "none";
            String media = "music";
            long pausedMs = 0, art = 0;
            try (Cursor c = getContentResolver().query(NOW, null, null, null, null)) {
                if (c != null && c.moveToFirst()) {
                    row = new String[] {c.getString(c.getColumnIndexOrThrow("pkg")), c.getString(c.getColumnIndexOrThrow("app")),
                            c.getString(c.getColumnIndexOrThrow("title")), c.getString(c.getColumnIndexOrThrow("artist"))};
                    playing = c.getInt(c.getColumnIndexOrThrow("playing")) == 1;
                    int pi = c.getColumnIndex("position_ms"), ki = c.getColumnIndex("lyrics");
                    if (pi >= 0) position = c.getLong(pi);
                    if (ki >= 0 && c.getString(ki) != null) kind = c.getString(ki);
                    int mi = c.getColumnIndex("kind"), qi = c.getColumnIndex("paused_ms"), ai = c.getColumnIndex("art");
                    if (mi >= 0 && c.getString(mi) != null) media = c.getString(mi);
                    if (qi >= 0) pausedMs = c.getLong(qi);
                    if (ai >= 0) art = c.getLong(ai);
                }
            } catch (RuntimeException notInstalled) {
                // No Now Playing add-on: the card stays hidden.
            }
            // The lines, once per track and kind: the add-on looks them up when the track starts.
            String key = row == null ? "" : row[0] + "\u0000" + row[2] + "\u0000" + row[3] + "\u0000" + kind;
            List<long[]> times = null;
            List<String> texts = null;
            if (!key.equals(lyricKey) && ("synced".equals(kind) || "plain".equals(kind))) {
                times = new ArrayList<>();
                texts = new ArrayList<>();
                try (Cursor c = getContentResolver().query(LYRICS, null, null, null, null)) {
                    while (c != null && c.moveToNext()) {
                        times.add(new long[] {c.getLong(0)});
                        texts.add(c.getString(1));
                    }
                } catch (RuntimeException ignored) {
                }
            }
            // Music that stopped a while ago, or a video from long ago, is no longer shown.
            if (row != null && !playing && pausedMs > ("video".equals(media) ? VIDEO_KEEP_MS : MUSIC_KEEP_MS)) row = null;
            // The still picture, read again only when it changed (videos only: music keeps the plain card).
            android.graphics.Bitmap bitmap = null;
            boolean video = "video".equals(media);
            if (row != null && video && art != 0 && art != artShown) {
                try (java.io.InputStream in = getContentResolver().openInputStream(ART)) {
                    bitmap = android.graphics.BitmapFactory.decodeStream(in);
                } catch (Exception ignored) {
                }
            }
            String[] r = row;
            boolean p = playing;
            long pos = position;
            long artVersion = art;
            android.graphics.Bitmap b = bitmap;
            String k = kind;
            List<long[]> t = times;
            List<String> x = texts;
            main.post(() -> {
                showNow(r, p, video, artVersion, b);
                showLyrics(key, k, t, x, pos, p);
            });
        });
    }

    private void showNow(String[] row, boolean playing, boolean video, long artVersion, android.graphics.Bitmap bitmap) {
        if (row == null) {
            boolean had = nowCard.hasFocus();
            nowCard.setVisibility(View.GONE);
            // Nothing playing: the headlines take the whole width.
            findViewById(R.id.rightColumn).setVisibility(View.GONE);
            if (had) focusDefault();
            return;
        }
        nowCard.setTag(row[0]);
        nowApp.setText((playing ? "Now playing · " : video ? "Continue watching · " : "Paused · ") + row[1]);
        // A video gets its still picture and a single Resume; music keeps ⏮ ⏯ ⏭.
        if (bitmap != null) {
            nowArt.setImageBitmap(bitmap);
            artShown = artVersion;
        }
        findViewById(R.id.rightColumn).setVisibility(View.VISIBLE);
        nowArt.setVisibility(video && artVersion != 0 && artShown == artVersion ? View.VISIBLE : View.GONE);
        int controls = video && !playing ? View.GONE : View.VISIBLE;
        findViewById(R.id.nowPrev).setVisibility(controls);
        findViewById(R.id.nowNext).setVisibility(controls);
        nowPlay.setVisibility(controls);
        ((TextView) findViewById(R.id.nowOpen)).setText(video && !playing ? "▶  Resume" : "Open");
        // A video's long title keeps to one line so the picture, the title and Resume all fit.
        nowTitle.setMaxLines(video ? 1 : 2);
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(playing ? 0xFF22C55E : 0xFF94A3B8);
        nowDot.setBackground(dot);
        nowTitle.setText(row[2] == null ? row[1] : "⁨" + row[2] + "⁩");
        nowArtist.setText(row[3] == null ? "" : "⁨" + row[3] + "⁩");
        nowArtist.setVisibility(row[3] == null ? View.GONE : View.VISIBLE);
        nowPlay.setText(playing ? "⏸" : "▶");
        if (nowCard.getVisibility() != View.VISIBLE) {
            nowCard.setAlpha(0f);
            nowCard.setVisibility(View.VISIBLE);
            nowCard.animate().alpha(1f).setDuration(300).start();
        }
    }

    private void showLyrics(String key, String kind, List<long[]> times, List<String> texts, long position, boolean playing) {
        if (times != null) {
            lyricKey = key;
            lyricAt.clear();
            lyricText.clear();
            for (long[] t : times) lyricAt.add(t[0]);
            lyricText.addAll(texts);
            lyricShown = -2;
        } else if (!key.equals(lyricKey) && !"synced".equals(kind) && !"plain".equals(kind)) {
            lyricKey = key;
            lyricAt.clear();
            lyricText.clear();
        }
        lyricKind = lyricText.isEmpty() ? "none" : kind;
        lyricPos = position;
        lyricPosAt = android.os.SystemClock.elapsedRealtime();
        if (lyricPlaying != playing) lyricShown = -2;
        lyricPlaying = playing;
        boolean show = nowCard.getVisibility() == View.VISIBLE && !"none".equals(lyricKind);
        lyricWindow.setVisibility(show ? View.VISIBLE : View.GONE);
        main.removeCallbacks(lyricTick);
        if (show) lyricTick();
        else lyricLine.animate().cancel();
    }

    /**
     * Synced lyrics: each line enters at the right edge and glides off to the left over the time it is sung.
     * Plain lyrics: all of them as one slow line, round and round. Paused, the line holds still.
     */
    private void lyricTick() {
        if (!resumed || lyricWindow.getVisibility() != View.VISIBLE) return;
        main.postDelayed(lyricTick, 250);
        int width = lyricWindow.getWidth();
        if (width == 0) return;
        if ("plain".equals(lyricKind)) {
            if (lyricShown == -1) return;
            lyricShown = -1;
            String all = TextUtils.join("     \u2022     ", lyricText);
            glide(all, width, (long) ((width + lyricLine.getPaint().measureText(all)) / (55 * density) * 1000), true);
            return;
        }
        long pos = lyricPos + (lyricPlaying ? android.os.SystemClock.elapsedRealtime() - lyricPosAt : 0);
        int index = -1;
        for (int i = 0; i < lyricAt.size(); i++) if (lyricAt.get(i) <= pos) index = i;
        if (index == lyricShown) return;
        lyricShown = index;
        if (index < 0) {
            lyricLine.animate().cancel();
            lyricLine.setText("♪");
            lyricLine.setTranslationX(0);
            return;
        }
        long end = index + 1 < lyricAt.size() ? lyricAt.get(index + 1) : lyricAt.get(index) + 5000;
        long duration = Math.max(2500, Math.min(12000, end - Math.max(pos, lyricAt.get(index)) + 600));
        if (!lyricPlaying) {
            lyricLine.animate().cancel();
            lyricLine.setText(lyricText.get(index));
            lyricLine.setTranslationX(0);
            return;
        }
        glide(lyricText.get(index), width, duration, false);
    }

    private void glide(String text, int width, long duration, boolean loop) {
        lyricLine.animate().cancel();
        lyricLine.setText(text);
        float textWidth = lyricLine.getPaint().measureText(text);
        lyricLine.setTranslationX(width);
        lyricLine.animate().translationX(-textWidth).setDuration(duration)
                .setInterpolator(new android.view.animation.LinearInterpolator())
                .withEndAction(loop ? () -> { if (resumed && "plain".equals(lyricKind)) glide(text, width, duration, true); } : null)
                .start();
    }

    private void media(String command) {
        io.execute(() -> {
            try {
                getContentResolver().call(NOW, command, null, null);
            } catch (RuntimeException ignored) {
            }
        });
    }

    private void openPlayer() {
        Object pkg = nowCard.getTag();
        if (!(pkg instanceof String)) return;
        PackageManager pm = getPackageManager();
        Intent i = pm.getLeanbackLaunchIntentForPackage((String) pkg);
        if (i == null) i = pm.getLaunchIntentForPackage((String) pkg);
        if (i != null) start(i);
    }

    // ---- headlines, rate, word -------------------------------------------------------------------------

    private List<String[]> chipPrayers;
    private String[] chipFajrTomorrow;
    private boolean chipTick;

    /** Five prayer pills under the date line; the next prayer is white with a countdown. Refreshes every minute. */
    private void showPrayerChips(List<String[]> prayers, String[] fajrTomorrow) {
        if (prayers != null && !prayers.isEmpty()) {
            chipPrayers = prayers;
            chipFajrTomorrow = fajrTomorrow;
        }
        LinearLayout row = findViewById(R.id.prayerChips);
        if (chipPrayers == null) { section("prayers", false); return; }
        row.removeAllViews();
        java.time.LocalTime now = java.time.LocalTime.now();
        int next = -1;
        for (int i = 0; i < chipPrayers.size(); i++) {
            if (java.time.LocalTime.parse(chipPrayers.get(i)[1]).isAfter(now)) { next = i; break; }
        }
        for (int i = 0; i < chipPrayers.size(); i++) {
            String[] p = chipPrayers.get(i);
            boolean isNext = i == next || (next < 0 && i == 0);
            java.time.LocalTime t = java.time.LocalTime.parse(p[1]);
            String time = String.format(Locale.ENGLISH, "%d:%02d %s", t.getHour() % 12 == 0 ? 12 : t.getHour() % 12, t.getMinute(), t.getHour() < 12 ? "AM" : "PM");
            String text = p[0] + "  " + time;
            if (isNext) {
                java.time.LocalTime at = next >= 0 ? t : java.time.LocalTime.parse(chipFajrTomorrow != null ? chipFajrTomorrow[1] : p[1]);
                long mins = java.time.Duration.between(now, at).toMinutes();
                if (next < 0) mins += 24 * 60;
                text += "  ·  in " + (mins >= 60 ? (mins / 60) + "h " + (mins % 60) + "m" : mins + "m");
            }
            TextView chip = new TextView(this);
            chip.setText(text);
            chip.setSingleLine(true);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            chip.setTypeface(getResources().getFont(R.font.outfit_medium));
            chip.setTextColor(isNext ? 0xFF1B1C22 : (next >= 0 && i < next ? 0x80FFFFFF : 0xE6FFFFFF));
            chip.setPadding(dp(14), dp(5), dp(14), dp(5));
            android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
            bg.setCornerRadius(dp(20));
            bg.setColor(isNext ? accent() : 0xFF2B2D35);
            chip.setBackground(bg);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMarginEnd(dp(8));
            row.addView(chip, lp);
        }
        section("prayers", true);
        if (!chipTick) {
            chipTick = true;
            main.postDelayed(new Runnable() {
                @Override public void run() {
                    showPrayerChips(null, null);
                    main.postDelayed(this, 60000);
                }
            }, 60000);
        }
    }

    private void loadInfo() {
        io.execute(() -> {
            List<String> news = new ArrayList<>();
            String rate = null, word = null, quran = null;
            List<String[]> prayers = new ArrayList<>();
            String[] fajrTomorrow = null;
            nextAdhan = null;
            Boolean adhanState = null;
            boolean canTest = false, needLocation = false;
            String label = null;
            List<String> stocks = new ArrayList<>(), stockNews = new ArrayList<>(), picks = new ArrayList<>(), stories = new ArrayList<>();
            try (Cursor c = getContentResolver().query(INFO, new String[] {"kind", "text"}, null, null, null)) {
                while (c != null && c.moveToNext()) {
                    String kind = c.getString(0), text = c.getString(1);
                    if ("news".equals(kind)) news.add(text);
                    else if ("rate".equals(kind)) rate = text;
                    else if ("word".equals(kind)) word = text;
                    else if ("quran".equals(kind)) quran = text;
                    else if ("prayer".equals(kind)) { String[] f = text.split("\\|"); if (f.length >= 2 && !"Sunrise".equals(f[0])) prayers.add(f); }
                    else if ("prayer_tomorrow".equals(kind)) fajrTomorrow = text.split("\\|");
                    else if ("adhan_next".equals(kind)) nextAdhan = text;
                    else if ("location_needed".equals(kind)) needLocation = true;
                    else if ("prayer_label".equals(kind)) label = text;
                    else if ("adhan_test".equals(kind)) canTest = "1".equals(text);
                    else if ("adhan_enabled".equals(kind)) adhanState = "1".equals(text);
                    else if ("stock".equals(kind)) stocks.add(text);
                    else if ("stock_news".equals(kind)) stockNews.add(text);
                    else if ("pick".equals(kind)) picks.add(text);
                    else if ("story".equals(kind)) stories.add(text);
                }
            } catch (RuntimeException notInstalled) {
                // No Home Info add-on.
            }
            String r = rate, w = word;
            String q = quran;
            Boolean as = adhanState;
            boolean test = canTest, ask = needLocation;
            String lb = label;
            String[] ft = fajrTomorrow;
            main.post(() -> {
                if (as != null) showAdhanSwitch(as);
                if (lb != null) prayerLabel = lb;
                if (ask) askLocation();
                findViewById(R.id.btnAdhanTest).setVisibility(test ? View.VISIBLE : View.GONE);
                showPrayerChips(prayers, ft);
                if (morning != null) fillMorning();
                showInfo(news, r, w, q, stocks, stockNews);
                showStories(stories);
                showPicks(picks);
            });
        });
    }

    private static final Pattern RATE = Pattern.compile("₹([0-9.,]+).*\\((.+)\\)");
    private static final Pattern WORD = Pattern.compile("Arabic word: ⁨(.+?)⁩ \\((.+?)\\) = (.+?)\\s+·\\s+Urdu: ⁨(.+?)⁩");
    private static final Pattern HEADLINE = Pattern.compile("^([A-Za-z]+): (.+?)(?: \\(([^()]+)\\))?$");

    private static final Pattern QURAN = Pattern.compile("Quran word: \u2068(.+?)\u2069 \\((.+?)\\) = (.+?)\\s+·\\s+Urdu: \u2068(.+?)\u2069\\s+·\\s+(\\S+)");

    private void showInfo(List<String> news, String rate, String word, String quran, List<String> stocks, List<String> stockNews) {
        updateDates();
        if (word != null) {
            Matcher m = WORD.matcher(word);
            if (m.find()) {
                wordArabic.setText(m.group(1));
                wordMeaning.setText(m.group(2) + " · " + m.group(3) + " · \u2068" + m.group(4) + "\u2069");
            }
        }
        if (quran != null) {
            Matcher m = QURAN.matcher(quran);
            if (m.find()) {
                quranArabic.setText(m.group(1));
                quranRef.setText("From the Quran · " + m.group(5));
                quranMeaning.setText(m.group(2) + " · " + m.group(3) + " · \u2068" + m.group(4) + "\u2069");
            }
        }
        if (HomeOptions.MARKET) showMarkets(stocks, stockNews, rate);
        String joined = TextUtils.join("\n", news);
        if (joined.equals(newsShown)) return;
        newsShown = joined;
        newsRows.animate().cancel();
        newsRows.setTranslationY(0);
        newsRows.removeAllViews();
        if (news.isEmpty()) {
            newsRows.addView(headline("News", "Headlines will appear here once the TV is online.", null));
            return;
        }
        for (String n : news) {
            Matcher m = HEADLINE.matcher(n);
            if (m.find()) newsRows.addView(headline(m.group(1), m.group(2), m.group(3)));
            else newsRows.addView(headline("News", n, null));
        }
    }

    /**
     * "SYMBOL ₹100.00 ▲ 1.00%" chips, green up and red down against the previous close, each followed by that stock's
     * latest headline. The strip runs right to left without end (the set twice over, moved by exactly one set's
     * width, so the join never shows). Rebuilt only when the numbers or the news change, so it never jumps.
     */
    private void showMarkets(List<String> stocks, List<String> stockNews, String fallbackRate) {
        String key = TextUtils.join("\n", stocks) + "\n#" + TextUtils.join("\n", stockNews) + "\n#" + marketScale;
        if (key.equals(tickerShown) && marketItems.getChildCount() > 0) return;
        tickerShown = key;
        if (ticker != null) ticker.cancel();
        marketItems.setTranslationX(0);
        marketItems.removeAllViews();
        java.util.Map<String, String> newsFor = new java.util.HashMap<>();
        for (String n : stockNews) {
            int bar = n.indexOf('|');
            if (bar > 0) newsFor.put(n.substring(0, bar), n.substring(bar + 1));
        }
        addMarketSet(stocks, newsFor);
        if (marketItems.getChildCount() == 0 && fallbackRate != null) {
            TextView t = new TextView(this);
            t.setText(fallbackRate);
            t.setTextColor(Color.WHITE);
            marketItems.addView(t);
        }
        section("markets", marketItems.getChildCount() > 0);
        if (marketItems.getChildCount() == 0) return;
        marketItems.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        int setWidth = marketItems.getMeasuredWidth() + dp(48 * marketScale);
        addMarketSet(stocks, newsFor);   // the second copy that follows the first round the loop
        // About 70 dp a second: steady enough to read a headline as it passes.
        ticker = android.animation.ObjectAnimator.ofFloat(marketItems, View.TRANSLATION_X, 0, -setWidth);
        ticker.setDuration((long) (setWidth / (70 * density) * 1000));
        ticker.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        ticker.setInterpolator(new android.view.animation.LinearInterpolator());
        ticker.start();
        if (!resumed) ticker.pause();
    }

    /** One pass of the strip: every stock's chip, then its headline when there is one. */
    private void addMarketSet(List<String> stocks, java.util.Map<String, String> newsFor) {
        boolean second = marketItems.getChildCount() > 0;
        for (String st : stocks) {
            String[] p = st.split("\\|");
            if (p.length < 3) continue;
            double price, prev;
            try {
                price = Double.parseDouble(p[1]);
                prev = Double.parseDouble(p[2]);
            } catch (NumberFormatException e) {
                continue;
            }
            double pct = prev == 0 ? 0 : (price - prev) / prev * 100;
            int colour = pct > 0.005 ? 0xFF34D399 : pct < -0.005 ? 0xFFF87171 : 0xB3FFFFFF;
            String arrow = pct > 0.005 ? "▲" : pct < -0.005 ? "▼" : "•";
            LinearLayout chip = new LinearLayout(this);
            chip.setOrientation(LinearLayout.HORIZONTAL);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            TextView name = new TextView(this);
            name.setText(p[0]);
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f * marketScale);
            name.setSingleLine(true);
            name.setTextColor(0xD9FFFFFF);
            TextView value = new TextView(this);
            String cur = p.length > 3 ? p[3] : "INR";
            String sign = "INR".equals(cur) ? "₹" : "USD".equals(cur) ? "$" : cur + " ";
            value.setText(String.format(Locale.ENGLISH, " %s%,.2f ", sign, price));
            value.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f * marketScale);
            value.setSingleLine(true);
            value.setTextColor(Color.WHITE);
            TextView change = new TextView(this);
            change.setText(String.format(Locale.ENGLISH, "%s%.2f%%", arrow, Math.abs(pct)));
            change.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f * marketScale);
            change.setSingleLine(true);
            change.setTextColor(colour);
            chip.addView(name);
            chip.addView(value);
            chip.addView(change);
            // Each holding as wide as its own text, an even gap between them; never wrapped.
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (marketItems.getChildCount() > 0) lp.setMarginStart(dp((second && chipIsFirst(stocks, st) ? 48 : 26) * marketScale));
            marketItems.addView(chip, lp);
            String headline = newsFor.get(p[0]);
            if (headline != null) {
                TextView news = new TextView(this);
                news.setText("  ◆  " + headline);
                news.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f * marketScale);
                news.setSingleLine(true);
                news.setTextColor(0xCCBFEFFF);
                marketItems.addView(news);
            }
        }
    }

    private static boolean chipIsFirst(List<String> stocks, String st) {
        return !stocks.isEmpty() && stocks.get(0).equals(st);
    }

    // ---- my stocks ---------------------------------------------------------------------------------------

    private final Runnable stocksTick = this::loadStocks;

    /** Saved prices at once, then fresh ones; every minute while the NSE is open and Home is on screen. */
    private void loadStocks() {
        main.removeCallbacks(stocksTick);
        if (!HomeOptions.MARKET || BuildConfig.HOLDINGS.isEmpty()) return;
        Context app = getApplicationContext();
        stocksIo.execute(() -> {
            StocksData.Snapshot saved = StocksData.cached(app);
            if (saved != null) main.post(() -> showStocks(saved));
            StocksData.Snapshot s = StocksData.refresh(app);
            main.post(() -> {
                showStocks(s);
            });
            UsStocks.Snapshot us = UsStocks.refresh(app);
            main.post(() -> {
                showUsStocks(us);
                main.removeCallbacks(stocksTick);
                if (resumed) main.postDelayed(stocksTick, Math.min(StocksData.nextMs(s, 60_000L), UsStocks.nextMs(us)));
            });
        });
    }

    /** Puts a cell on the card, as wide as its text plus a share of what is left. */
    private void addStockCell(LinearLayout cell) {
        stocksCard.addView(cell, new LinearLayout.LayoutParams(-2, -2, 1f));
    }

    private void showStocks(StocksData.Snapshot s) {
        if (s == null || isDestroyed()) return;
        stocksCard.removeAllViews();
        StockMath.Totals all = new StockMath.Totals();
        for (StockMath.Profile p : StocksData.profiles()) {
            for (StockMath.Holding h : p.holdings) {
                StockMath.Quote q = s.prices.get(h.symbol).quote;
                StockMath.Totals t = new StockMath.Totals();
                t.add(h, q);
                all.add(h, q);
                double pct = StockMath.pct(q.price.subtract(q.previous), q.previous);
                LinearLayout cell = stockCell(h.name, StockMath.rupees(q.price), marker(q.price.compareTo(q.previous))
                                + String.format(Locale.ENGLISH, "%.2f%%", Math.abs(pct)), q.price.compareTo(q.previous),
                        "Day " + StockMath.signed(t.day), t.day.signum(),
                        "P/L " + StockMath.signed(t.overall()), t.overall().signum());
                addStockCell(cell);
            }
        }
        LinearLayout sum = stockCell("All stocks", "", s.label(), 0,
                "Day " + StockMath.signed(all.day), all.day.signum(),
                "P/L " + StockMath.signed(all.overall()), all.overall().signum());
        addStockCell(sum);
        section("indian_stocks", true);
        stocksNow = s;
        if (morning != null) fillMorning();
    }

    private void showUsStocks(UsStocks.Snapshot s) {
        if (isDestroyed()) return;
        section("us_stocks", s != null);
        if (s == null) return;
        usCard.removeAllViews();
        java.math.BigDecimal day = java.math.BigDecimal.ZERO, profit = java.math.BigDecimal.ZERO;
        LinearLayout cells = new LinearLayout(this);
        for (UsStocks.Stock st : s.stocks) {
            day = day.add(st.day());
            profit = profit.add(st.profit());
            int move = st.price.compareTo(st.previous);
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            LinearLayout top = new LinearLayout(this);
            top.addView(stockText(st.symbol + " ", 11f, 0xD9FFFFFF));
            top.addView(stockText(UsStocks.dollars(st.price), 11.5f, Color.WHITE));
            cell.addView(top);
            cell.addView(stockText("Day " + marker(move) + String.format(Locale.ENGLISH, "%.2f%%", Math.abs(st.dayPct())), 10.5f, gainColour(move)));
            cell.addView(stockText("P/L " + UsStocks.signed(st.profit()), 10.5f, gainColour(st.profit().signum())));
            if (st.sell == null) {
                cell.addView(stockText("No sell order", 10.5f, 0xB3FFFFFF));
            } else {
                double gap = st.gapPct();
                // Gold once the price is within 3% of the order.
                cell.addView(stockText("Sell " + UsStocks.dollars(st.sell), 10.5f, 0xD9FFFFFF));
                cell.addView(stockText(gap <= 0 ? "at sell price" : String.format(Locale.ENGLISH, "%.2f%% to go", gap), 10.5f,
                        gap <= 3 ? 0xFFE9C46A : 0xFF93C5FD));
            }
            cells.addView(cell, new LinearLayout.LayoutParams(0, -2, 1f));
        }
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(stockText("US stocks   ", 11f, 0xD9FFFFFF));
        head.addView(stockText("Day " + UsStocks.signed(day) + "   ", 11f, gainColour(day.signum())));
        head.addView(stockText("P/L " + UsStocks.signed(profit) + "   ", 11f, gainColour(profit.signum())));
        head.addView(stockText(s.label() + "   ·   shares and sell orders as of "
                + s.asOf.format(java.time.format.DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)), 9f, 0xB3FFFFFF));
        usCard.addView(head);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(2);
        usCard.addView(cells, lp);
    }

    // ---- cricket ---------------------------------------------------------------------------------------

    private final Runnable cricketTick = this::loadCricket;

    private void loadCricket() {
        main.removeCallbacks(cricketTick);
        if (hidden.contains("cricket")) return;
        stocksIo.execute(() -> {
            List<Cricket.Match> all = Cricket.refresh();
            long next = Cricket.nextMs();
            main.post(() -> {
                showCricket(all);
                main.removeCallbacks(cricketTick);
                if (resumed) main.postDelayed(cricketTick, next);
            });
        });
    }

    /** Up to three matches side by side: who plays, and the score, result or start time under it. */
    private void showCricket(List<Cricket.Match> all) {
        if (isDestroyed()) return;
        cricketCard.removeAllViews();
        for (Cricket.Match m : all) {
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            LinearLayout top = new LinearLayout(this);
            if (m.live) top.addView(stockText("LIVE  ", 10.5f, 0xFFF87171));
            top.addView(stockText(m.title(), 11.5f, Color.WHITE));
            top.addView(stockText("   " + m.kind(), 10.5f, 0xB3FFFFFF));
            cell.addView(top);
            TextView line = stockText(m.line(), 11f, m.live ? 0xFFE9C46A : m.over || m.resting ? 0xD9FFFFFF : 0xFF93C5FD);
            line.setEllipsize(TextUtils.TruncateAt.END);
            cell.addView(line);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
            lp.setMarginEnd(dp(10));
            cricketCard.addView(cell, lp);
        }
        TextView credit = stockText("Cricket scores by\nSportScore.com", 9f, 0x99FFFFFF);
        credit.setSingleLine(false);
        cricketCard.addView(credit);
        section("cricket", !all.isEmpty());
        if (morning != null) fillMorning();
    }

    // ---- the morning greeting --------------------------------------------------------------------------

    private Morning morning;
    private int morningKey;
    private String[] morningWeather;
    private StocksData.Snapshot stocksNow;
    private final Runnable morningOver = this::closeMorning;

    /** The first time Home is seen between 5 and noon each day. */
    private void morningIfDue() {
        int h = LocalTime.now().getHour();
        String today = java.time.LocalDate.now().toString();
        if (h < 5 || h >= 12 || today.equals(prefs.getString("greeted", ""))) return;
        prefs.edit().putString("greeted", today).apply();
        showMorning();
    }

    private void showMorning() {
        if (morning != null) return;
        morning = new Morning(this);
        morningKey = -1;
        stopTrailer();
        ((FrameLayout) findViewById(R.id.root)).addView(morning, new FrameLayout.LayoutParams(-1, -1));
        fillMorning();
        stocksIo.execute(() -> {
            String[] w = Morning.weather(getApplicationContext());
            main.post(() -> {
                morningWeather = w;
                if (morning != null) fillMorning();
            });
        });
        main.removeCallbacks(morningOver);
        main.postDelayed(morningOver, 3 * MINUTE_MS);
    }

    private void closeMorning() {
        main.removeCallbacks(morningOver);
        if (morning == null) return;
        ((FrameLayout) findViewById(R.id.root)).removeView(morning);
        morning = null;
        morningWeather = null;
        if (resumed) trailerZoneChanged();
    }

    private void fillMorning() {
        morning.time(prefs.getString("user_name", BuildConfig.USER_NAME), Hijri.today(prefs.getInt("hijri_adjust", getResources().getInteger(R.integer.hijri_adjust))));
        String prayer = null, stocks = null, stocksMore = null;
        if (chipPrayers != null && !chipPrayers.isEmpty()) {
            LocalTime now = LocalTime.now();
            String[] next = chipFajrTomorrow != null ? chipFajrTomorrow : chipPrayers.get(0);
            for (String[] p : chipPrayers) if (LocalTime.parse(p[1]).isAfter(now)) { next = p; break; }
            prayer = next[0] + " at " + LocalTime.parse(next[1]).format(java.time.format.DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH));
        }
        if (stocksNow != null) {
            StockMath.Totals all = new StockMath.Totals();
            List<String> each = new ArrayList<>();
            for (StockMath.Profile p : StocksData.profiles()) for (StockMath.Holding h : p.holdings) {
                StockMath.Quote q = stocksNow.prices.get(h.symbol).quote;
                all.add(h, q);
                each.add(h.name + " " + marker(q.price.compareTo(q.previous)) + String.format(Locale.ENGLISH, "%.2f%%", Math.abs(StockMath.pct(q.price.subtract(q.previous), q.previous))));
            }
            stocks = "Day " + StockMath.signed(all.day) + "  ·  " + stocksNow.label();
            stocksMore = TextUtils.join("    ", each);
        }
        List<Cricket.Match> c = hidden.contains("cricket") ? new ArrayList<>() : Cricket.last();
        Cricket.Match m = c.isEmpty() ? null : c.get(0);
        morning.lines(new Object[][] {
                morningWeather == null ? null : new Object[] {"Weather", morningWeather[0], morningWeather[1], 0xB3FFFFFF},
                {"Next prayer", prayer, null, 0},
                {"Indian stocks", stocks, stocksMore, 0xB3FFFFFF},
                m == null ? null : new Object[] {"Cricket", m.title() + "  ·  " + m.kind(), m.line() + "  ·  SportScore.com", 0xFF93C5FD}});
    }

    // ---- what Ask AI may change (HomeOptions) ------------------------------------------------------------

    private List<String> hidden = new ArrayList<>(), hiddenApps = new ArrayList<>(), firstApps = new ArrayList<>(), orderShown = HomeOptions.SECTIONS;
    private int clockMinutes = 10;
    /** The sections that have something to show, whether or not they are hidden. */
    private final Set<String> ready = new java.util.HashSet<>(Arrays.asList("suggestions", "apps"));
    private final SharedPreferences.OnSharedPreferenceChangeListener optionsChanged = (p, key) -> {
        if (HomeOptions.NOW.equals(key)) {
            applyOptions();
            showAppsGrid(this.shownApps, favourites());
            loadCricket();
        }
    };

    private View[] views(String section) {
        switch (section) {
            case "prayers": return new View[] {findViewById(R.id.prayerChips)};
            case "markets": return new View[] {markets};
            case "indian_stocks": return new View[] {stocksCard};
            case "us_stocks": return new View[] {usCard};
            case "cricket": return new View[] {cricketCard};
            case "suggestions": return new View[] {findViewById(R.id.hero)};
            case "apps": return new View[] {findViewById(R.id.appsTitle), (View) findViewById(R.id.appsRow).getParent()};
            default: return new View[] {(View) findViewById(R.id.rightColumn).getParent()};
        }
    }

    private void section(String name, boolean has) {
        if (has) ready.add(name); else ready.remove(name);
        for (View v : views(name)) v.setVisibility(has && !hidden.contains(name) ? View.VISIBLE : View.GONE);
        if (!name.equals("cricket")) return;
        // With the cricket card and the market above it the picture card is shorter, so the Apps row still starts on the first screen.
        View hero = findViewById(R.id.hero);
        int tall = dp(HomeOptions.MARKET && cricketCard.getVisibility() == View.VISIBLE ? 112 : 150);
        if (hero.getLayoutParams().height != tall) {
            hero.getLayoutParams().height = tall;
            hero.requestLayout();
        }
    }

    private void applyOptions() {
        org.json.JSONObject o = HomeOptions.read(this);
        hidden = HomeOptions.list(o, "hidden");
        hiddenApps = HomeOptions.list(o, "hidden_apps");
        firstApps = HomeOptions.list(o, "first_apps");
        clockMinutes = o.optInt("clock", 10);
        ready.add("player");   // it hides its own card while nothing plays
        List<String> order = HomeOptions.order(o);
        if (!order.equals(orderShown)) {
            orderShown = order;
            ViewGroup page = (ViewGroup) content;
            List<View> all = new ArrayList<>();
            for (String s : order) all.addAll(Arrays.asList(views(s)));
            for (View v : all) page.removeView(v);
            int at = page.indexOfChild(findViewById(R.id.clockBlock)) + 1;
            for (View v : all) page.addView(v, at++);
        }
        for (String s : HomeOptions.SECTIONS) section(s, ready.contains(s));
        if (hidden.contains("suggestions")) stopTrailer();
        armAmbient();
    }

    private static String marker(int sign) {
        return sign > 0 ? "▲" : sign < 0 ? "▼" : "•";
    }

    private static int gainColour(int sign) {
        return sign > 0 ? 0xFF34D399 : sign < 0 ? 0xFFF87171 : 0xB3FFFFFF;
    }

    /** One stock: name, price and change on the first line, the day's gain and the overall profit or loss under it. */
    private LinearLayout stockCell(String name, String price, String change, int changeSign, String day, int daySign,
                                   String total, int totalSign) {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(stockText(name + " ", 11f, 0xD9FFFFFF));
        if (!price.isEmpty()) top.addView(stockText(price + " ", 11.5f, Color.WHITE));
        top.addView(stockText(change, price.isEmpty() ? 9f : 10.5f, gainColour(changeSign)));
        cell.addView(top);
        cell.addView(stockText(day, 11.5f, gainColour(daySign)));
        cell.addView(stockText(total, 11.5f, gainColour(totalSign)));
        return cell;
    }

    private TextView stockText(String text, float sp, int colour) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(colour);
        t.setSingleLine(true);
        t.setFontFeatureSettings("tnum");
        return t;
    }

    // ---- tonight's picks -------------------------------------------------------------------------------

    /**
     * The suggestions the big card goes through. Their rows (Netflix Top 10, Indian series, Hollywood greats, Spotify)
     * were taken off Home at the owner's request; OK on the card opens the one it shows.
     */
    private void showPicks(List<String> picks) {
        Set<String> watched = prefs.getStringSet("watched", Collections.emptySet());
        String key = TextUtils.join("\n", picks) + "#" + watched.size();
        if (key.equals(picksShown)) return;
        picksShown = key;
        heroQueue.clear();
        for (String pk : picks) {
            String[] p = pk.split("\\|", -1);
            if (p.length >= 5 && !"spotify".equals(p[0]) && !watched.contains(p[0] + "|" + p[1])) heroQueue.add(p);
        }
        if (heroKey.isEmpty()) {
            for (String pk : picks) {
                String[] p = pk.split("\\|", -1);
                if (p.length >= 5 && !"spotify".equals(p[0]) && !watched.contains(p[0] + "|" + p[1])) {
                    showHero(platformName(p[0]), p[1], p[2], p[4]);
                    int at = queueIndex();
                    if (at >= 0 && heroQueue.size() > 1) {
                        dotsAt(at, heroQueue.size());
                        ((TextView) findViewById(R.id.heroNext)).setText("Up next: " + heroQueue.get((at + 1) % heroQueue.size())[1]);
                    }
                    break;
                }
            }
        }
    }

    /** The big card at the top: the focused pick's name, what it is, and its picture. */
    /** Dots under the hero: where the focused pick sits in its row (at most 10 shown, the current one wide and white). */
    private void heroDots(View tile) {
        LinearLayout dots = findViewById(R.id.heroDots);
        dots.removeAllViews();
        if (!(tile.getParent() instanceof LinearLayout)) return;
        LinearLayout row = (LinearLayout) tile.getParent();
        ((TextView) findViewById(R.id.heroNext)).setText("");
        dotsAt(row.indexOfChild(tile), row.getChildCount());
    }

    private void dotsAt(int at, int n) {
        LinearLayout dots = findViewById(R.id.heroDots);
        dots.removeAllViews();
        if (n < 2) return;
        int shown = Math.min(n, 10), first = Math.max(0, Math.min(at - shown / 2, n - shown));
        for (int i = first; i < first + shown; i++) {
            View d = new View(this);
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(dp(3));
            g.setColor(i == at ? accent() : 0x66FFFFFF);
            d.setBackground(g);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(i == at ? 18 : 6), dp(6));
            lp.setMarginEnd(dp(5));
            dots.addView(d, lp);
        }
    }

    private void showHero(String badge, String title, String sub, String picture) {
        String key = badge + "|" + title;
        if (key.equals(heroKey)) return;
        heroKey = key;
        main.removeCallbacks(suggestNext);
        heroBadge.setText(badge);
        heroTitle.setText(title);
        heroSub.setText(sub);
        heroImg.setImageDrawable(null);
        if (picture != null && !picture.isEmpty()) loadPicture(heroImg, Uri.withAppendedPath(POSTER, picture), dp(400));
        // Netflix-style billboard: the details slide in, then the picture drifts and slowly zooms (no sound, no video).
        heroImg.animate().cancel();
        if (heroMotion != null) heroMotion.cancel();
        heroImg.setScaleX(1f);
        heroImg.setScaleY(1f);
        heroImg.setTranslationX(0f);
        final boolean slide = heroSlide;
        heroSlide = false;
        if (slide) {
            heroImg.setTranslationX(dp(140));
            heroImg.animate().translationX(0f).setDuration(520).setInterpolator(new DecelerateInterpolator()).start();
        }
        for (View v : new View[] {heroBadge, heroTitle, heroSub}) {
            v.animate().cancel();
            v.setAlpha(0f);
            v.setTranslationY(slide ? 0 : dp(10));
            v.setTranslationX(slide ? dp(90) : 0);
        }
        long d = 0;
        for (View v : new View[] {heroBadge, heroTitle, heroSub}) {
            v.animate().alpha(1f).translationY(0f).translationX(0f).setStartDelay(d).setDuration(420).start();
            d += 140;
        }
        heroMotion = android.animation.ObjectAnimator.ofPropertyValuesHolder(heroImg,
                android.animation.PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.18f),
                android.animation.PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.18f),
                android.animation.PropertyValuesHolder.ofFloat(View.TRANSLATION_X, 0f, -dp(26)));
        heroMotion.setStartDelay(900);
        heroMotion.setDuration(14000);
        heroMotion.setInterpolator(new android.view.animation.LinearInterpolator());
        heroMotion.start();
        stopTrailer();
        main.postDelayed(trailerStart, 1800);
    }

    // ---- hero trailer: a muted YouTube trailer in the hero after resting on a pick, if an API key was built in ----

    @android.annotation.SuppressLint("SetJavaScriptEnabled")
    private void setupTrailerView(FrameLayout hero) {
        if (BuildConfig.YOUTUBE_API_KEY.isEmpty()) return;
        heroWeb = new android.webkit.WebView(this);
        android.webkit.WebSettings ws = heroWeb.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setMediaPlaybackRequiresUserGesture(false);
        ws.setDomStorageEnabled(true);
        heroWeb.setBackgroundColor(Color.BLACK);
        heroWeb.addJavascriptInterface(this, "TV");
        heroWeb.setFocusable(false);
        heroWeb.setClickable(false);
        heroWeb.setAlpha(0f);
        heroWeb.setWebViewClient(new android.webkit.WebViewClient() {
            @Override public void onPageFinished(android.webkit.WebView v, String url) {
                if (url != null && url.startsWith("about:")) return;
                v.animate().alpha(1f).setStartDelay(1200).setDuration(500).start();
            }
        });
        hero.addView(heroWeb, 1, new FrameLayout.LayoutParams(dp(560), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END));
    }

    /** InputStream.readAllBytes needs Android 13; this TV runs 11. */
    private static String readAll(java.io.InputStream in) throws java.io.IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        return new String(out.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
    }

    /** Sound only when nothing else is playing. The WebView takes audio focus itself when it plays, so the Adhan (which
     *  takes the focus exclusively) or any other app silences the trailer; it also stops by itself after 90 seconds. */
    private boolean trailerSound() {
        android.media.AudioManager am = (android.media.AudioManager) getSystemService(Context.AUDIO_SERVICE);
        return !am.isMusicActive();
    }

    private final Runnable trailerStop = this::stopTrailer;

    private void stopTrailer() {
        main.removeCallbacks(trailerStart);
        main.removeCallbacks(trailerStop);
        trailerLoadedKey = null;
        if (heroWeb == null) return;
        heroWeb.animate().cancel();
        heroWeb.setAlpha(0f);
        heroWeb.loadUrl("about:blank");
    }

    private String trailerLoadedKey;

    private int queueIndex() {
        for (int i = 0; i < heroQueue.size(); i++) {
            if ((platformName(heroQueue.get(i)[0]) + "|" + heroQueue.get(i)[1]).equals(heroKey)) return i;
        }
        return -1;
    }

    private boolean played(String title) {
        return prefs.getBoolean("played:" + title, false);
    }

    /** The trailer finished (or there is none): slide to the next suggestion. An unseen trailer plays; one already seen
     *  just shows the suggestion for a few seconds and moves on, until an unseen one turns up (one pass of the list). */
    private void advanceHero() {
        if (!resumed || !trailerZone() || heroQueue.size() < 2) return;
        int at = queueIndex();
        int n = heroQueue.size();
        int next = (at + 1) % n;
        String[] p = heroQueue.get(next);
        heroSlide = true;
        showHero(platformName(p[0]), p[1], p[2], p[4]);
        dotsAt(next, n);
        String[] after = heroQueue.get((next + 1) % n);
        ((TextView) findViewById(R.id.heroNext)).setText("Up next: " + after[1]);
        if (played(p[1])) main.postDelayed(suggestNext, 4000);   // seen already: just the suggestion, then on
    }

    @android.webkit.JavascriptInterface
    public void trailerEnded() {
        main.post(() -> {
            if (trailerLoadedKey == null || !trailerLoadedKey.equals(heroKey)) return;
            prefs.edit().putBoolean("played:" + heroTitle.getText(), true).apply();
            trailerLoadedKey = null;
            main.postDelayed(suggestNext, 1200);
        });
    }

    /** The trailer plays while Home is at rest (the default focus) or on the Apps row; anywhere else it pauses where it is. */
    private boolean trailerZone() {
        View f = getCurrentFocus();
        if (f == null || f.getId() == R.id.btnAssistant || f.getId() == R.id.hero) return true;
        View apps = findViewById(R.id.appsRow);
        for (View v = f; v != null; v = v.getParent() instanceof View ? (View) v.getParent() : null) {
            if (v == apps) return true;
        }
        return false;
    }

    private void trailerZoneChanged() {
        if (heroWeb == null) return;
        if (trailerZone()) {
            if (trailerLoadedKey != null && trailerLoadedKey.equals(heroKey)) heroWeb.evaluateJavascript("if(window.c)c('playVideo')", null);
            else { main.removeCallbacks(trailerStart); main.postDelayed(trailerStart, 800); }
        } else {
            main.removeCallbacks(trailerStart);
            heroWeb.evaluateJavascript("if(window.c)c('pauseVideo')", null);
        }
    }

    private void startTrailer() {
        if (heroWeb == null || heroTitle.getText().length() == 0 || !trailerZone()) return;
        final String title = heroTitle.getText().toString();
        final String key = heroKey;
        io.execute(() -> {
            String id = prefs.getString("trailer:" + title, null);
            if (id == null && System.currentTimeMillis() > trailerBackoffUntil) {
                try {
                    String q = java.net.URLEncoder.encode(title + " official trailer", "UTF-8");
                    java.net.URL u = new java.net.URL("https://www.googleapis.com/youtube/v3/search?part=snippet&type=video"
                            + "&videoEmbeddable=true&maxResults=1&q=" + q + "&key=" + BuildConfig.YOUTUBE_API_KEY);
                    java.net.HttpURLConnection c = (java.net.HttpURLConnection) u.openConnection();
                    c.setConnectTimeout(6000);
                    c.setReadTimeout(8000);
                    if (c.getResponseCode() == 200) {
                        try (java.io.InputStream in = c.getInputStream()) {
                            String body = readAll(in);
                            org.json.JSONArray items = new org.json.JSONObject(body).getJSONArray("items");
                            id = items.length() == 0 ? "" : items.getJSONObject(0).getJSONObject("id").getString("videoId");
                            prefs.edit().putString("trailer:" + title, id).apply();
                        }
                    } else {
                        trailerBackoffUntil = System.currentTimeMillis() + 3600_000L;   // quota or bad key: try again in an hour
                    }
                } catch (Exception ignored) {
                }
            }
            final String video = id;
            if (video == null || video.isEmpty()) {
                if (video != null) main.post(() -> { if (key.equals(heroKey) && trailerZone()) main.postDelayed(suggestNext, 5000); });
                return;
            }
            main.post(() -> {
                if (!key.equals(heroKey) || heroWeb == null || !trailerZone()) return;
                boolean sound = trailerSound();
                String html = "<html><body style='margin:0;background:#000;overflow:hidden'>"
                        + "<iframe style='position:absolute;top:50%;left:0;width:100vw;height:56.25vw;transform:translateY(-50%);border:0' "
                        + "src='https://www.youtube.com/embed/" + video + "?autoplay=1&mute=1&enablejsapi=1&controls=0&modestbranding=1&playsinline=1"
                        + "&rel=0&disablekb=1&fs=0&iv_load_policy=3&origin=https://tvhome.example.com' allow='autoplay' referrerpolicy='strict-origin-when-cross-origin'></iframe>"
                        + "<script>var f=document.querySelector('iframe');function c(fn,a){f.contentWindow.postMessage(JSON.stringify({event:'command',func:fn,args:a||[]}),'*');}"
                        + "var done=false;function end(){if(!done){done=true;TV.trailerEnded();}}"
                        + "window.addEventListener('message',function(e){try{var d=typeof e.data==='string'?JSON.parse(e.data):e.data;"
                        + "if((d.event==='onStateChange'&&d.info===0)||(d.event==='infoDelivery'&&d.info&&d.info.playerState===0))end();}catch(x){}});"
                        + "var n=0,t=setInterval(function(){f.contentWindow.postMessage(JSON.stringify({event:'listening',id:1,channel:'widget'}),'*');if(++n>10)clearInterval(t);},600);"
                        + (sound ? "setTimeout(function(){c('unMute');c('setVolume',[100]);c('playVideo');},2500);" : "") + "</script>"
                        + "</body></html>";
                heroWeb.loadDataWithBaseURL("https://tvhome.example.com/", html, "text/html", "utf-8", null);
                trailerLoadedKey = key;
            });
        });
    }

    /** A Spotify playlist: its square cover on the left, the name and kind on dark glass beside it. */
    private View spotifyTile(String title, String tag, String link, String cover) {
        int h = dp(74), w = dp(200);
        FrameLayout tile = baseTile(w, h, 0xFF1DB954);
        tile.setContentDescription(title + ", Spotify");
        LinearLayout inner = new LinearLayout(this);
        inner.setOrientation(LinearLayout.HORIZONTAL);
        inner.setGravity(Gravity.CENTER_VERTICAL);
        ImageView art = new ImageView(this);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.setBackgroundColor(0xFF121212);
        inner.addView(art, new LinearLayout.LayoutParams(h, h));
        LinearLayout text = new LinearLayout(this);
        text.setOrientation(LinearLayout.VERTICAL);
        text.setPadding(dp(8), 0, dp(6), 0);
        TextView name = new TextView(this);
        name.setText(title);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        name.setTextColor(Color.WHITE);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setTypeface(getResources().getFont(R.font.outfit_medium));
        TextView sub = new TextView(this);
        sub.setText(tag);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f);
        sub.setTextColor(0xFF1ED760);
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        text.addView(name);
        text.addView(sub);
        inner.addView(text, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        tile.addView(inner, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        addFrame(tile);
        View.OnFocusChangeListener baseFocus = tile.getOnFocusChangeListener();
        tile.setOnFocusChangeListener((v, f) -> {
            if (baseFocus != null) baseFocus.onFocusChange(v, f);
            if (f) { showHero("Spotify", title, tag, cover); heroDots(v); }
        });
        tile.setOnClickListener(v -> openPick("spotify", link));
        if (!cover.isEmpty()) loadPicture(art, Uri.withAppendedPath(POSTER, cover), h);
        return tile;
    }

    /** Google Assistant, the way the remote's mic button starts it; TV Agent where there is no Assistant. */
    private void openAssistant() {
        try {
            startActivity(new Intent(Intent.ACTION_ASSIST).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException noAssistant) {
            Toast.makeText(this, "No assistant on this TV", Toast.LENGTH_SHORT).show();
        }
    }

    /** The hold-OK menu; the third line, bringing hidden titles back, only once something is hidden. */
    private String[] pickMenuItems(String platform) {
        int hidden = prefs.getStringSet("watched", Collections.emptySet()).size();
        String[] base = {"✓  Already watched — hide it", "▶  Open in " + platformName(platform)};
        if (hidden == 0) return base;
        return new String[] {base[0], base[1], "↺  Show hidden titles again (" + hidden + ")"};
    }

    /** Hold OK on a pick: open it, or mark it already watched, which takes it off Home for good. */
    private void pickMenu(String platform, String title, String link, View tile) {
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(title)
                .setItems(pickMenuItems(platform), (d, which) -> {
                    if (which == 1) {
                        openPick(platform, link);
                        return;
                    }
                    if (which == 2) {
                        prefs.edit().remove("watched").apply();
                        picksShown = "";
                        loadInfo();
                        Toast.makeText(this, "Hidden titles are back", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    Set<String> watched = new LinkedHashSet<>(prefs.getStringSet("watched", Collections.emptySet()));
                    watched.add(platform + "|" + title);
                    prefs.edit().putStringSet("watched", watched).apply();
                    // Focus moves to the neighbour first, so the remote stays in the row.
                    ViewGroup row = (ViewGroup) tile.getParent();
                    int i = row.indexOfChild(tile);
                    View next = row.getChildCount() > 1 ? row.getChildAt(i + 1 < row.getChildCount() ? i + 1 : i - 1) : null;
                    if (next != null) next.requestFocus();
                    tile.animate().alpha(0f).scaleX(0.6f).scaleY(0.6f).setDuration(220).withEndAction(() -> {
                        row.removeView(tile);
                        picksShown = "";
                    }).start();
                    Toast.makeText(this, "Hidden: " + title, Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    private View pickTile(String platform, String title, String tag, String link, String poster) {
        int w = dp(132), h = dp(74);
        FrameLayout tile = new FrameLayout(this);
        tile.setFocusable(true);
        tile.setClickable(true);
        tile.setContentDescription(title + ", " + platformName(platform));
        tile.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(16)); }
        });
        tile.setClipToOutline(true);
        // Until (or unless) a poster arrives: a deep gradient in the platform's colour, with the title on it.
        GradientDrawable base = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[] {platformColour(platform) & 0x00FFFFFF | 0x99000000, 0xFF0A1222});
        tile.setBackground(base);

        ImageView art = new ImageView(this);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        tile.addView(art, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        View shade = new View(this);
        shade.setBackgroundResource(R.drawable.pick_shade);
        tile.addView(shade, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        TextView badge = new TextView(this);
        badge.setText(platformBadge(platform));
        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 8.5f);
        badge.setLetterSpacing(0.08f);
        badge.setTextColor(Color.WHITE);
        badge.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        badge.setPadding(dp(5), dp(1), dp(5), dp(1));
        GradientDrawable bb = new GradientDrawable();
        bb.setCornerRadius(dp(4));
        bb.setColor(platformColour(platform));
        badge.setBackground(bb);
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        bl.setMargins(dp(6), dp(6), 0, 0);
        tile.addView(badge, bl);

        LinearLayout text = new LinearLayout(this);
        text.setOrientation(LinearLayout.VERTICAL);
        text.setPadding(dp(7), 0, dp(7), dp(5));
        TextView name = new TextView(this);
        name.setText(title);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        name.setTextColor(Color.WHITE);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setTypeface(getResources().getFont(R.font.outfit_medium));
        TextView sub = new TextView(this);
        sub.setText(tag);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f);
        sub.setTextColor(0xCC67E8F9);
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        text.addView(name);
        text.addView(sub);
        tile.addView(text, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));

        View frame = new View(this);
        frame.setBackgroundResource(R.drawable.pick_tile);
        frame.setDuplicateParentStateEnabled(true);
        tile.addView(frame, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // The same gap after every tile, so a tile moved from the front to the end keeps the spacing even.
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, h);
        lp.setMarginEnd(dp(12));
        tile.setLayoutParams(lp);
        // While focused: a small hint that holding OK marks the title already watched.
        TextView hint = badge("HOLD OK · WATCHED?", 0xCC06101F);
        hint.setVisibility(View.GONE);
        FrameLayout.LayoutParams hl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        hl.setMargins(0, dp(6), dp(6), 0);
        tile.addView(hint, hl);
        tile.setOnFocusChangeListener((v, focused) -> {
            v.animate().scaleX(focused ? 1.12f : 1f).scaleY(focused ? 1.12f : 1f)
                    .translationZ(focused ? dp(10) : 0).setDuration(180).setInterpolator(new DecelerateInterpolator()).start();
            hint.setVisibility(focused ? View.VISIBLE : View.GONE);
            if (focused) { showHero(platformName(platform), title, tag, poster); heroDots(v); }
        });
        tile.setOnClickListener(v -> openPick(platform, link));
        tile.setOnLongClickListener(v -> {
            pickMenu(platform, title, link, v);
            return true;
        });
        if (!poster.isEmpty()) loadPicture(art, Uri.withAppendedPath(POSTER, poster), w);
        return tile;
    }

    /** Reads a picture from Home Info off the main thread, scaled to about the tile's width, and fades it in. */
    private void loadPicture(ImageView into, Uri uri, int width) {
        io.execute(() -> {
            android.graphics.Bitmap b = null;
            try {
                android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {
                    android.graphics.BitmapFactory.decodeStream(in, null, o);
                }
                int sample = 1;
                while (o.outWidth / (sample * 2) >= width) sample *= 2;
                o = new android.graphics.BitmapFactory.Options();
                o.inSampleSize = sample;
                try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {
                    b = android.graphics.BitmapFactory.decodeStream(in, null, o);
                }
            } catch (Exception ignored) {
            }
            android.graphics.Bitmap bitmap = b;
            if (bitmap != null) main.post(() -> {
                into.setAlpha(0f);
                into.setImageBitmap(bitmap);
                into.animate().alpha(1f).setDuration(350).start();
            });
        });
    }

    /** Opens the title in its own app (Netflix's title page, a Prime Video or YouTube search); else the app. */
    private void openPick(String platform, String link) {
        String pkg = platformPackage(platform);
        if (!installed(pkg)) {
            Toast.makeText(this, platformName(platform) + " is not installed", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(link)).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException e) {
            Intent i = getPackageManager().getLeanbackLaunchIntentForPackage(pkg);
            if (i == null) i = getPackageManager().getLaunchIntentForPackage(pkg);
            if (i != null) start(i);
        }
    }

    private static String platformPackage(String p) {
        switch (p) {
            case "netflix": return "com.netflix.ninja";
            case "prime": return "com.amazon.amazonvideo.livingroom";
            case "spotify": return "com.spotify.tv.android";
            default: return "com.google.android.youtube.tv";
        }
    }

    private static String platformName(String p) {
        switch (p) {
            case "netflix": return "Netflix";
            case "prime": return "Prime Video";
            case "spotify": return "Spotify";
            default: return "YouTube";
        }
    }

    private static String platformBadge(String p) {
        switch (p) {
            case "netflix": return "NETFLIX";
            case "prime": return "PRIME";
            default: return "▶ YOUTUBE";
        }
    }

    private static int platformColour(String p) {
        switch (p) {
            case "netflix": return 0xFFE50914;
            case "prime": return 0xFF1A98FF;
            default: return 0xFFFF0033;
        }
    }

    private View headline(String topic, String title, String source) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, dp(4), dp(6), dp(2));
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView chip = new TextView(this);
        chip.setText(topic.toUpperCase(Locale.ROOT));
        chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        chip.setLetterSpacing(0.16f);
        chip.setTextColor(Color.WHITE);
        chip.setPadding(dp(7), dp(1), dp(7), dp(1));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(4));
        bg.setColor(topicColour(topic));
        chip.setBackground(bg);
        top.addView(chip);
        if (source != null) {
            TextView src = new TextView(this);
            src.setText(source);
            src.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            src.setTextColor(0x8CFFFFFF);
            src.setSingleLine(true);
            src.setPadding(dp(10), 0, 0, 0);
            top.addView(src);
        }
        row.addView(top);
        TextView text = new TextView(this);
        text.setText(title);
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16.5f);
        text.setTextColor(0xF2FFFFFF);
        text.setMaxLines(headlineLines());
        text.setEllipsize(TextUtils.TruncateAt.END);
        text.setIncludeFontPadding(false);
        text.setLineSpacing(dp(2), 1f);
        text.setPadding(0, dp(5), 0, dp(3));
        row.addView(text);
        row.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, rowHeight));
        return row;
    }

    /** Two lines of headline need about 76 dp with the topic chip; less than that, one line. */
    private int headlineLines() {
        return rowHeight >= dp(76) ? 2 : 1;
    }

    private static int topicColour(String topic) {
        switch (topic.toLowerCase(Locale.ROOT)) {
            case "world": return 0xFFDC2626;
            case "india": return 0xFFEA8A0C;
            case "us": return 0xFF2563EB;
            case "tech": return 0xFF0D9488;
            case "geopolitics": return 0xFF7C3AED;
            default: return 0xFF475569;
        }
    }

    /** Every few seconds the list glides up by one headline; the top one goes round to the bottom. */
    private void stepNews() {
        if (!resumed || !newsCard.isShown()) return;
        main.postDelayed(step, STEP_MS);
        View window = findViewById(R.id.newsWindow);
        if (newsRows.getChildCount() * rowHeight <= window.getHeight()) return;
        newsRows.animate().translationY(-rowHeight).setDuration(STEP_ANIM_MS)
                .setInterpolator(new PathInterpolator(0.45f, 0f, 0.25f, 1f))
                .withEndAction(() -> {
                    View first = newsRows.getChildAt(0);
                    newsRows.removeViewAt(0);
                    newsRows.addView(first);
                    newsRows.setTranslationY(0);
                }).start();
    }

    /**
     * The first screen ends exactly at the TV's bottom edge: the "scroll down for apps" capsule sits on it, just under
     * the markets, and any spare height goes above the markets, pushing them down.
     */
    private void pinAppsHint() {
        View hint = findViewById(R.id.appsHint);
        if (hint.getHeight() == 0 || contentScroll.getHeight() == 0) return;
        // Only on a settled layout: a change still waiting to be laid out would be counted twice.
        if (hint.isLayoutRequested() || content.isLayoutRequested() || markets.isLayoutRequested()) {
            hint.post(this::pinAppsHint);
            return;
        }
        ViewGroup.MarginLayoutParams hl = (ViewGroup.MarginLayoutParams) hint.getLayoutParams();
        ViewGroup.MarginLayoutParams ml = (ViewGroup.MarginLayoutParams) markets.getLayoutParams();
        int gap = dp(5);
        int spare = contentScroll.getHeight() - hint.getBottom() + (hl.topMargin - gap);
        int wantMarkets = Math.max(dp(4), ml.topMargin + spare);
        if (hl.topMargin != gap || ml.topMargin != wantMarkets) {
            hl.topMargin = gap;
            ml.topMargin = wantMarkets;
            hint.setLayoutParams(hl);
            markets.setLayoutParams(ml);
        }
    }

    // ---- cast: phones and computers onto the TV ---------------------------------------------------------

    private static final String MIRACAST = "com.vt.miracast";

    /**
     * 📲 Cast: how to put a phone call or a computer on this TV. iPhone, iPad and Mac use the TV's built-in AirPlay
     * receiver (always listening, as the TV's name); Android phones and Windows PCs use Miracast, received by the TV's
     * Screen Sharing app, which this opens. A FaceTime or WhatsApp video call mirrored this way shows on the TV with
     * the phone's own camera and microphone.
     */
    private void showCast() {
        String tv = Settings.Global.getString(getContentResolver(), "device_name");
        if (tv == null || tv.isEmpty()) tv = "this TV";
        String name = tv;
        String[] items = {
                "📱  iPhone · FaceTime, WhatsApp video, photos",
                "💻  MacBook · mirror or extend the screen",
                "🪟  Windows PC · mirror or extend the screen",
                "🤖  Android phone · calls, apps, photos",
        };
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Cast to " + name)
                .setItems(items, (d, which) -> castHelp(which, name))
                .show();
    }

    private void castHelp(int which, String tv) {
        String title, body;
        boolean miracast = which >= 2;
        switch (which) {
            case 0:
                title = "iPhone → " + tv;
                body = "1. Start the FaceTime or WhatsApp call on the iPhone (or open what you want to show).\n"
                        + "2. Swipe down from the top-right corner to open Control Center.\n"
                        + "3. Tap Screen Mirroring, then \u201c" + tv + "\u201d.\n\n"
                        + "The call shows here; the iPhone's camera and microphone stay in use, so keep the phone facing you. "
                        + "To stop, tap Screen Mirroring again and choose Stop Mirroring.";
                break;
            case 1:
                title = "MacBook → " + tv;
                body = "1. Click Control Center in the Mac's menu bar (the two switches icon).\n"
                        + "2. Click Screen Mirroring, then \u201c" + tv + "\u201d.\n"
                        + "3. Choose Mirror Built-in Display, or Use As Separate Display to extend the desktop.\n\n"
                        + "Both need to be on the same Wi-Fi. FaceTime on the Mac works this way too.";
                break;
            case 2:
                title = "Windows PC → " + tv;
                body = "Choose Open Screen Sharing below, then on the PC:\n\n"
                        + "1. Press Windows key + K.\n"
                        + "2. Pick \u201c" + tv + "\u201d from the list.\n"
                        + "3. For a second screen, press Windows key + P and choose Extend.\n\n"
                        + "Same Wi-Fi network; the first time, the TV may ask to allow the PC.";
                break;
            default:
                title = "Android phone → " + tv;
                body = "Choose Open Screen Sharing below, then on the phone:\n\n"
                        + "1. Swipe down twice for Quick Settings.\n"
                        + "2. Tap Smart View (Samsung), Screen Cast or Cast, then \u201c" + tv + "\u201d.\n\n"
                        + "WhatsApp, Meet and Duo calls show here with the phone's camera. For a desktop like Samsung DeX, "
                        + "open Smart View and choose DeX on the TV.";
        }
        if (miracast && installed(MIRACAST)) {
            Intent i = getPackageManager().getLeanbackLaunchIntentForPackage(MIRACAST);
            if (i == null) i = getPackageManager().getLaunchIntentForPackage(MIRACAST);
            if (i == null) i = new Intent(Intent.ACTION_MAIN).setComponent(new ComponentName(MIRACAST, MIRACAST + ".BoxActivity"));
            Intent open = i;
            new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle(title).setMessage(body)
                    .setPositiveButton("Open Screen Sharing", (d, w) -> start(open))
                    .setNegativeButton("Close", null)
                    .show();
            return;
        }
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(title).setMessage(body)
                .setPositiveButton("OK", null)
                .show();
    }

    // ---- media rows ------------------------------------------------------------------------------------

    /** A titled row in mediaRows: a small cyan dot, the title, a hint, and the drifting row of tiles. */
    private Lane makeLane(String title, String hint, int home) {
        LinearLayout block = new LinearLayout(this);
        block.setOrientation(LinearLayout.VERTICAL);
        block.setClipChildren(false);
        block.setVisibility(View.GONE);
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(4), dp(4), 0, dp(2));
        View dot = new View(this);
        dot.setVisibility(View.GONE);
        head.addView(dot, new LinearLayout.LayoutParams(dp(6), dp(6)));
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        t.setLetterSpacing(0f);
        t.setTextColor(0xFFFFFFFF);
        t.setTypeface(getResources().getFont(R.font.outfit_medium));
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tl.setMarginStart(dp(8));
        head.addView(t, tl);
        TextView h = new TextView(this);
        h.setText(hint);
        h.setVisibility(View.GONE);
        h.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
        h.setTextColor(0x80E6FBFF);
        h.setSingleLine(true);
        h.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        hl.setMarginStart(dp(12));
        head.addView(h, hl);
        block.addView(head);

        android.widget.HorizontalScrollView scroll = new android.widget.HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setClipChildren(false);
        scroll.setClipToPadding(false);
        scroll.setHorizontalFadingEdgeEnabled(true);
        scroll.setFadingEdgeLength(dp(36));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setClipChildren(false);
        row.setPadding(dp(4), dp(4), dp(12), dp(4));
        scroll.addView(row, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sl.topMargin = 0;
        block.addView(scroll, sl);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bl.topMargin = dp(1);
        ((LinearLayout) findViewById(R.id.mediaRows)).addView(block, bl);
        Lane lane = new Lane(block, scroll, row, home);
        lanes.add(lane);
        return lane;
    }

    /** Fills a lane, keeping the first tile at the start; the right-to-left rows start at 0, the other a tile in. */
    private void fillLane(Lane lane, List<View> tiles) {
        if (lane == storiesLane) { lane.block.setVisibility(View.GONE); return; }   // stories live in the screensaver now
        boolean hadFocus = lane.row.hasFocus();
        lane.row.removeAllViews();
        for (View v : tiles) lane.row.addView(v);
        lane.block.setVisibility(tiles.isEmpty() ? View.GONE : View.VISIBLE);
        lane.scroll.scrollTo(0, 0);
        if (hadFocus && lane.row.getChildCount() > 0) lane.row.getChildAt(0).requestFocus();
    }

    /** "World|title|BBC|link|file": a picture with the topic and the headline over it. */
    private void showStories(List<String> stories) {
        String key = TextUtils.join("\n", stories);
        if (key.equals(storiesShown)) return;
        storiesShown = key;
        List<View> tiles = new ArrayList<>();
        for (String st : stories) {
            String[] p = st.split("\\|", -1);
            if (p.length < 5) continue;
            tiles.add(storyTile(p[0], p[1], p[2], p[3], p[4]));
        }
        fillLane(storiesLane, tiles);
    }

    private View storyTile(String topic, String title, String source, String link, String picture) {
        int w = dp(160), h = dp(56);
        FrameLayout tile = baseTile(w, h, 0xFF0A1222);
        tile.setContentDescription(title);
        ImageView art = new ImageView(this);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        tile.addView(art, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        View shade = new View(this);
        shade.setBackgroundResource(R.drawable.pick_shade);
        tile.addView(shade, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        TextView chip = badge(topic.toUpperCase(Locale.ROOT) + "  ·  " + source, topicColour(topic));
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
        cl.setMargins(dp(6), dp(6), 0, 0);
        tile.addView(chip, cl);
        TextView text = new TextView(this);
        text.setText(title);
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        text.setTextColor(Color.WHITE);
        text.setMaxLines(2);
        text.setEllipsize(TextUtils.TruncateAt.END);
        text.setLineSpacing(0, 0.95f);
        text.setTypeface(getResources().getFont(R.font.outfit_medium));
        text.setPadding(dp(7), 0, dp(7), dp(4));
        tile.addView(text, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        addFrame(tile);
        tile.setOnClickListener(v -> openStory(link));
        if (!picture.isEmpty()) loadPicture(art, Uri.withAppendedPath(STORY, picture), w);
        return tile;
    }

    /** A story opens in the TV's browser; without one, every headline in the Today app. */
    private void openStory(String link) {
        try {
            if (link.isEmpty()) throw new RuntimeException("no link");
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException e) {
            start(new Intent().setComponent(new ComponentName("com.gathin.homeinfo", "com.gathin.homeinfo.TodayActivity")));
        }
    }

    /** The common tile: rounded, focusable, a gradient until its picture arrives, growing a little when focused. */
    private FrameLayout baseTile(int w, int h, int colour) {
        FrameLayout tile = new FrameLayout(this);
        tile.setFocusable(true);
        tile.setClickable(true);
        tile.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(16)); }
        });
        tile.setClipToOutline(true);
        tile.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[] {colour & 0x00FFFFFF | 0x66000000, 0xFF23252C}));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, h);
        lp.setMarginEnd(dp(14));
        tile.setLayoutParams(lp);
        tile.setOnFocusChangeListener((v, focused) -> v.animate().scaleX(focused ? 1.1f : 1f).scaleY(focused ? 1.1f : 1f)
                .translationZ(focused ? dp(10) : 0).setDuration(180).setInterpolator(new DecelerateInterpolator()).start());
        return tile;
    }

    private void addFrame(FrameLayout tile) {
        View frame = new View(this);
        frame.setBackgroundResource(R.drawable.pick_tile);
        frame.setDuplicateParentStateEnabled(true);
        tile.addView(frame, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private TextView badge(String text, int colour) {
        TextView b = new TextView(this);
        b.setText(text);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 7.5f);
        b.setLetterSpacing(0.08f);
        b.setTextColor(Color.WHITE);
        b.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        b.setSingleLine(true);
        b.setPadding(dp(5), dp(1), dp(5), dp(1));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(4));
        bg.setColor(colour);
        b.setBackground(bg);
        return b;
    }

    // ---- words pane ------------------------------------------------------------------------------------

    /** The words glide in at the right edge of the pane and out at the left, round and round, about 45 dp a second. */
    private void startWords() {
        View window = findViewById(R.id.wordsWindow);
        View line = findViewById(R.id.wordsLine);
        int w = window.getWidth();
        line.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        int textWidth = line.getMeasuredWidth();
        if (w == 0 || textWidth == 0) return;
        if (words != null) words.cancel();
        words = android.animation.ObjectAnimator.ofFloat(line, View.TRANSLATION_X, w, -textWidth);
        words.setDuration((long) ((w + textWidth) / (45 * density) * 1000));
        words.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        words.setInterpolator(new android.view.animation.LinearInterpolator());
        words.start();
        if (!resumed) words.pause();
    }

    // ---- apps grid -------------------------------------------------------------------------------------

    private static final int APPS_PER_LINE = 6;
    private List<App> shownApps = new ArrayList<>();
    /** The app being moved (hold OK, Move); the arrows carry it, OK or Back puts it down. */
    private String movingPkg;

    private List<String> appOrder() {
        List<String> out = new ArrayList<>();
        for (String x : prefs.getString("app_order", "").split(",")) if (!x.isEmpty()) out.add(x);
        return out;
    }

    /** Hold OK on an app: move it, keep it at the top, uninstall it, or open its App info. */
    private void appMenu(App a, boolean favourite) {
        boolean system;
        try {
            system = (getPackageManager().getApplicationInfo(a.pkg, 0).flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0;
        } catch (PackageManager.NameNotFoundException e) {
            return;
        }
        String[] items = {
                "✥  Move",
                favourite ? "☆  Remove from the top" : "★  Keep at the top",
                system ? "🗑  Uninstall (built-in: disable in App info)" : "🗑  Uninstall",
                "ⓘ  App info",
        };
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(a.label)
                .setItems(items, (d, which) -> {
                    switch (which) {
                        case 0: startMove(a.pkg); break;
                        case 1: toggleFavourite(a.pkg); break;
                        case 2:
                            if (system) openAppInfo(a.pkg);
                            else start(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + a.pkg)));
                            break;
                        default: openAppInfo(a.pkg);
                    }
                })
                .show();
    }

    private void openAppInfo(String pkg) {
        start(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg)));
    }

    private void startMove(String pkg) {
        // From now on the order on screen is the saved order.
        List<String> order = new ArrayList<>();
        for (App x : shownApps) order.add(x.pkg);
        prefs.edit().putString("app_order", TextUtils.join(",", order)).apply();
        movingPkg = pkg;
        openApps(false);   // apps are moved in the full list
        redrawApps();
        Toast.makeText(this, "Use the arrows to move it, then OK", Toast.LENGTH_SHORT).show();
    }

    /** One step in the grid: left/right by one, up/down by a line. */
    private void moveBy(int delta) {
        int i = -1;
        for (int k = 0; k < shownApps.size(); k++) if (shownApps.get(k).pkg.equals(movingPkg)) i = k;
        int j = i + delta;
        if (i < 0 || j < 0 || j >= shownApps.size()) return;
        App a = shownApps.remove(i);
        shownApps.add(j, a);
        List<String> order = new ArrayList<>();
        for (App x : shownApps) order.add(x.pkg);
        prefs.edit().putString("app_order", TextUtils.join(",", order)).apply();
        redrawApps();
    }

    private void finishMove() {
        String pkg = movingPkg;
        movingPkg = null;
        redrawApps();
        View t = findTile(pkg);
        if (t != null) t.requestFocus();
        Toast.makeText(this, "Moved", Toast.LENGTH_SHORT).show();
        loadApps(null);   // the rail follows the new order
    }

    private void redrawApps() {
        showAppsGrid(shownApps, favourites());
        View t = findTile(movingPkg);
        if (t != null) t.requestFocus();
    }

    private View findTile(String pkg) {
        if (pkg == null) return null;
        return ((View) findViewById(R.id.appsGrid)).findViewWithTag(pkg);
    }

    /** Every app as a banner tile, six to a line, below the markets. */
    private void showAppsGrid(List<App> apps, List<String> favs) {
        LinearLayout topRow = findViewById(R.id.appsRow);
        // Rebuilt with the remote on it (coming back to Home does that): keep its place, or it lands on the top bar.
        View held = topRow.getFocusedChild();
        int heldAt = topRow.indexOfChild(held);
        Object heldTag = held != null && getCurrentFocus() != null ? getCurrentFocus().getTag() : null;
        if (held != null) contentScroll.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        topRow.removeAllViews();
        topRow.addView(assistantTile());
        List<App> row = new ArrayList<>();
        for (String p : firstApps) for (App a : apps) if (a.pkg.equals(p)) row.add(a);
        for (App a : apps) if (!row.contains(a) && !hiddenApps.contains(a.pkg)) row.add(a);
        for (App a : row.subList(0, Math.min(14, row.size()))) topRow.addView(gridApp(a, favs.contains(a.pkg)));
        boolean open = appsOpen();
        Object at = open && getCurrentFocus() != null ? getCurrentFocus().getTag() : null;
        if (showRecent(apps, favs)) topRow.addView(continueTile());
        topRow.addView(allAppsTile());
        if (held != null) {
            contentScroll.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            View again = heldTag instanceof String ? topRow.findViewWithTag(heldTag) : null;
            if (again == null) again = topRow.getChildAt(Math.min(heldAt, topRow.getChildCount() - 1));
            again.requestFocus();
        }
        LinearLayout grid = findViewById(R.id.appsGrid);
        fillGrid(grid, apps, favs);
        // Rebuilt while open (an app came, went or moved): the remote goes back to where it was.
        if (open && movingPkg == null) {
            View again = at instanceof String ? openGrid().findViewWithTag(at) : null;
            if (again != null) again.requestFocus();
            else focusFirstApp();
        }
    }

    /** Tiles six to a line. */
    private void fillGrid(LinearLayout grid, List<App> apps, List<String> favs) {
        grid.removeAllViews();
        LinearLayout line = null;
        for (int i = 0; i < apps.size(); i++) {
            if (i % APPS_PER_LINE == 0) {
                line = new LinearLayout(this);
                line.setOrientation(LinearLayout.HORIZONTAL);
                line.setClipChildren(false);
                line.setPadding(dp(4), dp(9), 0, dp(3));
                line.setClipToPadding(false);   // the highlight grows past the tile
                grid.addView(line);
            }
            line.addView(gridApp(apps.get(i), favs.contains(apps.get(i).pkg)));
        }
    }

    // ---- all apps and continue watching: one page, from the last two tiles of the Apps row ---------------

    private boolean appsOpen() {
        return findViewById(R.id.appsPanel).getVisibility() == View.VISIBLE;
    }

    /** The page shows the recent apps rather than all of them. */
    private boolean pageRecent;

    private LinearLayout openGrid() {
        return findViewById(pageRecent ? R.id.recentGrid : R.id.appsGrid);
    }

    private void openApps(boolean recent) {
        if (appsOpen() && pageRecent == recent) return;
        pageRecent = recent;
        if (recent) showRecent(shownApps, favourites());   // up to this moment
        ((TextView) findViewById(R.id.appsPanelTitle)).setText(recent ? "Continue watching" : "All apps");
        View panel = findViewById(R.id.appsPanel);
        openGrid().setVisibility(View.VISIBLE);
        panel.setVisibility(View.VISIBLE);
        focusFirstApp();
        findViewById(recent ? R.id.appsGrid : R.id.recentGrid).setVisibility(View.GONE);
        panel.scrollTo(0, 0);
        contentScroll.setVisibility(View.INVISIBLE);   // so the remote cannot wander into Home behind it
    }

    private void closeApps() {
        contentScroll.setVisibility(View.VISIBLE);
        View tile = findViewById(R.id.appsRow).findViewWithTag(pageRecent ? CONTINUE : ALL_APPS);
        if (tile != null) tile.requestFocus();
        findViewById(R.id.appsPanel).setVisibility(View.GONE);
    }

    private void focusFirstApp() {
        if (openGrid().getChildCount() > 0) openGrid().getChildAt(0).requestFocus();
    }

    private static final String CONTINUE = "continue-watching";
    private static final String ALL_APPS = "all-apps";

    /** Nine dots, the last tile of the Apps row. */
    private View allAppsTile() {
        LinearLayout dots = new LinearLayout(this);
        dots.setOrientation(LinearLayout.VERTICAL);
        for (int y = 0; y < 3; y++) {
            LinearLayout line = new LinearLayout(this);
            for (int x = 0; x < 3; x++) {
                View dot = new View(this);
                GradientDrawable g = new GradientDrawable();
                g.setShape(GradientDrawable.OVAL);
                g.setColor(Color.WHITE);
                dot.setBackground(g);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(7), dp(7));
                lp.setMargins(dp(3), dp(3), dp(3), dp(3));
                line.addView(dot, lp);
            }
            dots.addView(line);
        }
        return pageTile("All apps", ALL_APPS, dots, false);
    }

    private View continueTile() {
        TextView play = new TextView(this);
        play.setText("▶");
        play.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        play.setTextColor(Color.WHITE);
        return pageTile("Continue watching", CONTINUE, play, true);
    }

    private View pageTile(String name, String tag, View icon, boolean recent) {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setClipChildren(false);
        FrameLayout tile = baseTile(dp(124), dp(70), 0xFF2B2D35);
        tile.addView(icon, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        addFrame(tile);
        tile.setTag(tag);
        tile.setContentDescription(name);
        tile.setOnClickListener(v -> openApps(recent));
        cell.addView(tile);
        TextView label = new TextView(this);
        label.setText(name);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        label.setTextColor(0xCCE6FBFF);
        label.setSingleLine(true);
        label.setPadding(dp(2), dp(4), dp(14), 0);
        cell.addView(label, new LinearLayout.LayoutParams(dp(138), ViewGroup.LayoutParams.WRAP_CONTENT));
        return cell;
    }

    /** "Continue watching": the apps used most recently (Android usage stats plus launches made from Home). */
    private boolean showRecent(List<App> apps, List<String> favs) {
        java.util.Map<String, Long> last = new java.util.HashMap<>();
        try {
            android.app.usage.UsageStatsManager usm = (android.app.usage.UsageStatsManager) getSystemService(Context.USAGE_STATS_SERVICE);
            long now = System.currentTimeMillis();
            java.util.Map<String, android.app.usage.UsageStats> stats = usm.queryAndAggregateUsageStats(now - 14L * 24 * 3600 * 1000, now);
            if (stats != null) for (android.app.usage.UsageStats u : stats.values()) {
                if (u.getLastTimeUsed() > 0) last.put(u.getPackageName(), u.getLastTimeUsed());
            }
        } catch (RuntimeException noAccess) {
            // usage access not granted: fall back to launches made from Home only
        }
        for (App a : apps) {
            long mine = prefs.getLong("recent:" + a.pkg, 0);
            Long l = last.get(a.pkg);
            if (mine > (l == null ? 0 : l)) last.put(a.pkg, mine);
        }
        List<App> recent = new ArrayList<>();
        for (App a : apps) {
            if (a.pkg.equals(getPackageName())) continue;
            Long l = last.get(a.pkg);
            if (l != null && l > 0) recent.add(a);
        }
        java.util.Collections.sort(recent, (x, y) -> Long.compare(last.get(y.pkg), last.get(x.pkg)));
        fillGrid(findViewById(R.id.recentGrid), recent.subList(0, Math.min(8, recent.size())), favs);
        return !recent.isEmpty();
    }

    /** Google Assistant as the first Apps-row tile: opens the TV's default assistant, same as the mic button. */
    private View assistantTile() {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setClipChildren(false);
        FrameLayout tile = baseTile(dp(124), dp(70), 0xFF4285F4);
        ImageView art = new ImageView(this);
        try {
            art.setImageDrawable(getPackageManager().getApplicationIcon("com.google.android.katniss"));
        } catch (PackageManager.NameNotFoundException e) {
            art.setImageResource(android.R.drawable.ic_btn_speak_now);
        }
        art.setScaleType(ImageView.ScaleType.FIT_CENTER);
        art.setPadding(dp(12), dp(12), dp(12), dp(12));
        tile.setBackgroundColor(0xFFF1F3F4);
        tile.addView(art, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        addFrame(tile);
        tile.setContentDescription("Google Assistant");
        tile.setOnClickListener(v -> openAssistant());
        cell.addView(tile);
        TextView label = new TextView(this);
        label.setText("Google Assistant");
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        label.setTextColor(0xCCE6FBFF);
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setPadding(dp(2), dp(4), dp(14), 0);
        cell.addView(label, new LinearLayout.LayoutParams(dp(138), ViewGroup.LayoutParams.WRAP_CONTENT));
        return cell;
    }

    private View gridApp(App a, boolean favourite) {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setClipChildren(false);
        FrameLayout tile = baseTile(dp(124), dp(70), 0xFF1E293B);
        ImageView art = new ImageView(this);
        art.setImageDrawable(a.art.getConstantState() != null ? a.art.getConstantState().newDrawable().mutate() : a.art);
        art.setScaleType(a.banner ? ImageView.ScaleType.CENTER_CROP : ImageView.ScaleType.FIT_CENTER);
        int pad = a.banner ? 0 : dp(12);
        art.setPadding(pad, pad, pad, pad);
        tile.addView(art, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        addFrame(tile);
        tile.setContentDescription(a.label);
        tile.setTag(a.pkg);
        tile.setOnClickListener(v -> {
            if (movingPkg != null) finishMove();
            else {
                prefs.edit().putLong("recent:" + a.pkg, System.currentTimeMillis()).apply();
                start(new Intent(Intent.ACTION_MAIN).setComponent(a.component));
            }
        });
        tile.setOnLongClickListener(v -> {
            appMenu(a, favourite);
            return true;
        });
        if (a.pkg.equals(movingPkg)) {
            TextView hint = badge("◀ ▲ ▼ ▶ MOVE · OK DONE", 0xE622D3EE);
            FrameLayout.LayoutParams hl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
            tile.addView(hint, hl);
        }
        cell.addView(tile);
        TextView label = new TextView(this);
        label.setText(favourite ? "★ " + a.label : a.label);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        label.setTextColor(0xCCE6FBFF);
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setPadding(dp(2), dp(4), dp(14), 0);
        cell.addView(label, new LinearLayout.LayoutParams(dp(138), ViewGroup.LayoutParams.WRAP_CONTENT));
        return cell;
    }

    private boolean installed(String pkg) {
        try {
            getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    private void start(Intent i) {
        try {
            startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (RuntimeException e) {
            Toast.makeText(this, "Not available on this TV", Toast.LENGTH_SHORT).show();
        }
    }

    private int dp(float v) {
        return Math.round(v * density);
    }
}
