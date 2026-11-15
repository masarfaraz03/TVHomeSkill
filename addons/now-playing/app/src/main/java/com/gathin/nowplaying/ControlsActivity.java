package com.gathin.nowplaying;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The small menu Home's ♪ pill opens, top right over Home: the song, then Previous, Play/Pause, Next and Open
 * player. Back closes it. It acts on the session that is playing, or the last one that was.
 */
public class ControlsActivity extends Activity {
    private MediaController controller;
    private TextView song, playPause;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        controller = pick();

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(22), dp(16), dp(22), dp(18));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xF0141A22);
        bg.setCornerRadius(dp(20));
        bg.setStroke(dp(1), 0x33FFFFFF);
        panel.setBackground(bg);

        TextView app = text(12, 0xB3FFFFFF);
        app.setAllCaps(true);
        app.setLetterSpacing(0.16f);
        song = text(18, 0xFFFFFFFF);
        song.setTextDirection(View.TEXT_DIRECTION_LTR);
        panel.addView(app);
        panel.addView(song);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(14), 0, 0);
        TextView prev = button("⏮  Prev", v -> transport(t -> t.skipToPrevious()));
        playPause = button("", v -> togglePlay());
        TextView next = button("Next  ⏭", v -> transport(t -> t.skipToNext()));
        TextView open = button("Open", v -> openPlayer());
        row.addView(prev);
        row.addView(playPause);
        row.addView(next);
        row.addView(open);
        panel.addView(row);
        setContentView(panel);

        Window w = getWindow();
        w.setBackgroundDrawableResource(android.R.color.transparent);
        // The dialog theme caps the width below the four buttons; size the window to its content instead.
        w.setLayout(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT);
        w.setGravity(Gravity.TOP | Gravity.END);
        WindowManager.LayoutParams lp = w.getAttributes();
        lp.x = dp(48);
        lp.y = dp(90);
        lp.dimAmount = 0.35f;
        w.setAttributes(lp);
        w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);

        if (controller == null) {
            app.setText("Now Playing");
            song.setText("Nothing is playing");
        } else {
            app.setText(label(controller.getPackageName()));
            controller.registerCallback(new MediaController.Callback() {
                @Override public void onPlaybackStateChanged(PlaybackState state) { refresh(); }
                @Override public void onMetadataChanged(MediaMetadata metadata) { refresh(); }
            });
        }
        refresh();
        playPause.requestFocus();
    }

    /** The playing session, else the first one that has a player (paused music). */
    private MediaController pick() {
        try {
            MediaSessionManager msm = getSystemService(MediaSessionManager.class);
            MediaController first = null;
            for (MediaController c : msm.getActiveSessions(new ComponentName(this, Listener.class))) {
                PlaybackState s = c.getPlaybackState();
                if (s != null && s.getState() == PlaybackState.STATE_PLAYING) return c;
                if (first == null) first = c;
            }
            return first;
        } catch (SecurityException noAccess) {
            return null;
        }
    }

    private void refresh() {
        if (controller == null) {
            playPause.setText("▶  Play");
            return;
        }
        MediaMetadata m = controller.getMetadata();
        CharSequence title = m == null ? null : m.getText(MediaMetadata.METADATA_KEY_TITLE);
        CharSequence artist = m == null ? null : m.getText(MediaMetadata.METADATA_KEY_ARTIST);
        String line = title == null ? "" : "⁨" + title + "⁩";
        if (artist != null && artist.length() > 0) line += " · ⁨" + artist + "⁩";
        song.setText(line.isEmpty() ? "Unknown track" : line);
        PlaybackState s = controller.getPlaybackState();
        boolean playing = s != null && s.getState() == PlaybackState.STATE_PLAYING;
        playPause.setText(playing ? "⏸  Pause" : "▶  Play");
    }

    private void togglePlay() {
        if (controller == null) return;
        PlaybackState s = controller.getPlaybackState();
        if (s != null && s.getState() == PlaybackState.STATE_PLAYING) controller.getTransportControls().pause();
        else controller.getTransportControls().play();
    }

    private interface Action {
        void run(MediaController.TransportControls t);
    }

    private void transport(Action a) {
        if (controller != null) a.run(controller.getTransportControls());
    }

    private void openPlayer() {
        if (controller != null) {
            try {
                PendingIntent player = controller.getSessionActivity();
                if (player != null) {
                    player.send();
                    finish();
                    return;
                }
            } catch (PendingIntent.CanceledException ignored) {
            }
            PackageManager pm = getPackageManager();
            Intent i = pm.getLeanbackLaunchIntentForPackage(controller.getPackageName());
            if (i == null) i = pm.getLaunchIntentForPackage(controller.getPackageName());
            if (i != null) startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }
        finish();
    }

    private TextView button(String label, View.OnClickListener click) {
        TextView b = text(16, 0xFFFFFFFF);
        b.setText(label);
        b.setFocusable(true);
        b.setClickable(true);
        b.setPadding(dp(16), dp(10), dp(16), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMarginEnd(dp(10));
        b.setLayoutParams(lp);
        b.setBackground(pill(false));
        b.setOnFocusChangeListener((v, focused) -> {
            v.setBackground(pill(focused));
            ((TextView) v).setTextColor(focused ? 0xFF111111 : 0xFFFFFFFF);
        });
        b.setOnClickListener(click);
        return b;
    }

    private GradientDrawable pill(boolean focused) {
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(22));
        d.setColor(focused ? 0xFFFFFFFF : 0x26FFFFFF);
        return d;
    }

    private TextView text(int sp, int color) {
        TextView t = new TextView(this);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setSingleLine(true);
        return t;
    }

    private String label(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return pkg;
        }
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
