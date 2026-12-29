package com.gathin.homeplus;

import android.app.ActivityManager;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.SystemClock;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Closes apps nobody is using: only the {@link #KEEP} most recently opened stay, and any of those left for
 * {@link #IDLE_MS} closes too. Runs when Home opens and every {@link #EVERY_MS} while the TV is awake, so going
 * straight from one app to another counts as well.
 *
 * Android ends only processes that are in the background, so the app on screen, and music with a playback service,
 * are never cut off. Never closed: this TV's own add-ons (the adhan is one), the sleep timer, the Play Store (it may
 * be updating apps) and system apps such as Settings and Live TV; they do not use up a place either.
 */
public class AppCloser extends BroadcastReceiver {
    static final int KEEP = 4;
    static final long IDLE_MS = 15 * 60_000L;
    private static final long EVERY_MS = 2 * 60_000L;
    private static final long LOOK_BACK_MS = 24 * 3_600_000L;
    private static final int FIRST_APP_UID = 10_000;
    private static final Uri NOW = Uri.parse("content://com.gathin.nowplaying/now");

    @Override
    public void onReceive(Context context, Intent intent) {
        Context app = context.getApplicationContext();
        PendingResult pending = goAsync();
        new Thread(() -> {
            try {
                run(app);
            } finally {
                pending.finish();
            }
        }, "app-closer").start();
    }

    /** One pass now, on a background thread, and the next one booked. */
    static void run(Context c) {
        schedule(c);
        try {
            close(c);
        } catch (RuntimeException e) {
            Log.e("AppCloser", "pass failed", e);
        }
    }

    /** Not a wake-up alarm: with the TV in standby it waits until the TV is on again. */
    private static void schedule(Context c) {
        PendingIntent next = PendingIntent.getBroadcast(c, 0, new Intent(c, AppCloser.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        c.getSystemService(AlarmManager.class).setWindow(AlarmManager.ELAPSED_REALTIME,
                SystemClock.elapsedRealtime() + EVERY_MS, 20_000L, next);
    }

    private static synchronized void close(Context c) {
        Set<String> apps = closable(c);
        long now = System.currentTimeMillis();
        SharedPreferences prefs = c.getSharedPreferences("app_closer", Context.MODE_PRIVATE);
        String playing = playing(c);
        if (playing != null) prefs.edit().putLong("played:" + playing, now).apply();

        Map<String, Long> opened = new HashMap<>();
        Map<String, Long> left = new HashMap<>();
        String current = null;   // the app on screen, also while the screensaver or a system panel covers it
        UsageEvents events = c.getSystemService(UsageStatsManager.class).queryEvents(now - LOOK_BACK_MS, now);
        if (events == null) return;
        boolean any = false;
        UsageEvents.Event e = new UsageEvents.Event();
        while (events.getNextEvent(e)) {
            any = true;
            String pkg = e.getPackageName();
            int type = e.getEventType();
            if (type == UsageEvents.Event.ACTIVITY_RESUMED) {
                if (apps.contains(pkg)) {
                    opened.put(pkg, e.getTimeStamp());
                    current = pkg;
                } else if (pkg.equals(c.getPackageName())) {
                    current = null;
                }
            } else if (type == UsageEvents.Event.ACTIVITY_PAUSED && apps.contains(pkg)) {
                left.put(pkg, e.getTimeStamp());
            }
        }
        if (!any) return;   // no usage access: close nothing rather than guess

        List<String> recent = new ArrayList<>(opened.keySet());
        recent.sort((x, y) -> Long.compare(opened.get(y), opened.get(x)));
        Set<String> keep = new HashSet<>();
        for (int i = 0; i < Math.min(KEEP, recent.size()); i++) {
            String pkg = recent.get(i);
            long used = Math.max(opened.get(pkg), left.getOrDefault(pkg, 0L));
            used = Math.max(used, prefs.getLong("played:" + pkg, 0));
            if (now - used < IDLE_MS) keep.add(pkg);
        }
        if (current != null) keep.add(current);
        if (playing != null) keep.add(playing);

        ActivityManager am = c.getSystemService(ActivityManager.class);
        StringBuilder list = new StringBuilder();
        for (String pkg : apps) {
            if (keep.contains(pkg)) continue;
            am.killBackgroundProcesses(pkg);   // enough on stock Android 11
            list.append(pkg).append('\n');
        }
        hand(c, list.toString());
    }

    /** This TV ignores killBackgroundProcesses for other apps, so app-closer.sh, run by adb's shell, reads this list. */
    private static void hand(Context c, String list) {
        File dir = c.getExternalFilesDir(null);
        if (dir == null) return;
        File part = new File(dir, "close.part");
        try {
            Files.write(part.toPath(), list.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            Log.e("AppCloser", "list not written", e);
            return;
        }
        if (!part.renameTo(new File(dir, "close.txt"))) Log.e("AppCloser", "list not replaced");
    }

    private static Set<String> closable(Context c) {
        Set<String> out = new HashSet<>();
        PackageManager pm = c.getPackageManager();
        for (String cat : new String[] {Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            for (ResolveInfo r : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(cat), 0)) {
                String pkg = r.activityInfo.packageName;
                if (r.activityInfo.applicationInfo.uid < FIRST_APP_UID) continue;
                if (pkg.startsWith("com.gathin.") || pkg.equals("com.android.vending")
                        || pkg.equals("io.github.luyzfernando08.sleeptimer")) continue;
                out.add(pkg);
            }
        }
        return out;
    }

    /** The app playing right now, on screen or behind it, as the Now Playing add-on sees it; null when none. */
    private static String playing(Context c) {
        try (Cursor q = c.getContentResolver().query(NOW, null, null, null, null)) {
            if (q == null || !q.moveToFirst()) return null;
            return q.getInt(q.getColumnIndexOrThrow("playing")) == 1
                    ? q.getString(q.getColumnIndexOrThrow("pkg")) : null;
        } catch (RuntimeException noAddon) {
            return null;
        }
    }
}
