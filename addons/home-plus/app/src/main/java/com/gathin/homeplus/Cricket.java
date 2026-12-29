package com.gathin.homeplus;

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * India's matches, the IPL and other notable internationals. Scores by SportScore (sportscore.com): free, no key, for a
 * visible credit; live scores change there about once a minute. Nothing about the owner is sent.
 */
final class Cricket {
    private static final String API = "https://sportscore.com/api/v1/";
    /** The teams with Test status; a match between two of them is notable. */
    private static final Pattern NATION = Pattern.compile("(India|Australia|England|New Zealand|South Africa|Pakistan|Sri Lanka|West Indies|Bangladesh|Afghanistan|Ireland|Zimbabwe)( Women)?");
    private static final Pattern BIG = Pattern.compile("(?i).*(Indian Premier League|Women.?s Premier League|\\bIPL\\b).*");

    static final class Match {
        String home, away, competition, status, state, result, homeScore, awayScore;
        ZonedDateTime at;
        /** resting: a Test between two days of play, so not live although not over. */
        boolean live, resting, over;
        int rank;

        boolean india() { return home.startsWith("India") || away.startsWith("India"); }

        String title() { return home + " v " + away; }

        /** "T20", "ODI", "Test" or the tournament. */
        String kind() {
            if (BIG.matcher(competition).matches()) return competition.contains("Indian") ? "IPL" : "WPL";
            for (String k : new String[] {"T20", "ODI", "Test"}) if (competition.startsWith(k)) return k;
            return competition;
        }

