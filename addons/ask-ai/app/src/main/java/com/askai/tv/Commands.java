package com.askai.tv;

import java.text.DateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Short, unmistakable commands, done on the TV itself: instant, and nothing is sent to an AI service. */
final class Commands {
    private static String after(String q, String pattern) {
        Matcher m = Pattern.compile(pattern, Pattern.CASE_INSENSITIVE).matcher(q);
        return m.find() ? m.group(m.groupCount()).trim() : null;
    }

    /** False when it is not one of these, so the AI should answer. */
    static boolean run(String said, Tools t, Brain.Out out) throws Exception {
        String q = said.trim().replaceAll("[?.!]+$", "").replaceAll("(?i)^(please|hey|can you|could you)\\s+", "").replaceAll("(?i)\\s+please$", "");
        String l = q.toLowerCase(Locale.ROOT), x, r;
        if (l.split("\\s+").length > 12) return false;
        if (l.matches("what can you do|help")) {
            r = "Ask me anything, in your own words. I can also open apps and websites, start films and series, change the volume, and give the weather and news. Say \"remember that…\" and I'll keep it on this TV.";
        } else if ((x = after(q, "^remember that\\s+(.+)$")) != null) {
            r = t.remember(x);
        } else if (l.matches("what do you (know|remember) about me")) {
            r = t.known();
        } else if (l.matches("(mute|unmute|louder|quieter|(turn |set )?(the )?volume.*|turn (it|the volume|the tv) (up|down)|turn (up|down) the volume)")) {
            String n = after(l, "(\\d{1,3})");
            r = n != null ? t.volume(Integer.parseInt(n)) : l.equals("mute") ? t.volume(0)
                    : t.volume(l.matches(".*\\b(up|louder|raise|increase|unmute)\\b.*") ? t.volume() + 10 : t.volume() - 10);
        } else if ((r = HomeScreen.change(t.context(), t, q)) != null) {
            // done, or Home said why not
        } else if (l.matches("good morning|(show )?(me )?(my |the )?(morning )?greeting")) {
            r = t.greeting();
        } else if (l.matches("(pause|pause (it|this|the \\w+)|stop (it|playing|the \\w+))")) {
            r = t.media(android.view.KeyEvent.KEYCODE_MEDIA_PAUSE, "Paused.");
        } else if (l.matches("(play|resume|continue|keep playing|play it|resume (it|playing|the \\w+)|continue (watching|playing))")) {
            r = t.media(android.view.KeyEvent.KEYCODE_MEDIA_PLAY, "Carrying on.");
        } else if (l.matches("(next|skip)( (one|song|track|episode|this))?")) {
            r = t.media(android.view.KeyEvent.KEYCODE_MEDIA_NEXT, "Next one.");
        } else if ((x = after(q, "^(?:press|click|tap|select|push)\\s+(?:on\\s+)?(?:the\\s+)?(.+?)(?:\\s+button)?$")) != null) {
            r = t.press(x);
        } else if (l.matches("(open |show |go to )?(the )?(tv('s)? )?(\\w+ )?settings")) {
            r = t.settings(l);
        } else if ((x = after(q, "^(?:open|go to|show)\\s+(?:the\\s+)?(?:website\\s+|site\\s+)?((?:https?://)?[\\p{L}\\p{N}-]+(?:\\s+dot\\s+|\\.)\\S.*)$")) != null) {
            r = t.website(x);
        } else if ((x = after(q, "^(?:go and )?(?:play|watch)\\s+(.+)$")) != null && !l.matches(".*\\b(song|songs|music|video|videos|game|something)\\b.*")) {
            Matcher m = Pattern.compile("(?i)^(?:the (?:movie|film|show|series)\\s+)?(.+?)(?:\\s+(?:movie|film))?(?:\\s+(?:on|in|from)\\s+(netflix|prime|prime video|amazon prime|amazon prime video|amazon|youtube|star ?share|disney(?: plus|\\+)?|spotify))?$").matcher(x);
            if (!m.find()) return false;
            out.status("Finding " + m.group(1) + "…");
            r = t.play(m.group(1), m.group(2) == null ? "" : m.group(2).replaceAll("(?i) plus", "+"));
        } else if ((x = after(q, "^(?:open|launch|start)\\s+(?:the\\s+)?(.+?)(?:\\s+app)?$")) != null) {
            r = t.openApp(x);
            if (r.startsWith("Error")) return false;
        } else if (l.matches("what('s| is) the time|what time is it( now)?|what day is it( today)?|what('s| is) (the date|today's date)")) {
            r = "It's " + DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date()) + " on " + DateFormat.getDateInstance(DateFormat.FULL).format(new Date()) + ".";
        } else if (l.matches("((what|how)('s| is) )?(the )?weather( like)?( today| now)?( in [\\p{L} .'-]+)?( today| now)?")) {
            x = after(q, "\\bin\\s+(.+?)(?:\\s+(?:today|now))?$");
            out.status(Tools.doing("get_weather"));
            r = t.weather(x == null ? "" : x);
        } else return false;
        out.text(plain(r));
        return true;
    }

    /** A tool's result, worded for the person. */
    static String plain(String r) {
        return r.replaceFirst("^Error: (.)", "Sorry, $1").replaceFirst("^(.+) opens when your reply ends\\.$", "Opening $1.").replaceFirst("^The YouTube results open when your reply ends\\.$", "Here are the YouTube results.");
    }
}
