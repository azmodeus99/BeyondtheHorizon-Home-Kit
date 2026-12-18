package com.horizon.home;

import android.content.Context;
import android.text.TextUtils;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Integrates StrayBer/nuvio-better-posters-addon (Cloudflare Worker + btttr.cc) for:
 *  1) Home page Continue Watching & HeroWall high-res poster backgrounds + transparent PNG title logos
 *  2) Ambient & DreamService Screensaver slideshow (trending movies & series with backgrounds + logos)
 */
final class BetterPosters {
    private static final String TAG = "HorizonBP";

    /** Official Nuvio Catalog BetterPosters addon worker base (from StrayBer/nuvio-better-posters-addon). */
    static final String ADDON_BASE =
            "https://nuvio-better-posters.nuvio-better-posters-addon.workers.dev/"
            + "eyJ2ZXJzaW9uIjoxLCJ1cHN0cmVhbXMiOlsiaHR0cHM6Ly9jYXRhbG9nLm51dmlvLnR2L21hbmlmZXN0Lmpzb24iXX0";

    private static final String BTTTR_ORIGIN = "https://btttr.cc";
    private static final String P_SLIDESHOW_CACHE = "bp_slideshow_json_v1";
    private static final String P_SLIDESHOW_AT = "bp_slideshow_at_v1";

    static final class Slide {
        String id, type, title, background, logo, poster, year, genres, rating;

        String metaLine() {
            List<String> p = new ArrayList<>();
            if (!TextUtils.isEmpty(year)) p.add(year);
            if (!TextUtils.isEmpty(genres)) p.add(genres);
            if (!TextUtils.isEmpty(rating)) p.add("\u2605 " + rating);
            return TextUtils.join("  \u00b7  ", p);
        }
    }

    interface SlidesCb { void done(List<Slide> slides); }

    private static List<Slide> memSlides;
    private static long memAt;
    private static final Map<String, Slide> enrichCache = new HashMap<>();

    private BetterPosters() {}

    /** BetterPosters (btttr.cc) stylized poster URL for any item with IMDb or TMDB ID. */
    static String btttrPosterUrl(Nuvio.Item it) {
        if (it == null) return null;
        if (!TextUtils.isEmpty(it.imdbId) && it.imdbId.startsWith("tt")) {
            return BTTTR_ORIGIN + "/poster/imdb/poster-default/" + it.imdbId.toLowerCase(Locale.ROOT) + ".jpg";
        }
        if (it.tmdbId > 0) {
            String t = "series".equals(it.type) ? "series" : "movie";
            return BTTTR_ORIGIN + "/poster/tmdb/poster-default/" + t + "-" + it.tmdbId + ".jpg";
        }
        return null;
    }

    /** Instant cached slideshow slides (memory -> SharedPreferences). */
    static List<Slide> cachedSlides(Context c) {
        if (memSlides != null && !memSlides.isEmpty()) return memSlides;
        try {
            String raw = U.prefs(c).getString(P_SLIDESHOW_CACHE, "");
            if (!TextUtils.isEmpty(raw)) {
                List<Slide> list = parseCached(raw);
                if (!list.isEmpty()) { memSlides = list; return list; }
            }
        } catch (Throwable ignored) {}
        return Collections.emptyList();
    }

    /** Loads Trending Movies & Trending Series from nuvio-better-posters-addon (with backgrounds + logos). */
    static void loadSlideshow(final Context c, final boolean force, final SlidesCb cb) {
        final Context app = c.getApplicationContext();
        List<Slide> cached = cachedSlides(app);
        long savedAt = Math.max(memAt, U.prefs(app).getLong(P_SLIDESHOW_AT, 0));
        if (!force && !cached.isEmpty() && System.currentTimeMillis() - savedAt < 30 * 60_000L) {
            cb.done(cached);
            return;
        }
        if (!cached.isEmpty()) cb.done(cached); // instant paint from cache while refreshing
        U.IO.execute(() -> {
            List<Slide> fresh = fetchSlideshowSync();
            if (!fresh.isEmpty()) {
                memSlides = fresh;
                memAt = System.currentTimeMillis();
                saveCache(app, fresh);
                U.MAIN.post(() -> cb.done(fresh));
            } else if (cached.isEmpty()) {
                U.MAIN.post(() -> cb.done(Collections.emptyList()));
            }
        });
    }

