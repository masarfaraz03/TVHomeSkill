package com.gathin.tvagent;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Everyday commands handled on the TV with no API key and no network call: open an app, search YouTube, YouTube
 * Music or Spotify, select something on screen by its name or position, scroll, back, home, volume and standby.
 * Anything else returns null, and the session offers Claude instead.
 */
final class LocalCommands {
    /** What the user may call an app, mapped to the words in its label (lower case). */
    private static final Map<String, String> ALIASES = new LinkedHashMap<>();

    static {
        ALIASES.put("quran", "glorious quran");
        ALIASES.put("koran", "glorious quran");
        ALIASES.put("prime", "prime video");
        ALIASES.put("amazon", "prime video");
        ALIASES.put("music", "youtube music");
        ALIASES.put("play store", "google play store");
        ALIASES.put("store", "google play store");
        ALIASES.put("files", "send files to tv");
        ALIASES.put("file transfer", "send files to tv");
        ALIASES.put("screen share", "screen sharing");
        ALIASES.put("screen mirroring", "screen sharing");
        ALIASES.put("mirroring", "screen sharing");
        ALIASES.put("miracast", "screen sharing");
        ALIASES.put("browser", "browser");
        ALIASES.put("usb", "usb media center");
        ALIASES.put("photos", "photos");
        ALIASES.put("star share", "starshare");
    }

    private static final String YOUTUBE = "com.google.android.youtube.tv";
    private static final String YT_MUSIC = "com.google.android.youtube.tvmusic";
    private static final String SPOTIFY = "com.spotify.tv.android";

    private static final String[] ORDINALS = {"first", "second", "third", "fourth", "fifth", "sixth", "seventh",
            "eighth", "ninth", "tenth"};

    /** One local action: the words to say, and whether the screen should be read again afterwards. */
    static final class Result {
        final String reply;

        Result(String reply) {
            this.reply = reply;
        }
    }

    private final AgentService svc;
    private final Screen screen;

    LocalCommands(AgentService svc, Screen screen) {
        this.svc = svc;
        this.screen = screen;
    }

