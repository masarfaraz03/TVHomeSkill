package com.gathin.tvagent;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/**
 * Stores the Claude API key (and optionally the model) sent by set-key.sh over ADB. The manifest lets only a
 * sender holding WRITE_SECURE_SETTINGS reach it, which the adb shell has and ordinary apps cannot get.
 */
public class KeyReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        android.content.SharedPreferences.Editor e = context.getSharedPreferences(Agent.PREFS, Context.MODE_PRIVATE).edit();
        String key = intent.getStringExtra("key");
        if (key != null) e.putString("api_key", key.trim());
        String model = intent.getStringExtra("model");
        if (model != null) e.putString("model", model.trim());
        e.apply();
        Log.i(AgentService.TAG, "settings updated" + (key != null ? " (key)" : "") + (model != null ? " (model " + model + ")" : ""));
        setResultCode(key != null && !key.trim().isEmpty() ? 1 : 0);
    }
}
