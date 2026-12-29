package com.gathin.homeplus;

import android.accessibilityservice.AccessibilityService;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * The remote's app buttons (Netflix is the firmware's own) and its Input button.
 *
 * Off unless this build's local.properties says remote.buttons=on: the codes below are one Hisense remote's, and the
 * apps behind them are one household's choice.
 *
 * It lives in Home's process because this TV (Hisense songshan, Android 11) refuses to start other installed apps in
 * the background after a restart. Android then waits forever for a helper that never came up, and switching that
 * helper off and on does not clear the wait. So there are two identical helpers, {@link A} and {@link B}: when the
 * one switched on is not running, {@link #ensure} switches to the other, which Android binds at once since Home is up.
 */
public abstract class KeyService extends AccessibilityService {
    public static final class A extends KeyService { }
    public static final class B extends KeyService { }

    /** The old launcher's helper, which did this job before. */
    private static final String OLD = "com.gathin.tvhome";
    private static final long FIRST_CHECK_MS = 2_500, NEXT_CHECK_MS = 8_000;
    private static final int CHECKS = 4;

    private static KeyService running;   // main thread only

    /** Call when Home opens: checks shortly after, and a few times more until a helper runs. */
    static void ensure(Context c, Handler main) {
        if (!BuildConfig.REMOTE_BUTTONS) return;
        main.removeCallbacksAndMessages(KeyService.class);
        check(c.getApplicationContext(), main, CHECKS, FIRST_CHECK_MS);
    }

    private static void check(Context c, Handler main, int left, long delay) {
        main.postAtTime(() -> {
            if (running != null || left == 0) return;
            try {
                swap(c);
            } catch (SecurityException notGranted) {
                return;   // WRITE_SECURE_SETTINGS is granted by build-and-install.sh; without it this does nothing.
            }
            check(c, main, left - 1, NEXT_CHECK_MS);
        }, KeyService.class, android.os.SystemClock.uptimeMillis() + delay);
    }

    /** Takes the helper that is on (and the old launcher's) off the list and puts the other one on. */
    private static void swap(Context c) {
        ContentResolver cr = c.getContentResolver();
        ComponentName a = new ComponentName(c, A.class), b = new ComponentName(c, B.class);
        String enabled = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        List<String> list = new ArrayList<>();
        boolean hadA = false;
        if (enabled != null) for (String s : enabled.split(":")) {
            ComponentName name = ComponentName.unflattenFromString(s);
            if (name == null) continue;
            if (name.equals(a)) hadA = true;
            if (name.equals(a) || name.equals(b) || name.getPackageName().equals(OLD)) continue;
            list.add(s);
        }
        list.add((hadA ? b : a).flattenToString());
        Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, TextUtils.join(":", list));
        Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1);
    }

    /** The app a button opens, by its scancode (`getevent -l` while pressing it); null for any other key. */
    private static String app(int scanCode) {
        switch (scanCode) {
            case 468: return "com.amazon.amazonvideo.livingroom";          // Prime Video
            case 469: return "com.google.android.youtube.tv";              // YouTube
            case 418: return "com.google.android.youtube.tvmusic";         // Disney+ button: YouTube Music
            case 419: return "com.starsharetvbox.starsharetvboxapp";       // Tubi button: StarShare
            case 421: return "com.spotify.tv.android";                     // Peacock button: Spotify
            default: return null;
        }
    }

    /** Held for this long, the Peacock button opens Ask AI, already listening. */
    private static final int ASK_KEY = 421;
    private static final long HOLD_MS = 600;
    private final Handler hold = new Handler(android.os.Looper.getMainLooper());
    private boolean askOpened;
    private final Runnable ask = () -> {
        askOpened = true;
        try {
            startActivity(new Intent("com.askai.tv.LISTEN").setClassName("com.askai.tv", "com.askai.tv.MainActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (ActivityNotFoundException | SecurityException notInstalled) {
            askOpened = false;   // without Ask AI the button keeps its normal use
        }
    };

    @Override
    protected void onServiceConnected() {
        running = this;
    }

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        if (!BuildConfig.REMOTE_BUTTONS) return false;
        String pkg = app(event.getScanCode());
        boolean input = event.getKeyCode() == KeyEvent.KEYCODE_TV || event.getKeyCode() == KeyEvent.KEYCODE_TV_INPUT;
        if (pkg == null && !input) return false;
        if (event.getScanCode() == ASK_KEY) {
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                askOpened = false;
                hold.removeCallbacks(ask);
                hold.postDelayed(ask, HOLD_MS);
            } else if (event.getAction() == KeyEvent.ACTION_UP) {
                hold.removeCallbacks(ask);
                if (askOpened) return true;
            }
        }
        if (event.getAction() != KeyEvent.ACTION_UP || event.isCanceled()) return true;
        Intent open = pkg == null ? new Intent("com.android.tv.action.VIEW_INPUTS") : launcher(pkg);
        if (open == null) return true;
        try {
            startActivity(open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            // The app is off or was removed: the button does nothing.
        }
        return true;
    }

    private Intent launcher(String pkg) {
        PackageManager pm = getPackageManager();
        Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
        return i != null ? i : pm.getLaunchIntentForPackage(pkg);
    }

    @Override
    public boolean onUnbind(Intent intent) {
        hold.removeCallbacks(ask);
        if (running == this) running = null;
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        if (running == this) running = null;
        super.onDestroy();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) { }

    @Override
    public void onInterrupt() { }
}
