package com.askai.tv;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.TextView;

import java.util.ArrayDeque;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Presses one button in the app behind Ask AI, by its name, when the person asks for it. Off until the person switches
 * it on in the TV's Accessibility settings. It never sends what is on the screen anywhere and no AI chooses the button:
 * the name comes from the person's own words. Each press is announced on screen first, and Back stops it.
 */
public class Press extends AccessibilityService {
    /** Anything that may cost money, or can't be undone: only after OK on the remote. This check is code, not AI. */
    private static final Pattern CAREFUL = Pattern.compile("(?i).*(\\b(buy|rent|pay|purchase|order|subscribe|subscription|upgrade|trial|join|checkout|check out|delete|remove|clear|erase|reset|uninstall|sign ?out|log ?out|sign ?up|send|post|share|publish|submit|confirm|agree|accept|allow|donate|cancel|continue|book|yes|ok)\\b|[$₹€£]\\s?\\d).*");
    /** A screen that takes a password or payment is left to the person altogether. */
    private static final Pattern PRIVATE = Pattern.compile("(?i).*\\b(password|passcode|pin code|card number|cvv|security code|payment method|billing)\\b.*");
    private static Press on;

    private final Handler main = new Handler(Looper.getMainLooper());
    private TextView sign;
    private AccessibilityNodeInfo target;
    private Runnable go;
    private boolean asking;

    static boolean ready() { return on != null; }

    /** Called when Ask AI has stepped back, so the app the person was in is in front. */
    static void later(String name) {
        Press p = on;
        if (p != null) p.main.postDelayed(() -> p.press(name), 1200);
    }

    @Override protected void onServiceConnected() { on = this; keys(false); }
    @Override public boolean onUnbind(android.content.Intent i) { stop(); on = null; return false; }
    @Override public void onAccessibilityEvent(AccessibilityEvent e) { }
    @Override public void onInterrupt() { stop(); }

    /** Sees the remote's buttons only while its sign is up. */
    private void keys(boolean see) {
        AccessibilityServiceInfo i = getServiceInfo();
        if (i == null) return;
        i.flags = see ? i.flags | AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS : i.flags & ~AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
        setServiceInfo(i);
    }

    private void press(String name) {
        stop();
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null || getPackageName().contentEquals(String.valueOf(root.getPackageName()))) { say("I can't see that app's buttons."); return; }
        String where = String.valueOf(root.getPackageName());
        if (where.matches("com\\.android\\.(packageinstaller|permissioncontroller|settings|tv\\.settings|vending)|com\\.google\\.android\\.(packageinstaller|permissioncontroller)|.*(purchase|billing).*")) {
            say("I leave this screen to you.");
            return;
        }
        String want = plain(name);
        AccessibilityNodeInfo best = null;
        int score = 0, seen = 0;
        boolean risky = CAREFUL.matcher(name).matches();
        ArrayDeque<AccessibilityNodeInfo> all = new ArrayDeque<>();
        all.add(root);
        while (!all.isEmpty() && seen++ < 3000) {
            AccessibilityNodeInfo n = all.poll();
            if (n.isPassword()) { say("I leave password screens to you."); return; }
            for (int i = 0; i < n.getChildCount(); i++) if (n.getChild(i) != null) all.add(n.getChild(i));
            if (!n.isVisibleToUser()) continue;
            for (CharSequence t : new CharSequence[] {n.getText(), n.getContentDescription()}) {
                if (t == null || t.length() == 0) continue;
                if (PRIVATE.matcher(t).matches()) { say("I leave password and payment screens to you."); return; }
                String s = plain(t.toString());
                int k = s.equals(want) ? 3 : t.length() < 60 && s.startsWith(want) ? 2 : t.length() < 60 && want.length() > 3 && s.contains(want) ? 1 : 0;
                AccessibilityNodeInfo c = n;
                while (k > 0 && c != null && !c.isClickable()) c = c.getParent();
                if (k > score && c != null) { score = k; best = c; }
            }
        }
        if (best == null) { say("I can't find \"" + name + "\" here. Some apps don't tell the TV what their buttons are."); return; }
        String label = label(best);
        risky |= CAREFUL.matcher(label).matches();
        target = best;
        asking = risky;
        String shown = label.isEmpty() ? name : label.length() > 60 ? label.substring(0, 60) + "…" : label;
        show(risky ? "Ask AI wants to press \"" + shown + "\"\nThis may cost money or be hard to undo. OK: press it     Back: stop" : "Ask AI is pressing \"" + shown + "\"     Back: stop");
        keys(true);
        if (risky) main.postDelayed(this::stop, 20000);
        else main.postDelayed(go = this::act, 1500);
    }

    /** All the words on the button, so that "Continue · $3.99" is not taken for "Continue". */
    private static String label(AccessibilityNodeInfo top) {
        StringBuilder s = new StringBuilder();
        ArrayDeque<AccessibilityNodeInfo> all = new ArrayDeque<>();
        all.add(top);
        for (int seen = 0; !all.isEmpty() && seen < 60; seen++) {
            AccessibilityNodeInfo n = all.poll();
            CharSequence t = n.getText() != null ? n.getText() : n.getContentDescription();
            if (t != null && t.length() > 0) s.append(s.length() == 0 ? "" : " · ").append(t);
            for (int i = 0; i < n.getChildCount(); i++) if (n.getChild(i) != null) all.add(n.getChild(i));
        }
        return s.toString();
    }

    private void act() {
        AccessibilityNodeInfo t = target;
        String was = t == null ? "" : label(t);
        stop();
        if (t == null) return;
        Rect r = new Rect();
        // The screen may have changed since: the button must still be there and say the same.
        if (!t.refresh() || !t.isVisibleToUser() || !label(t).equals(was)) { say("The screen changed, so I didn't press it."); return; }
        t.getBoundsInScreen(r);
        if (r.isEmpty() || !t.performAction(AccessibilityNodeInfo.ACTION_CLICK)) say("The app didn't accept that press.");
    }

    @Override
    protected boolean onKeyEvent(KeyEvent e) {
        if (sign == null || target == null) return false;
        int k = e.getKeyCode();
        if (k == KeyEvent.KEYCODE_BACK) {
            if (e.getAction() == KeyEvent.ACTION_UP) stop();
            return true;
        }
        if (k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER) {
            if (asking && e.getAction() == KeyEvent.ACTION_UP) act();
            return true;
        }
        return false;
    }

    private void stop() {
        main.removeCallbacksAndMessages(null);
        go = null;
        target = null;
        asking = false;
        keys(false);
        if (sign != null) getSystemService(WindowManager.class).removeView(sign);
        sign = null;
    }

    private void say(String words) {
        stop();
        show(words);
        main.postDelayed(this::stop, 4000);
    }

    private void show(String words) {
        float d = getResources().getDisplayMetrics().density;
        sign = new TextView(this);
        sign.setText(words);
        sign.setTextSize(18);
        sign.setTextColor(0xFF1B1C22);
        sign.setGravity(Gravity.CENTER);
        sign.setPadding((int) (26 * d), (int) (12 * d), (int) (26 * d), (int) (12 * d));
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xFFEAB65C);
        g.setCornerRadius(24 * d);
        sign.setBackground(g);
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(-2, -2, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        p.y = (int) (28 * d);
        getSystemService(WindowManager.class).addView(sign, p);
    }

    private static String plain(String s) { return s.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", ""); }
}