    private static List<Slide> fetchSlideshowSync() {
        List<Slide> movies = fetchCatalog(ADDON_BASE + "/catalog/movie/bp_0_dHJlbmRpbmctbW92aWVz.json", "movie");
        List<Slide> series = fetchCatalog(ADDON_BASE + "/catalog/series/bp_0_dHJlbmRpbmctc2VyaWVz.json", "series");
        if (movies.size() < 8) {
            movies.addAll(fetchCatalog(ADDON_BASE + "/catalog/movie/bp_0_cG9wdWxhci1tb3ZpZXM.json", "movie"));
        }
        if (series.size() < 8) {
            series.addAll(fetchCatalog(ADDON_BASE + "/catalog/series/bp_0_cG9wdWxhci1zZXJpZXM.json", "series"));
        }

        // Interleave movies & series, deduplicated, preferring entries with both HD background and PNG logo
        List<Slide> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        int max = Math.max(movies.size(), series.size());
        for (int i = 0; i < max && out.size() < 28; i++) {
            if (i < movies.size()) {
                Slide m = movies.get(i);
                if (!TextUtils.isEmpty(m.background) && !TextUtils.isEmpty(m.logo) && seen.add(m.id)) out.add(m);
            }
            if (i < series.size() && out.size() < 28) {
                Slide s = series.get(i);
                if (!TextUtils.isEmpty(s.background) && !TextUtils.isEmpty(s.logo) && seen.add(s.id)) out.add(s);
            }
        }
        // Fallback pass if logos were sparse
        if (out.size() < 10) {
            for (Slide m : movies) if (!TextUtils.isEmpty(m.background) && seen.add(m.id) && out.size() < 20) out.add(m);
            for (Slide s : series) if (!TextUtils.isEmpty(s.background) && seen.add(s.id) && out.size() < 20) out.add(s);
        }
        return out;
    }

    private static List<Slide> fetchCatalog(String url, String fallbackType) {
        List<Slide> list = new ArrayList<>();
        try {
            String body = Http.get(url);
            JSONObject root = new JSONObject(body);
            JSONArray metas = root.optJSONArray("metas");
            if (metas == null) return list;
            for (int i = 0; i < metas.length() && list.size() < 24; i++) {
                JSONObject o = metas.optJSONObject(i);
                Slide s = parseMeta(o, fallbackType);
                if (s != null) list.add(s);
            }
        } catch (Throwable t) {
            Log.w(TAG, "catalog " + url, t);
        }
        return list;
    }

