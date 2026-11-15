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
import android.widget.LinearLayout;
import android.widget.TextView;

/** A small panel while the adhan plays: the prayer's name and a Stop button. Back hides the panel; the adhan plays on. */
public class AdhanActivity extends Activity {
    static final String CLOSE = "com.gathin.homeinfo.ADHAN_DONE";

    private final BroadcastReceiver done = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { finish(); }
    };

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
        panel.addView(kicker);
        panel.addView(arabic);
        panel.addView(name);
        panel.addView(stop, lp);
        setContentView(panel);

        Window w = getWindow();
        w.setBackgroundDrawableResource(android.R.color.transparent);
        w.setLayout(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT);
        w.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        w.getAttributes().y = Math.round(60 * d);
        w.addFlags(WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED);
        registerReceiver(done, new IntentFilter(CLOSE));
        stop.requestFocus();
    }

    /** Back only closes the panel; the adhan plays on to the end. The Stop button is the one way to cut it short. */
    @Override
    public void onBackPressed() {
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
