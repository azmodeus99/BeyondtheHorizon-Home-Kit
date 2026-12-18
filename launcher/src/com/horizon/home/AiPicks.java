package com.horizon.home;

import android.content.Context;
import android.net.Uri;
import android.text.TextUtils;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Smart personalized movie & series recommendations built from the user's Nuvio Continue Watching
 * history + TMDB recommendations/similar/trending APIs. Uses the user's existing TMDB key and
 * opens every pick straight inside Nuvio.
 */
final class AiPicks {
    private static final String TAG = "HorizonAiPicks";
    private static final String BASE = "https://api.themoviedb.org/3";

    static final class Pick {
        final Nuvio.Item item;
        final String reason;
        double score;
        int seedHits;

        Pick(Nuvio.Item item, String reason, double score) {
            this.item = item;
            this.reason = reason;
            this.score = score;
            this.seedHits = 1;
        }
    }

    interface Cb { void done(List<Pick> picks); }

    private static List<Pick> cache;
    private static String cacheSig;
    private static long cacheAt;

    private AiPicks() {}

    static List<Pick> cached() { return cache; }

    static void load(Context c, List<Nuvio.Item> cwItems, final Cb cb) {
        final String key = Streaming.tmdbKey(c);
        if (TextUtils.isEmpty(key)) {
            cb.done(Collections.emptyList());
            return;
        }
        final List<Nuvio.Item> seeds = new ArrayList<>();
        StringBuilder sigB = new StringBuilder();
        if (cwItems != null) {
            for (Nuvio.Item it : cwItems) {
                if (it == null || TextUtils.isEmpty(it.title)) continue;
                if (seeds.size() < 4) {
                    seeds.add(it);
                    sigB.append(it.title.toLowerCase(Locale.ROOT)).append('|');
                }
            }
        }
        final String sig = sigB.toString();
        if (cache != null && sig.equals(cacheSig) && System.currentTimeMillis() - cacheAt < 3 * 3600_000L) {
            cb.done(cache);
            return;
        }
        final Set<String> watchedTitles = new HashSet<>();
        if (cwItems != null) {
            for (Nuvio.Item it : cwItems) {
                if (it != null && !TextUtils.isEmpty(it.title)) {
                    watchedTitles.add(norm(it.title));
                }
            }
        }
        U.IO.execute(() -> {
            final List<Pick> out = loadSync(key, seeds, watchedTitles);
            U.MAIN.post(() -> cb.done(out));
        });
    }

    private static synchronized List<Pick> loadSync(String apiKey, List<Nuvio.Item> seeds, Set<String> watchedTitles) {
        Map<String, Pick> byId = new LinkedHashMap<>();
        Set<String> seedIds = new HashSet<>();

        // 1. Resolve up to 4 Continue Watching seeds on TMDB and gather recommendations
        for (Nuvio.Item seed : seeds) {
            SeedRef ref = resolveSeed(apiKey, seed);
            if (ref == null) continue;
            seedIds.add(ref.mediaType + ":" + ref.id);

            JSONArray recs = fetchResults(BASE + "/" + ref.mediaType + "/" + ref.id
                    + "/recommendations?api_key=" + apiKey + "&language=en-US&page=1");
            if (recs == null || recs.length() < 4) {
                JSONArray sim = fetchResults(BASE + "/" + ref.mediaType + "/" + ref.id
                        + "/similar?api_key=" + apiKey + "&language=en-US&page=1");
                if (sim != null && sim.length() > (recs == null ? 0 : recs.length())) recs = sim;
            }
            if (recs == null) continue;

            int taken = 0;
            for (int i = 0; i < recs.length() && taken < 10; i++) {
                JSONObject o = recs.optJSONObject(i);
                Pick p = toPick(o, ref.mediaType, "Because you watched " + seed.title, watchedTitles, seedIds);
                if (p == null) continue;
                taken++;
                String k = p.item.type + ":" + p.item.tmdbId;
                Pick existing = byId.get(k);
                if (existing != null) {
                    existing.seedHits++;
                    existing.score += 2.8;
                } else {
                    byId.put(k, p);
                }
            }
        }

        // 2. Blend in high-rated trending movies & series if needed so the row is always rich
        if (byId.size() < 14) {
            JSONArray trending = fetchResults(BASE + "/trending/all/week?api_key=" + apiKey + "&language=en-US");
            if (trending != null) {
                for (int i = 0; i < trending.length() && byId.size() < 24; i++) {
                    JSONObject o = trending.optJSONObject(i);
                    if (o == null) continue;
                    String mt = o.optString("media_type", "");
                    if (!"movie".equals(mt) && !"tv".equals(mt)) continue;
                    Pick p = toPick(o, mt, "Trending pick", watchedTitles, seedIds);
                    if (p == null) continue;
                    p.score -= 1.2; // keep personalized watch-history picks ranked above general trending
                    String k = p.item.type + ":" + p.item.tmdbId;
                    if (!byId.containsKey(k)) byId.put(k, p);
                }
            }
        }

        // 3. Rank by affinity + rating, then interleave movies and series nicely
        List<Pick> movies = new ArrayList<>();
        List<Pick> series = new ArrayList<>();
        for (Pick p : byId.values()) {
            if ("series".equals(p.item.type)) series.add(p); else movies.add(p);
        }
        Collections.sort(movies, (a, b) -> Double.compare(b.score, a.score));
        Collections.sort(series, (a, b) -> Double.compare(b.score, a.score));

        List<Pick> out = new ArrayList<>();
        int mi = 0, si = 0;
        while (out.size() < 18 && (mi < movies.size() || si < series.size())) {
            if (mi < movies.size()) out.add(movies.get(mi++));
            if (out.size() < 18 && si < series.size()) out.add(series.get(si++));
        }

        if (!out.isEmpty()) {
            cache = out;
            StringBuilder sb = new StringBuilder();
            for (Nuvio.Item s : seeds) sb.append(s.title.toLowerCase(Locale.ROOT)).append('|');
            cacheSig = sb.toString();
            cacheAt = System.currentTimeMillis();
        }
        return out;
    }