    /**
     * Enriches a Home Continue Watching item from nuvio-better-posters-addon:
     * resolves its HD widescreen background, transparent PNG title logo, and BetterPosters artwork.
     * Runs synchronously on a background thread; returns true if artwork or logo was updated.
     */
    static boolean enrichItemSync(Nuvio.Item it) {
        if (it == null || TextUtils.isEmpty(it.title)) return false;
        String cacheKey = !TextUtils.isEmpty(it.imdbId) ? ("imdb:" + it.imdbId)
                : (it.tmdbId > 0 ? ("tmdb:" + it.type + ":" + it.tmdbId)
                : ("t:" + it.title.toLowerCase(Locale.ROOT).trim()));
        Slide hit;
        synchronized (enrichCache) {
            if (enrichCache.containsKey(cacheKey)) {
                hit = enrichCache.get(cacheKey);
                return applySlideToItem(it, hit);
            }
        }

        Slide found = null;
        try {
            // 1. Direct meta lookup by IMDb ID or TMDB ID
            if (!TextUtils.isEmpty(it.imdbId) && it.imdbId.startsWith("tt")) {
                String t = "series".equals(it.type) ? "series" : "movie";
                found = fetchMeta(t, it.imdbId);
                if (found == null) found = fetchMeta("movie".equals(t) ? "series" : "movie", it.imdbId);
            } else if (it.tmdbId > 0) {
                String t = "series".equals(it.type) ? "series" : "movie";
                found = fetchMeta(t, "tmdb:" + it.tmdbId);
            }

            // 2. Search BetterPosters addon catalog by title when Nuvio TvContract didn't provide an ID
            if (found == null) {
                String q = URLEncoder.encode(it.title.trim(), "UTF-8");
                boolean likelySeries = "series".equals(it.type) || !TextUtils.isEmpty(it.episode);
                String firstUrl = likelySeries
                        ? ADDON_BASE + "/catalog/series/bp_0_cG9wdWxhci1zZXJpZXM/search=" + q + ".json"
                        : ADDON_BASE + "/catalog/movie/bp_0_cG9wdWxhci1tb3ZpZXM/search=" + q + ".json";
                String secondUrl = likelySeries
                        ? ADDON_BASE + "/catalog/movie/bp_0_cG9wdWxhci1tb3ZpZXM/search=" + q + ".json"
                        : ADDON_BASE + "/catalog/series/bp_0_cG9wdWxhci1zZXJpZXM/search=" + q + ".json";

                found = matchSearch(firstUrl, likelySeries ? "series" : "movie", it.title);
                if (found == null) found = matchSearch(secondUrl, likelySeries ? "movie" : "series", it.title);

                // If catalog search hit lacks logo or HD background, fetch its full /meta response
                if (found != null && !TextUtils.isEmpty(found.id)
                        && (TextUtils.isEmpty(found.background) || TextUtils.isEmpty(found.logo))) {
                    Slide full = fetchMeta(found.type, found.id);
                    if (full != null) found = full;
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "enrich " + it.title, t);
        }

        synchronized (enrichCache) {
            enrichCache.put(cacheKey, found);
        }
        return applySlideToItem(it, found);
    }

    private static Slide fetchMeta(String type, String id) {
        try {
            String body = Http.get(ADDON_BASE + "/meta/" + type + "/" + URLEncoder.encode(id, "UTF-8") + ".json");
            JSONObject root = new JSONObject(body);
            return parseMeta(root.optJSONObject("meta"), type);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Slide matchSearch(String url, String type, String wantTitle) {
        List<Slide> hits = fetchCatalog(url, type);
        if (hits.isEmpty()) return null;
        String normWant = normalizeTitle(wantTitle);
        for (Slide s : hits) {
            if (normWant.equals(normalizeTitle(s.title))) return s;
        }
        return hits.get(0);
    }

    private static boolean applySlideToItem(Nuvio.Item it, Slide s) {
        if (it == null || s == null) return false;
        boolean changed = false;
        if (!TextUtils.isEmpty(s.background) && !s.background.equals(it.poster)) {
            it.poster = s.background;
            changed = true;
        }
        if (!TextUtils.isEmpty(s.logo) && !s.logo.equals(it.logo)) {
            it.logo = s.logo;
            changed = true;
        }
        if (!TextUtils.isEmpty(s.poster)) it.posterTall = s.poster;
        if (TextUtils.isEmpty(it.imdbId) && !TextUtils.isEmpty(s.id) && s.id.startsWith("tt")) it.imdbId = s.id;
        if (TextUtils.isEmpty(it.genre) && !TextUtils.isEmpty(s.genres)) it.genre = s.genres;
        if (TextUtils.isEmpty(it.year) && !TextUtils.isEmpty(s.year)) it.year = s.year;
        if (TextUtils.isEmpty(it.rating) && !TextUtils.isEmpty(s.rating)) it.rating = "\u2605 " + s.rating;
        return changed;
    }

    private static Slide parseMeta(JSONObject o, String fallbackType) {
        if (o == null) return null;
        String title = o.optString("name", "").trim();
        if (title.isEmpty()) return null;
        Slide s = new Slide();
        s.id = o.optString("id", title);
        s.type = o.optString("type", fallbackType);
        s.title = title;
        s.background = emptyNull(o.optString("background", ""));
        s.logo = emptyNull(o.optString("logo", ""));
        s.poster = emptyNull(o.optString("poster", ""));
        String rel = o.optString("releaseInfo", "");
        if (rel.length() >= 4) s.year = rel.substring(0, 4);
        s.rating = emptyNull(o.optString("imdbRating", ""));
        JSONArray gs = o.optJSONArray("genres");
        if (gs != null && gs.length() > 0) {
            List<String> gl = new ArrayList<>();
            for (int i = 0; i < Math.min(2, gs.length()); i++) {
                String g = gs.optString(i, "").trim();
                if (!g.isEmpty()) gl.add(g);
            }
            s.genres = TextUtils.join(", ", gl);
        }
        return s;
    }

    private static void saveCache(Context app, List<Slide> list) {
        try {
            JSONArray arr = new JSONArray();
            for (Slide s : list) {
                JSONObject o = new JSONObject();
                o.put("id", s.id);
                o.put("type", s.type);
                o.put("title", s.title);
                if (s.background != null) o.put("background", s.background);
                if (s.logo != null) o.put("logo", s.logo);
                if (s.poster != null) o.put("poster", s.poster);
                if (s.year != null) o.put("year", s.year);
                if (s.genres != null) o.put("genres", s.genres);
                if (s.rating != null) o.put("rating", s.rating);
                arr.put(o);
            }
            U.prefs(app).edit()
                    .putString(P_SLIDESHOW_CACHE, arr.toString())
                    .putLong(P_SLIDESHOW_AT, System.currentTimeMillis())
                    .apply();
        } catch (Throwable ignored) {}
    }

    private static List<Slide> parseCached(String raw) throws Exception {
        List<Slide> out = new ArrayList<>();
        JSONArray arr = new JSONArray(raw);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            Slide s = new Slide();
            s.id = o.optString("id", "");
            s.type = o.optString("type", "movie");
            s.title = o.optString("title", "");
            s.background = emptyNull(o.optString("background", ""));
            s.logo = emptyNull(o.optString("logo", ""));
            s.poster = emptyNull(o.optString("poster", ""));
            s.year = emptyNull(o.optString("year", ""));
            s.genres = emptyNull(o.optString("genres", ""));
            s.rating = emptyNull(o.optString("rating", ""));
            if (!TextUtils.isEmpty(s.background)) out.add(s);
        }
        return out;
    }

    private static String normalizeTitle(String s) {
        if (s == null) return "";
        return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    private static String emptyNull(String s) {
        return s == null || s.trim().isEmpty() || "null".equalsIgnoreCase(s.trim()) ? null : s.trim();
    }
}
