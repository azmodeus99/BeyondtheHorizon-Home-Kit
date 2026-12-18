package com.horizon.home;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.text.TextUtils;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Fetches latest YouTube videos (news, reactions, highlights) for the user's selected team
 * for "The Buzz" row on Page 4, without requiring a YouTube Data API key.
 */
final class TeamBuzz {
    private static final String TAG = "HorizonBuzz";

    static final class Video {
        String id, title, channel, published, duration, thumb;

        String meta() {
            if (!TextUtils.isEmpty(channel) && !TextUtils.isEmpty(published)) {
                return channel + "  \u00b7  " + published;
            }
            return !TextUtils.isEmpty(channel) ? channel : (published == null ? "" : published);
        }
    }

    interface Cb { void done(List<Video> videos); }

    private static final Map<String, List<Video>> cache = new LinkedHashMap<>();
    private static final Map<String, Long> cacheAt = new LinkedHashMap<>();

    private TeamBuzz() {}

    static List<Video> cached(String key) {
        synchronized (cache) { return cache.get(key); }
    }

    static String queryKey(RealMadrid.Selection sel) {
        if (sel == null) return "football|Real Madrid";
        String tm = TextUtils.isEmpty(sel.teamName) ? RealMadrid.DEFAULT_TEAM_NAME : sel.teamName;
        return sel.sport + "|" + tm;
    }

    static void load(final RealMadrid.Selection sel, boolean force, final Cb cb) {
        final String key = queryKey(sel);
        synchronized (cache) {
            Long ts = cacheAt.get(key);
            List<Video> hit = cache.get(key);
            if (!force && hit != null && !hit.isEmpty() && ts != null && System.currentTimeMillis() - ts < 20 * 60_000L) {
                cb.done(hit);
                return;
            }
        }
        U.IO.execute(() -> {
            final List<Video> list = fetchSync(sel);
            synchronized (cache) {
                if (!list.isEmpty()) {
                    cache.put(key, list);
                    cacheAt.put(key, System.currentTimeMillis());
                }
            }
            U.MAIN.post(() -> cb.done(list));
        });
    }

    private static List<Video> fetchSync(RealMadrid.Selection sel) {
        List<Video> out = new ArrayList<>();
        try {
            String team = (sel != null && !TextUtils.isEmpty(sel.teamName)) ? sel.teamName : RealMadrid.DEFAULT_TEAM_NAME;
            String sport = sel != null ? sel.sport : RealMadrid.SPORT_FOOTBALL;
            String suffix;
            if (RealMadrid.SPORT_F1.equals(sport)) suffix = " F1 latest news highlights";
            else if (RealMadrid.SPORT_MOTOGP.equals(sport)) suffix = " MotoGP latest news highlights";
            else if (RealMadrid.SPORT_CRICKET.equals(sport)) suffix = " cricket latest news highlights";
            else if (RealMadrid.SPORT_BASKETBALL.equals(sport)) suffix = " basketball latest news highlights";
            else suffix = " latest news highlights";

            String q = URLEncoder.encode(team + suffix, "UTF-8");
            // sp=EgIIBA%253D%253D filters to recent ("This week") videos first
            String html = fetchYtHtml("https://www.youtube.com/results?search_query=" + q + "&sp=EgIIBA%253D%253D");
            parseYtInitialData(html, out);
            if (out.size() < 4) {
                // Fallback without week filter if team is off-season
                String htmlAll = fetchYtHtml("https://www.youtube.com/results?search_query=" + q);
                parseYtInitialData(htmlAll, out);
            }
        } catch (Throwable t) {
            Log.w(TAG, "fetch buzz", t);
        }
        return out;
    }

