package com.gathin.nowplaying;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.widget.Toast;

/** The Now Playing tile: back to the app that is playing, at its player when the app offers one. */
public class OpenActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            MediaSessionManager msm = getSystemService(MediaSessionManager.class);
            for (MediaController c : msm.getActiveSessions(new ComponentName(this, Listener.class))) {
                PlaybackState s = c.getPlaybackState();
                if (s == null || s.getState() != PlaybackState.STATE_PLAYING) continue;
                PendingIntent player = c.getSessionActivity();
                if (player != null) {
                    player.send();
                } else {
                    open(c.getPackageName());
                }
                finish();
                return;
            }
        } catch (SecurityException | PendingIntent.CanceledException e) {
            // No notification access yet, or the player went away: fall through to the message.
        }
        Toast.makeText(this, "Nothing is playing", Toast.LENGTH_SHORT).show();
        finish();
    }

    private void open(String pkg) {
        PackageManager pm = getPackageManager();
        Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
        if (i == null) i = pm.getLaunchIntentForPackage(pkg);
        if (i != null) startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }
}
