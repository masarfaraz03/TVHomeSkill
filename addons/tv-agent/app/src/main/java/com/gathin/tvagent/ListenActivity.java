package com.gathin.tvagent;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Toast;

/** Starts a voice session from the Home tile or a held remote button, then closes before drawing anything. */
public class ListenActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        AgentService service = AgentService.instance;
        if (service == null) {
            Toast.makeText(this, "Turn on TV Agent in Settings > Accessibility", Toast.LENGTH_LONG).show();
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } else if (service.isRunning()) {
            service.stop();
        } else {
            service.startSession();
        }
        finish();
    }
}