    private static String fetchYtHtml(String url) throws Exception {
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        try {
            con.setConnectTimeout(8000);
            con.setReadTimeout(12000);
            con.setRequestProperty("User-Agent",
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36");
            con.setRequestProperty("Accept-Language", "en-US,en;q=0.9");
            con.setRequestProperty("Cookie", "CONSENT=YES+1");
            if (con.getResponseCode() != 200) throw new Exception("HTTP " + con.getResponseCode());
            try (InputStream in = con.getInputStream()) {
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                return bo.toString("UTF-8");
            }
        } finally {
            con.disconnect();
        }
    }

    private static void parseYtInitialData(String html, List<Video> out) {
        if (TextUtils.isEmpty(html)) return;
        String marker = "var ytInitialData = ";
        int start = html.indexOf(marker);
        if (start < 0) return;
        start += marker.length();
        int end = html.indexOf(";</script>", start);
        if (end < 0) return;

        Set<String> seen = new HashSet<>();
        for (Video v : out) if (v.id != null) seen.add(v.id);

        try {
            JSONObject root = new JSONObject(html.substring(start, end));
            JSONObject twoCol = root.optJSONObject("contents");
            if (twoCol != null) twoCol = twoCol.optJSONObject("twoColumnSearchResultsRenderer");
            JSONObject primary = twoCol != null ? twoCol.optJSONObject("primaryContents") : null;
            JSONObject secList = primary != null ? primary.optJSONObject("sectionListRenderer") : null;
            JSONArray sections = secList != null ? secList.optJSONArray("contents") : null;
            if (sections == null) return;

            for (int s = 0; s < sections.length() && out.size() < 12; s++) {
                JSONObject sec = sections.optJSONObject(s);
                JSONObject isr = sec != null ? sec.optJSONObject("itemSectionRenderer") : null;
                JSONArray items = isr != null ? isr.optJSONArray("contents") : null;
                if (items == null) continue;
                for (int i = 0; i < items.length() && out.size() < 12; i++) {
                    JSONObject it = items.optJSONObject(i);
                    JSONObject vr = it != null ? it.optJSONObject("videoRenderer") : null;
                    if (vr == null) continue;
                    String vid = vr.optString("videoId", "");
                    if (TextUtils.isEmpty(vid) || !seen.add(vid)) continue;

                    String title = textOf(vr.optJSONObject("title"));
                    if (TextUtils.isEmpty(title)) continue;
                    String dur = textOf(vr.optJSONObject("lengthText"));
                    // Skip ultra-short vertical Shorts (< 45s) or empty live stubs when possible
                    if (!TextUtils.isEmpty(dur) && dur.toUpperCase(Locale.ROOT).contains("SHORTS")) continue;

                    Video v = new Video();
                    v.id = vid;
                    v.title = title;
                    v.channel = textOf(vr.optJSONObject("ownerText"));
                    if (TextUtils.isEmpty(v.channel)) v.channel = textOf(vr.optJSONObject("longBylineText"));
                    v.published = textOf(vr.optJSONObject("publishedTimeText"));
                    v.duration = dur;
                    v.thumb = "https://i.ytimg.com/vi/" + vid + "/hqdefault.jpg";
                    out.add(v);
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "parse ytInitialData", t);
        }
    }

    private static String textOf(JSONObject obj) {
        if (obj == null) return "";
        String simple = obj.optString("simpleText", "");
        if (!TextUtils.isEmpty(simple)) return simple.trim();
        JSONArray runs = obj.optJSONArray("runs");
        if (runs != null && runs.length() > 0) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < runs.length(); i++) {
                JSONObject r = runs.optJSONObject(i);
                if (r != null) sb.append(r.optString("text", ""));
            }
            return sb.toString().trim();
        }
        return "";
    }

    /** Open the YouTube video directly in YouTube TV / SmartTube / default handler. */
    static boolean open(Context c, Video v) {
        if (v == null || TextUtils.isEmpty(v.id)) return false;
        Uri uri = Uri.parse("https://www.youtube.com/watch?v=" + v.id);
        String[] pkgs = {
                "com.google.android.youtube.tv",
                "com.teamsmart.videomanager.tv",
                "com.liskovsoft.smarttubetv.beta",
                "com.google.android.youtube"
        };
        for (String pkg : pkgs) {
            Intent i = new Intent(Intent.ACTION_VIEW, uri).setPackage(pkg);
            if (Apps.start(c, i)) return true;
        }
        return Apps.start(c, new Intent(Intent.ACTION_VIEW, uri));
    }
}
