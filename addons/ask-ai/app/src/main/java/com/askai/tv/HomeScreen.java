package com.askai.tv;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Changes to the TV's Home screen by asking. Home itself holds the list of what may change and checks every value;
 * a change it can't make is written down for the person to bring to Claude, and never called done.
 */
final class HomeScreen {
    private static final Uri HOME = Uri.parse("content://com.gathin.homeplus.options");
    /** Said, Home's name for it, and how to call it in an answer. */
    private static final String[][] PARTS = {
        {"prayers?|prayer times?|azaan times?", "prayers", "prayer times"},
        {"markets?|ticker|market news", "markets", "markets strip"},
        {"us stocks?|u\\.s\\.? stocks?|american stocks?|webull", "us_stocks", "US stocks"},
        {"(?:my )?(?:indian |india )?stocks?|nse", "indian_stocks", "Indian stocks"},
        {"cricket", "cricket", "cricket card"},
        {"suggestions?|recommendations?|big (?:card|picture|banner)|movie card|banner", "suggestions", "suggestions card"},
        {"apps?", "apps", "Apps row"},
        {"player|now playing|music player", "player", "player card"},
    };
    private static final String END = "(?:\\s+(?:card|section|strip|row|bar|part|panel|times))?(?:\\s+(?:on|from|off|to|of|in)?\\s*(?:the |my )?(?:tv )?home(?: ?screen| ?page)?)?";

    private HomeScreen() {
    }

    /** What was done, or null when it is not a change Home can make at once. */
    static String change(Context c, Tools tools, String said) {
        String l = said.toLowerCase(Locale.ROOT).trim().replaceAll("[?.!,]+$", "").replaceAll("^(please|can you|could you|i want you to|i want to)\\s+", "");
        Matcher m;
        if (l.matches("(undo|undo (that|it|the last change)|put (it|that) back|change (it|that) back)")) return call(c, "undo", "", "The last change to Home is undone.");
        if ((m = Pattern.compile("^(?:show|start|display|make)?\\s*(?:the )?(?:big )?clock(?: \\w+){0,4}? (?:after|in|to|at) (\\d{1,3}) ?min(?:ute)?s?.*$").matcher(l)).find())
            return call(c, "clock", m.group(1), "The clock will appear after " + m.group(1) + (m.group(1).equals("1") ? " minute" : " minutes") + " without a button press.");
        if ((m = Pattern.compile("^(?:hide|remove|take off|take away|get rid of)\\s+(?:the |my )?(.+?)" + END + "$").matcher(l)).find()) {
            String[] p = part(m.group(1));
            if (p != null) return call(c, "hide", p[1], "The " + p[2] + " " + are(p) + " hidden from Home. Say \"undo\" to bring " + (are(p).equals("are") ? "them" : "it") + " back.");
            String[] app = tools.app(m.group(1));
            if (app != null) return call(c, "hide_app", app[1], app[0] + " is off the Apps row. It is still under All apps.");
            return null;
        }
        if ((m = Pattern.compile("^(?:bring back|unhide|add back|show me|show|add|put back)\\s+(?:the |my )?(.+?)" + END + "$").matcher(l)).find()) {
            boolean clear = l.matches(".*\\b(home|card|section|strip|row|bar|back|unhide)\\b.*");   // "show cricket" may only be a question
            String[] p = clear ? part(m.group(1)) : null;
            if (p != null) return call(c, "show", p[1], "The " + p[2] + " " + are(p) + " on Home" + (p[1].equals("cricket") || p[1].equals("player") ? " whenever there is something to show." : "."));
            String[] app = clear ? tools.app(m.group(1)) : null;
            return app == null ? null : call(c, "show_app", app[1], app[0] + " is on the Apps row.");
        }
        if ((m = Pattern.compile("^(?:move|put|place|keep)\\s+(?:the |my )?(.+?)" + "(?:\\s+(?:card|section|strip|row))?\\s+(above|before|below|under|after)\\s+(?:the |my )?(.+?)" + END + "$").matcher(l)).find()) {
            String[] p = part(m.group(1)), q = part(m.group(3));
            if (p == null || q == null) return null;
            boolean above = m.group(2).matches("above|before");
            return call(c, above ? "above" : "below", p[1] + "," + q[1], "The " + p[2] + " " + are(p) + " now " + (above ? "above" : "below") + " the " + q[2] + ".");
        }
        if ((m = Pattern.compile("^(?:move|put|place|keep)\\s+(?:the |my )?(.+?)(?:\\s+(?:card|section|strip|row))?\\s+(?:to |at |on )?(?:the )?(top|bottom|first|up|down|higher|lower)(?:\\s+.*home.*)?$").matcher(l)).find()) {
            String[] p = part(m.group(1));
            String where = m.group(2).replace("first", "top").replace("higher", "up").replace("lower", "down");
            if (p != null) return call(c, where, p[1], "The " + p[2] + " moved " + (where.equals("up") || where.equals("down") ? where : "to the " + where) + ".");
            String[] app = where.equals("top") ? tools.app(m.group(1)) : null;
            return app == null ? null : call(c, "first_app", app[1], app[0] + " is now first in the Apps row.");
        }
        return null;
    }

    private static String are(String[] p) { return p[2].endsWith("s") ? "are" : "is"; }

    private static String[] part(String s) {
        for (String[] p : PARTS) if (s.trim().matches(p[0])) return p;
        return null;
    }

    private static String call(Context c, String method, String arg, String done) {
        try {
            Bundle b = c.getContentResolver().call(HOME, method, arg, null);
            if (b != null && b.getBoolean("ok")) return done;
            return "Error: " + (b == null || b.getString("why") == null ? "Home did not make that change." : b.getString("why"));
        } catch (RuntimeException noHome) {
            return "Error: Home did not answer, so nothing was changed.";
        }
    }

    /** A wish that needs programming: the words and the time, in this app's folder on the TV, where we can read it over ADB. */
    static String save(Context c, String words) {
        try (FileWriter f = new FileWriter(file(c), true)) {
            f.write(new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date()) + "  " + words.replace('\n', ' ') + "\n");
            return "I can't make that change myself, so I saved it for Claude to build: \"" + words + "\". It is not done yet.";
        } catch (IOException e) {
            return "Error: I can't make that change, and couldn't save it either.";
        }
    }

    static File file(Context c) { return new File(c.getExternalFilesDir(null), "requests.txt"); }
}