    private static final class SeedRef {
        final String mediaType;
        final long id;
        SeedRef(String mediaType, long id) { this.mediaType = mediaType; this.id = id; }
    }

    private static SeedRef resolveSeed(String apiKey, Nuvio.Item seed) {
        if (seed.tmdbId > 0) {
            return new SeedRef("series".equals(seed.type) ? "tv" : "movie", seed.tmdbId);
        }
        boolean preferTv = !TextUtils.isEmpty(seed.episode);
        String q = Uri.encode(seed.title.trim());
        JSONArray res = fetchResults(BASE + "/search/multi?api_key=" + apiKey + "&language=en-US&query=" + q);
        if (res == null || res.length() == 0) return null;

        SeedRef fallback = null;
        for (int i = 0; i < Math.min(5, res.length()); i++) {
            JSONObject o = res.optJSONObject(i);
            if (o == null) continue;
            String mt = o.optString("media_type", "");
            if (!"movie".equals(mt) && !"tv".equals(mt)) continue;
            long id = o.optLong("id", 0);
            if (id <= 0) continue;
            if (fallback == null) fallback = new SeedRef(mt, id);
            if ((preferTv && "tv".equals(mt)) || (!preferTv && "movie".equals(mt))) {
                return new SeedRef(mt, id);
            }
        }
        return fallback;
    }

    private static JSONArray fetchResults(String url) {
        try {
            return new JSONObject(Http.get(url)).optJSONArray("results");
        } catch (Throwable t) {
            Log.w(TAG, "tmdb fetch failed", t);
            return null;
        }
    }

    private static Pick toPick(JSONObject o, String fallbackMt, String reason,
                               Set<String> watchedTitles, Set<String> seedIds) {
        if (o == null) return null;
        String mt = o.optString("media_type", fallbackMt);
        if (!"movie".equals(mt) && !"tv".equals(mt)) return null;
        long id = o.optLong("id", 0);
        if (id <= 0 || seedIds.contains(mt + ":" + id)) return null;

        String title = "tv".equals(mt) ? o.optString("name", "") : o.optString("title", "");
        if (TextUtils.isEmpty(title) || watchedTitles.contains(norm(title))) return null;

        String bd = o.optString("backdrop_path", "");
        String ps = o.optString("poster_path", "");
        if ((TextUtils.isEmpty(bd) || "null".equals(bd)) && (TextUtils.isEmpty(ps) || "null".equals(ps))) return null;

        double vote = o.optDouble("vote_average", 0);
        int count = o.optInt("vote_count", 0);
        if (count < 25 || vote < 5.5) return null;

        Nuvio.Item it = new Nuvio.Item();
        it.pkg = U.NUVIO;
        it.tmdbId = id;
        it.type = "tv".equals(mt) ? "series" : "movie";
        it.title = title;
        it.desc = o.optString("overview", null);
        if (!TextUtils.isEmpty(bd) && !"null".equals(bd)) {
            it.poster = "https://image.tmdb.org/t/p/w1280" + bd;
            it.thumb = "https://image.tmdb.org/t/p/w500" + bd;
        }
        if (!TextUtils.isEmpty(ps) && !"null".equals(ps)) {
            it.posterTall = "https://image.tmdb.org/t/p/w500" + ps;
            if (it.poster == null) it.poster = it.posterTall;
            if (it.thumb == null) it.thumb = it.posterTall;
        }
        String dt = "tv".equals(mt) ? o.optString("first_air_date", "") : o.optString("release_date", "");
        if (dt.length() >= 4) it.year = dt.substring(0, 4);
        it.rating = String.format(Locale.US, "\u2605 %.1f", vote);
        it.genre = genreLabel(o.optJSONArray("genre_ids"), "tv".equals(mt));

        double popBoost = Math.min(2.0, Math.log10(Math.max(10, o.optDouble("popularity", 10))) * 0.6);
        return new Pick(it, reason, vote + popBoost);
    }

    private static String norm(String s) {
        return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    private static final Map<Integer, String> GENRES = new HashMap<>();
    static {
        GENRES.put(28, "Action"); GENRES.put(12, "Adventure"); GENRES.put(16, "Animation");
        GENRES.put(35, "Comedy"); GENRES.put(80, "Crime"); GENRES.put(99, "Documentary");
        GENRES.put(18, "Drama"); GENRES.put(10751, "Family"); GENRES.put(14, "Fantasy");
        GENRES.put(36, "History"); GENRES.put(27, "Horror"); GENRES.put(9648, "Mystery");
        GENRES.put(10749, "Romance"); GENRES.put(878, "Sci-Fi"); GENRES.put(53, "Thriller");
        GENRES.put(10752, "War"); GENRES.put(37, "Western");
        GENRES.put(10759, "Action & Adventure"); GENRES.put(10765, "Sci-Fi & Fantasy");
        GENRES.put(10768, "War & Politics");
    }

    private static String genreLabel(JSONArray ids, boolean isTv) {
        if (ids == null || ids.length() == 0) return isTv ? "Series" : "Movie";
        List<String> g = new ArrayList<>();
        for (int i = 0; i < ids.length() && g.size() < 2; i++) {
            String n = GENRES.get(ids.optInt(i));
            if (n != null) g.add(n);
        }
        return g.isEmpty() ? (isTv ? "Series" : "Movie") : TextUtils.join(", ", g);
    }
}