    /** Handles the utterance on the TV, or returns null when it needs Claude. */
    Result handle(String heard) {
        String t = normalize(heard);
        if (t.isEmpty()) return null;

        // System actions.
        if (matches(t, "(turn|switch|power) (the )?(tv |television )?off|(go to )?sleep|shut ?down|standby|turn off the tv")) {
            return new Result("@sleep");
        }
        if (matches(t, "(go )?back|go back|previous screen")) {
            svc.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK);
            return new Result("Okay.");
        }
        if (matches(t, "(go )?home|home screen|go to home")) {
            svc.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME);
            return new Result("Okay.");
        }
        if (matches(t, "(volume|sound) up|(make it |turn it )?louder|increase (the )?volume|turn (the )?volume up")) {
            return new Result(svc.volume(android.media.AudioManager.ADJUST_RAISE, 3));
        }
        if (matches(t, "(volume|sound) down|(make it |turn it )?quieter|decrease (the )?volume|lower (the )?volume|turn (the )?volume down")) {
            return new Result(svc.volume(android.media.AudioManager.ADJUST_LOWER, 3));
        }
        if (matches(t, "unmute|sound on")) return new Result(svc.volume(android.media.AudioManager.ADJUST_UNMUTE, 1));
        if (matches(t, "mute|sound off|silence")) return new Result(svc.volume(android.media.AudioManager.ADJUST_MUTE, 1));
        if (matches(t, "scroll (down|forward)|(show )?more|next page|page down")) return scroll(true);
        if (matches(t, "scroll (up|backward|back)|page up|previous page")) return scroll(false);

        // Searches: "search X on youtube", "play X on spotify", "find X in youtube music".
        Matcher m = Pattern.compile("^(?:search(?: for)?|find|look for|play|put on)\\s+(.+?)\\s+(?:on|in|using)\\s+(youtube music|youtube|spotify)$").matcher(t);
        if (m.find()) return search(m.group(2), m.group(1));
        m = Pattern.compile("^(youtube music|youtube|spotify)\\s+(?:search(?: for)?|play)\\s+(.+)$").matcher(t);
        if (m.find()) return search(m.group(1), m.group(2));
        m = Pattern.compile("^(?:search(?: for)?|find|look for)\\s+(.+)$").matcher(t);
        if (m.find()) return search("youtube", m.group(1));

        // Open an app: "open netflix", "launch the quran app", or just "netflix".
        m = Pattern.compile("^(?:open|launch|start|run|go to|show me|show)\\s+(?:the\\s+)?(.+?)(?:\\s+app)?$").matcher(t);
        String appWords = m.find() ? m.group(1) : t;
        String pkg = findApp(appWords, m.matches());
        if (pkg != null) return open(pkg);

        // Select on screen: "select the second one", "click number 3", "select Al-Baqarah".
        m = Pattern.compile("^(?:select|click|choose|pick|press|open|play)\\s+(?:the\\s+|number\\s+|item\\s+)?(.+?)(?:\\s+one|\\s+item|\\s+option)?$").matcher(t);
        if (m.find()) {
            String what = m.group(1);
            int n = ordinal(what);
            Result r = n > 0 ? selectNth(n) : selectNamed(what);
            if (r != null) return r;
        }
        // "play X" with no app named and nothing on screen called X: YouTube.
        m = Pattern.compile("^play\\s+(.+)$").matcher(t);
        if (m.find()) return search("youtube", m.group(1));
        return null;
    }

    // ---- actions ----------------------------------------------------------------------------------------

    private Result open(String pkg) {
        PackageManager pm = svc.getPackageManager();
        Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
        if (i == null) i = pm.getLaunchIntentForPackage(pkg);
        if (i == null) return null;
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        svc.startActivity(i);
        return new Result("Opening " + label(pkg) + ".");
    }

    private Result search(String app, String query) {
        String q = query.trim();
        if (q.isEmpty()) return null;
        Intent i;
        String name;
        switch (app) {
            case "spotify":
                i = new Intent(Intent.ACTION_VIEW, Uri.parse("spotify:search:" + Uri.encode(q))).setPackage(SPOTIFY);
                name = "Spotify";
                break;
            case "youtube music":
                i = new Intent(Intent.ACTION_VIEW, Uri.parse("https://music.youtube.com/search?q=" + Uri.encode(q))).setPackage(YT_MUSIC);
                name = "YouTube Music";
                break;
            default:
                i = new Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(q))).setPackage(YOUTUBE);
                name = "YouTube";
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            svc.startActivity(i);
        } catch (Exception e) {
            return null;
        }
        return new Result("Searching " + name + " for " + q + ".");
    }

    private Result scroll(boolean forward) {
        svc.onMain(() -> screen.describe(svc));
        for (int i = 0; ; i++) {
            AccessibilityNodeInfo n = screen.get(i);
            if (n == null) return new Result("There's nothing to scroll here.");
            if (n.isScrollable()) {
                boolean ok = svc.onMain(() -> n.performAction(forward
                        ? AccessibilityNodeInfo.ACTION_SCROLL_FORWARD : AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD));
                return new Result(ok ? "Okay." : "I can't scroll further.");
            }
        }
    }

    /** The nth clickable item on screen, in reading order. */
    private Result selectNth(int n) {
        svc.onMain(() -> screen.describe(svc));
        int seen = 0;
        for (int i = 0; ; i++) {
            AccessibilityNodeInfo node = screen.get(i);
            if (node == null) return null;
            if (!node.isClickable()) continue;
            if (++seen == n) {
                boolean ok = svc.onMain(() -> click(node));
                return ok ? new Result("Okay.") : null;
            }
        }
    }

    /** The on-screen item whose text best matches what was said. */
    private Result selectNamed(String what) {
        String want = normalize(what);
        if (want.length() < 2) return null;
        svc.onMain(() -> screen.describe(svc));
        AccessibilityNodeInfo best = null;
        int bestScore = 0;
        for (int i = 0; ; i++) {
            AccessibilityNodeInfo node = screen.get(i);
            if (node == null) break;
            CharSequence txt = node.getText() != null ? node.getText() : node.getContentDescription();
            int s = score(want, normalize(txt == null ? "" : txt.toString()));
            if (s > bestScore) {
                bestScore = s;
                best = node;
            }
        }
        if (best == null || bestScore < 60) return null;
        AccessibilityNodeInfo target = best;
        boolean ok = svc.onMain(() -> click(target));
        return ok ? new Result("Okay.") : null;
    }

    private static boolean click(AccessibilityNodeInfo n) {
        for (AccessibilityNodeInfo c = n; c != null; c = c.getParent()) {
            if (c.isClickable() && c.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
        }
        return false;
    }

    // ---- matching ---------------------------------------------------------------------------------------

    /** The package of the installed app the words name, or null. Loose matching only after an explicit "open". */
    private String findApp(String words, boolean saidOpen) {
        String w = normalize(words);
        String alias = ALIASES.get(w);
        if (alias != null) w = alias;
        String best = null;
        int bestScore = 0;
        for (Map.Entry<String, String> e : apps().entrySet()) {
            int s = score(w, e.getKey());
            if (s > bestScore) {
                bestScore = s;
                best = e.getValue();
            }
        }
        return bestScore >= (saidOpen ? 60 : 90) ? best : null;
    }

    private Map<String, String> apps() {
        PackageManager pm = svc.getPackageManager();
        Map<String, String> apps = new LinkedHashMap<>();
        for (String cat : new String[] {Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            for (ResolveInfo r : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(cat), 0)) {
                String pkg = r.activityInfo.packageName;
                if (!pkg.equals(svc.getPackageName())) apps.putIfAbsent(normalize(r.loadLabel(pm).toString()), pkg);
            }
        }
        return apps;
    }

    private String label(String pkg) {
        try {
            PackageManager pm = svc.getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return pkg;
        }
    }

    /** 100 for the same words, 90 when one holds the other whole, else the share of words in common. */
    static int score(String said, String label) {
        if (said.isEmpty() || label.isEmpty()) return 0;
        if (said.equals(label)) return 100;
        if ((" " + label + " ").contains(" " + said + " ") || (" " + said + " ").contains(" " + label + " ")) return 90;
        List<String> a = words(said), b = words(label);
        int common = 0;
        for (String x : a) if (b.contains(x)) common++;
        return common == 0 ? 0 : 100 * common / Math.max(a.size(), b.size());
    }

    private static List<String> words(String s) {
        List<String> out = new ArrayList<>();
        for (String w : s.split(" ")) if (!w.isEmpty() && !w.equals("the") && !w.equals("app")) out.add(w);
        return out;
    }

    private static int ordinal(String s) {
        String t = s.trim();
        for (int i = 0; i < ORDINALS.length; i++) if (t.equals(ORDINALS[i])) return i + 1;
        if (t.equals("last")) return -1;
        try {
            int n = Integer.parseInt(t.replaceAll("(st|nd|rd|th)$", ""));
            return n > 0 && n < 100 ? n : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static boolean matches(String t, String regex) {
        return t.matches("^(?:please )?(?:" + regex + ")(?: please)?$");
    }

    static String normalize(String s) {
        return s.toLowerCase(Locale.ROOT).replace('-', ' ').replaceAll("[^\\p{L}\\p{N} ]", " ")
                .replaceAll("\\s+", " ").trim();
    }
}