        String line() {
            if (live || resting) return scores() + (state.isEmpty() ? "" : "  ·  " + state);
            if (over) return result.isEmpty() ? scores() : result;
            LocalDate today = LocalDate.now();
            String day = at.toLocalDate().equals(today) ? "Today" : at.toLocalDate().equals(today.plusDays(1)) ? "Tomorrow"
                    : at.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH));
            return day + " " + at.format(DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH));
        }

        private String scores() {
            String h = homeScore.isEmpty() ? "" : shortName(home) + " " + homeScore, a = awayScore.isEmpty() ? "" : shortName(away) + " " + awayScore;
            return h.isEmpty() ? a.isEmpty() ? "No score yet" : a : a.isEmpty() ? h : h + "  ·  " + a;
        }
    }

    private static List<Match> last = new ArrayList<>();
    private static List<Match> india = new ArrayList<>();
    private static long lastAt, indiaAt;

    private Cricket() {
    }

    static synchronized List<Match> last() { return last; }

    /** The three matches worth showing, on a background thread; none after a long failure, never an old live score. */
    static synchronized List<Match> refresh() {
        long now = System.currentTimeMillis();
        if (now - lastAt < nextMs() - 5000) return last;
        try {
            List<Match> all = new ArrayList<>();
            add(all, get("cricket/live/"));   // Tests in progress are listed only here after their first day
            LocalDate utc = LocalDate.now(ZoneOffset.UTC);
            for (int d = -1; d <= 1; d++) add(all, get("fixtures/?sport=cricket&limit=200&date=" + utc.plusDays(d)));
            if (now - indiaAt > 6 * 3_600_000L) {
                india = new ArrayList<>();
                add(india, get("team/?sport=cricket&slug=india"));
                indiaAt = now;
            }
            for (Match m : india) if (!m.live && !m.over && !m.resting) merge(all, m);
            last = pick(all);
            lastAt = now;
        } catch (Exception e) {
            Log.w("Cricket", "refresh failed: " + e);
            if (now - lastAt > 10 * 60_000L) last = new ArrayList<>();
        }
        return last;
    }

    /** Every two minutes while a match shown is on or about to start, else every half hour. */
    static synchronized long nextMs() {
        for (Match m : last) if (m.live || !m.over && !m.resting && m.at.isBefore(ZonedDateTime.now().plusMinutes(3))) return 2 * 60_000L;
        return last.isEmpty() ? 10 * 60_000L : 30 * 60_000L;
    }

    private static JSONArray get(String path) throws Exception {
        return new JSONObject(StocksData.body(StocksData.open(API + path))).getJSONArray("matches");
    }

    private static void add(List<Match> all, JSONArray found) {
        for (int i = 0; i < found.length(); i++) {
            JSONObject o = found.optJSONObject(i);
            if (o == null) continue;
            Match m = new Match();
            m.home = o.optString("home");
            m.away = o.optString("away");
            m.competition = o.optString("competition");
            if (!(NATION.matcher(m.home).matches() && NATION.matcher(m.away).matches()) && !m.india() && !BIG.matcher(m.competition).matches()) continue;
            if (m.competition.contains("Women") && !m.home.contains("Women")) m.home += " Women";
            m.status = o.optString("status");
            m.live = m.status.equals("live");
            m.over = m.status.equals("finished");
            m.resting = m.live && o.optString("status_text").matches("(?i)end of day.*|stumps.*");
            if (m.resting) m.live = false;
            if (!m.live && !m.resting && !m.over && !m.status.equals("upcoming")) continue;   // postponed, cancelled
            String text = o.optString("status_text");
            m.state = text.matches("(?i)live|in progress|") ? "" : text;
            m.result = o.isNull("result_text") ? "" : o.optString("result_text");
            m.homeScore = innings(o.optJSONArray("home_innings"));
            m.awayScore = innings(o.optJSONArray("away_innings"));
            try {
                m.at = OffsetDateTime.parse(o.getString("time")).atZoneSameInstant(ZoneId.systemDefault());
            } catch (Exception noTime) {
                continue;
            }
            merge(all, m);
        }
    }

    private static void merge(List<Match> all, Match m) {
        for (Match x : all) if (x.home.equals(m.home) && x.away.equals(m.away) && x.at.isEqual(m.at)) return;
        all.add(m);
    }

    /** "247 & 81/3 (29 ov)"; an innings that has not begun is left out. */
    private static String innings(JSONArray a) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null || o.optInt("runs") == 0 && o.optInt("wickets") == 0 && o.optString("overs", "0").equals("0")) continue;
            boolean out = o.optInt("wickets") >= 10;
            s.append(s.length() == 0 ? "" : " & ").append(o.optInt("runs")).append(out ? "" : "/" + o.optInt("wickets"));
            if (i == a.length() - 1 && !out) s.append(" (").append(o.optString("overs")).append(" ov)");
        }
        return s.toString();
    }

    private static String shortName(String n) { return n.replace(" Women", "").replace("Royal Challengers", "RC"); }

    private static List<Match> pick(List<Match> all) {
        ZonedDateTime now = ZonedDateTime.now();
        List<Match> out = new ArrayList<>();
        for (Match m : all) {
            boolean ours = m.india() || BIG.matcher(m.competition).matches();
            long hours = Duration.between(now, m.at).toHours();
            if (m.live) m.rank = ours ? 0 : 1;
            else if (m.resting) m.rank = ours ? 1 : 4;
            else if (!m.over) m.rank = hours < 0 ? 9 : ours && hours < 24 * 14 ? 2 : hours < 30 ? 4 : 9;
            else m.rank = hours < -36 ? 9 : ours ? 3 : 5;
            if (m.rank < 9) out.add(m);
        }
        out.sort((x, y) -> x.rank != y.rank ? x.rank - y.rank : x.over ? y.at.compareTo(x.at) : x.at.compareTo(y.at));
        // One coming match of a series is enough: the next one.
        List<Match> best = new ArrayList<>();
        for (Match m : out) {
            boolean later = false;
            for (Match b : best) if (!m.live && !m.over && !m.resting && !b.live && !b.over && !b.resting && b.india() && m.india()) later = true;
            if (!later && best.size() < 3) best.add(m);
        }
        return best;
    }
}
