package com.gathin.homeplus;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * What may be changed on Home by asking Ask AI: which sections show and in what order, which apps are in the Apps row
 * and which come first, and when the clock appears. Only values from these lists are taken, never code or text to show.
 * Only an app signed with our key can call it (the permission in the manifest), and only Ask AI is answered.
 */
public class HomeOptions extends ContentProvider {
    /** Everything about the market: ticker, stocks, Webull, the greeting's stocks line. Off since 26 December 2026; true brings it all back. */
    static final boolean MARKET = false;
    private static final List<String> MARKET_SECTIONS = Arrays.asList("markets", "indian_stocks", "us_stocks");
    static final List<String> SECTIONS = MARKET
            ? Arrays.asList("prayers", "markets", "indian_stocks", "us_stocks", "cricket", "suggestions", "apps", "player")
            : Arrays.asList("prayers", "cricket", "suggestions", "apps", "player");
    static final String PREFS = "options", NOW = "now", BEFORE = "before";

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    static JSONObject read(Context c) {
        try {
            return new JSONObject(prefs(c).getString(NOW, "{}"));
        } catch (Exception broken) {
            return new JSONObject();
        }
    }

    static List<String> list(JSONObject o, String key) {
        List<String> out = new ArrayList<>();
        JSONArray a = o.optJSONArray(key);
        for (int i = 0; a != null && i < a.length(); i++) out.add(a.optString(i));
        return out;
    }

    /** The sections in the order wanted; any the saved order lacks keep their usual place at the end. */
    static List<String> order(JSONObject o) {
        List<String> out = new ArrayList<>();
        for (String s : list(o, "order")) if (SECTIONS.contains(s) && !out.contains(s)) out.add(s);
        for (String s : SECTIONS) if (!out.contains(s)) out.add(s);
        return out;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        Bundle out = new Bundle();
        try {
            if (!"com.askai.tv".equals(getCallingPackage())) throw new SecurityException("not Ask AI");
            if (!MARKET && arg != null) for (String a : arg.split(",")) if (MARKET_SECTIONS.contains(a)) {
                throw new IllegalArgumentException("Everything about the market is switched off on Home. Ask Claude to bring it back.");
            }
            JSONObject o = read(getContext());
            String was = o.toString();
            switch (method) {
                case "get": break;
                case "hide": case "show": {
                    if (!SECTIONS.contains(arg) || arg.equals("apps")) throw new IllegalArgumentException("That part of Home can't be hidden.");
                    set(o, "hidden", arg, method.equals("hide"), false);
                    break;
                }
                case "hide_app": case "show_app": set(o, "hidden_apps", pkg(arg), method.equals("hide_app"), false); break;
                case "first_app": set(o, "first_apps", pkg(arg), true, true); set(o, "hidden_apps", arg, false, false); break;
                case "top": case "bottom": case "up": case "down": {
                    if (!SECTIONS.contains(arg)) throw new IllegalArgumentException("I don't know that part of Home.");
                    List<String> l = order(o);
                    int at = l.indexOf(arg);
                    l.remove(at);
                    l.add(method.equals("top") ? 0 : method.equals("bottom") ? l.size() : Math.max(0, Math.min(l.size(), at + (method.equals("up") ? -1 : 1))), arg);
                    o.put("order", new JSONArray(l));
                    break;
                }
                case "above": case "below": {   // "cricket,markets"
                    String[] two = arg.split(",");
                    if (two.length != 2 || two[0].equals(two[1]) || !SECTIONS.contains(two[0]) || !SECTIONS.contains(two[1])) throw new IllegalArgumentException("I don't know that part of Home.");
                    List<String> l = order(o);
                    l.remove(two[0]);
                    l.add(l.indexOf(two[1]) + (method.equals("below") ? 1 : 0), two[0]);
                    o.put("order", new JSONArray(l));
                    break;
                }
                case "clock": {
                    int m = Integer.parseInt(arg);
                    if (m < 1 || m > 120) throw new IllegalArgumentException("The clock can appear after 1 to 120 minutes.");
                    o.put("clock", m);
                    break;
                }
                case "undo": {
                    String before = prefs(getContext()).getString(BEFORE, null);
                    if (before == null) throw new IllegalArgumentException("There is nothing to undo.");
                    prefs(getContext()).edit().putString(NOW, before).remove(BEFORE).apply();
                    out.putBoolean("ok", true);
                    return out;
                }
                default: throw new IllegalArgumentException("I can't change that yet.");
            }
            if (!o.toString().equals(was)) prefs(getContext()).edit().putString(BEFORE, was).putString(NOW, o.toString()).apply();
            out.putBoolean("ok", true);
            out.putString("state", o.toString());
        } catch (Exception e) {
            out.putBoolean("ok", false);
            out.putString("why", e.getMessage());
        }
        return out;
    }

    private String pkg(String p) throws Exception {
        getContext().getPackageManager().getApplicationInfo(p, 0);   // must be an installed app
        return p;
    }

    private static void set(JSONObject o, String key, String value, boolean on, boolean front) throws Exception {
        List<String> l = list(o, key);
        l.remove(value);
        if (on) l.add(front ? 0 : l.size(), value);
        o.put(key, new JSONArray(l));
    }

    @Override public boolean onCreate() { return true; }
    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
    @Override public String getType(Uri u) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
