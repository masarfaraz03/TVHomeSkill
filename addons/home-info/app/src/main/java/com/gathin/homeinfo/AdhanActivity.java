package com.gathin.homeinfo;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The panel while the adhan plays: the prayer's name, a guide that follows the voice (AdhanGuide) and a Stop button. Back hides the panel; the adhan plays on. */
public class AdhanActivity extends Activity {
    static final String CLOSE = "com.gathin.homeinfo.ADHAN_DONE";

    private final BroadcastReceiver done = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { finish(); }
    };

    /** The panel on screen, if any (main thread only). */
    private static AdhanActivity shown;
    private boolean covering;

    /** Hides the app behind the panel completely, so it is stopped and not just paused. False when no panel is up. */
    static boolean cover() {
        if (shown == null) return false;
        shown.coverBehind();
        return true;
    }

    private void coverBehind() {
        if (covering || android.os.Build.VERSION.SDK_INT < 30) return;
        covering = setTranslucent(false);
        android.util.Log.e(Fetch.TAG, "adhan panel covers the app behind: " + covering);
    }

    @Override
    protected void onStart() {
        super.onStart();
        shown = this;
        if (getIntent().getBooleanExtra("cover", false)) coverBehind();
    }

    @Override
    protected void onStop() {
        if (shown == this) shown = null;
        super.onStop();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        float d = getResources().getDisplayMetrics().density;
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = Math.round(28 * d);
        panel.setPadding(pad, Math.round(22 * d), pad, Math.round(22 * d));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF20B1A14);
        bg.setCornerRadius(24 * d);
        bg.setStroke(Math.round(1 * d), 0x66E9C46A);
        panel.setBackground(bg);

        TextView kicker = text("ADHAN", 12, 0xFFE9C46A);
        kicker.setLetterSpacing(0.25f);
        TextView name = text(getIntent().getStringExtra("prayer") + " · " + getString(R.string.prayer_label), 26, 0xFFFFFFFF);
        TextView arabic = text("اللّٰهُ أَكْبَرُ", 30, 0xFFE9C46A);
        TextView stop = text("Stop", 16, 0xFF0B1020);
        stop.setPadding(Math.round(26 * d), Math.round(10 * d), Math.round(26 * d), Math.round(10 * d));
        GradientDrawable sb = new GradientDrawable();
        sb.setColor(0xFFF5F7FA);
        sb.setCornerRadius(22 * d);
        stop.setBackground(sb);
        stop.setFocusable(true);
        stop.setOnClickListener(v -> stopAdhan());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = Math.round(16 * d);
        // The guide follows the bundled recording; without one for it, the small panel stays as it was.
        AdhanGuide guide = AdhanGuide.create(this, getIntent().getStringExtra("recording"));
        int percent = Math.max(50, Math.min(90, getResources().getInteger(R.integer.adhan_panel_percent)));
        if (guide != null) {
            // A pop-up over the app on screen, sized by adhan_panel_percent. The guide fills it; the title and Stop lie
            // on its empty top left, clear of the caller's column.
            float k = percent / 100f * 960 / AdhanGuide.WIDTH;
            panel.setPadding(0, 0, 0, 0);
            bg.setColor(0xFF0B1A14);
            LinearLayout head = new LinearLayout(this);
            head.setGravity(Gravity.CENTER_VERTICAL);
            kicker.setText("ADHAN · " + getIntent().getStringExtra("prayer") + " · " + getString(R.string.prayer_label));
            kicker.setGravity(Gravity.START);
            kicker.setLetterSpacing(0.12f);
            stop.setPadding(Math.round(20 * d), Math.round(5 * d), Math.round(20 * d), Math.round(5 * d));
            head.addView(kicker, new LinearLayout.LayoutParams(0, -2, 1));
            head.addView(stop);
            FrameLayout all = new FrameLayout(this);
            all.addView(guide, new FrameLayout.LayoutParams(-1, -1));
            FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(-1, -2);
            hlp.setMargins(Math.round(22 * d * k), Math.round(10 * d * k), Math.round((AdhanGuide.COLUMN + 18) * d * k), 0);
            all.addView(head, hlp);
            panel.addView(all, new LinearLayout.LayoutParams(-1, -1));
        } else {
            panel.addView(kicker);
            panel.addView(arabic);
            panel.addView(name);
            panel.addView(stop, lp);
        }
        setContentView(panel);

        Window w = getWindow();
        w.setBackgroundDrawableResource(android.R.color.transparent);
        android.util.DisplayMetrics screen = new android.util.DisplayMetrics();
        getWindowManager().getDefaultDisplay().getRealMetrics(screen);
        if (guide == null) w.setLayout(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT);
        else w.setLayout(screen.widthPixels * percent / 100, screen.heightPixels * percent / 100);
        w.setGravity(guide == null ? Gravity.TOP | Gravity.CENTER_HORIZONTAL : Gravity.CENTER);
        if (guide == null) w.getAttributes().y = Math.round(60 * d);
        if (guide != null) w.setDimAmount(0.3f);   // the app behind stays easy to see
        w.addFlags(WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED);
        if (android.os.Build.VERSION.SDK_INT >= 33) {   // required there; the TV is older
            registerReceiver(done, new IntentFilter(CLOSE), RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(done, new IntentFilter(CLOSE));
        }
        stop.requestFocus();
    }

    /**
     * Back only closes the panel; the adhan plays on to the end, and the Stop button is the one way to cut it short.
     * A test started from Home is the exception: Back ends it too.
     */
    @Override
    public void onBackPressed() {
        if (getIntent().getBooleanExtra("test", false)) {
            stopAdhan();
            return;
        }
        // The covered app would sound again as soon as it is back on screen: go to Home instead.
        if (covering) startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        finish();
    }

    private void stopAdhan() {
        startService(new Intent(this, AdhanService.class).setAction(AdhanService.STOP));
        finish();
    }

    @Override
    protected void onDestroy() {
        unregisterReceiver(done);
        super.onDestroy();
    }

    private TextView text(String s, int sp, int colour) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(colour);
        t.setGravity(Gravity.CENTER);
        return t;
    }
}
