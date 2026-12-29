package com.gathin.homeinfo;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Where the prayer times are for. A location saved on the TV (LocationActivity) comes first; then prayer.source from
 * local.properties, for a household that builds its own copy; then theme_settings.xml, which says "ask".
 */
final class Place {
    static final String ASK = "ask", ALADHAN = "aladhan", IACC = "iacc";

    private Place() {
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences("place", Context.MODE_PRIVATE);
    }

    static boolean saved(Context ctx) {
        return !prefs(ctx).getString("city", "").isEmpty();
    }

    /** What this build uses when nothing was saved on the TV. */
    static String builtIn(Context ctx) {
        return BuildConfig.PRAYER_SOURCE.isEmpty() ? ctx.getString(R.string.prayer_source) : BuildConfig.PRAYER_SOURCE;
    }

    static String source(Context ctx) {
        return saved(ctx) ? ALADHAN : builtIn(ctx);
    }

    /** Nobody has said where this TV is yet: no times, no adhan. */
    static boolean needed(Context ctx) {
        return ASK.equals(source(ctx));
    }

    static String city(Context ctx) {
        return saved(ctx) ? prefs(ctx).getString("city", "") : ctx.getString(R.string.prayer_city);
    }

    static String country(Context ctx) {
        return saved(ctx) ? prefs(ctx).getString("country", "") : ctx.getString(R.string.prayer_country);
    }

    static int method(Context ctx) {
        return prefs(ctx).getInt("method", ctx.getResources().getInteger(R.integer.prayer_method));
    }

    static int school(Context ctx) {
        return prefs(ctx).getInt("school", ctx.getResources().getInteger(R.integer.prayer_school));
    }

    /** Shown on Home, the screensaver and the adhan panel. */
    static String label(Context ctx) {
        if (saved(ctx)) return city(ctx);
        if (needed(ctx)) return "Set your location";
        if (IACC.equals(source(ctx))) return "IACC Plano";
        return city(ctx);
    }

    static void save(Context ctx, String city, String country, int method, int school) {
        prefs(ctx).edit().putString("city", city).putString("country", country)
                .putInt("method", method).putInt("school", school).apply();
        Prayers.reset(ctx);
    }

    /** Back to what this build uses. */
    static void clear(Context ctx) {
        prefs(ctx).edit().clear().apply();
        Prayers.reset(ctx);
    }
}
