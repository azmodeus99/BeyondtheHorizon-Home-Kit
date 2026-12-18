package com.horizon.home;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Loads the user's saved Watchlist for WatchlistActivity:
 *  1) Live Trakt Watchlist (synced with Nuvio's TraktLibraryService) via Trakt API v2:
 *       - Authenticated OAuth Bearer token (supports private profiles via TV Device Code)
 *       - Or public Trakt username + Trakt Client ID
 *  2) Local Watchlist items saved via long-press inside Horizon (Streaming Services / AI Picks)
 *  3) Nuvio Continue Watching items (shown as an additional row)
 * Enriches Trakt entries with HD posters, backdrops, ratings & genres via TMDB so every item
 * opens directly inside Nuvio.
 */
final class WatchlistStore {
    private static final String TAG = "HorizonWatchlist";

    static final String P_TRAKT_USER = "trakt_user";
    static final String P_TRAKT_ID = "trakt_client_id";
    static final String P_TRAKT_SECRET = "trakt_client_secret";
    static final String P_TRAKT_TOKEN = "trakt_access_token";
    static final String P_TRAKT_REFRESH = "trakt_refresh_token";
    static final String P_LOCAL_ITEMS = "horizon_watchlist_local";

    static final class DeviceCode {
        String deviceCode, userCode, verificationUrl;
        int intervalSec, expiresInSec;
    }

    static final class Result {
        final List<Streaming.Row> rows = new ArrayList<>();
        int traktMovies, traktSeries, localCount;
        String sourceNote;
        String error;
    }

    interface Cb { void done(Result r); }

    private static Result cache;
    private static long cacheAt;

    private WatchlistStore() {}

    static String traktUser(Context c) { return U.prefs(c).getString(P_TRAKT_USER, "").trim(); }
    static String traktClientId(Context c) { return U.prefs(c).getString(P_TRAKT_ID, "").trim(); }
    static String traktClientSecret(Context c) { return U.prefs(c).getString(P_TRAKT_SECRET, "").trim(); }
    static String traktToken(Context c) { return U.prefs(c).getString(P_TRAKT_TOKEN, "").trim(); }

    static boolean isTraktConfigured(Context c) {
        return !TextUtils.isEmpty(traktClientId(c)) && (!TextUtils.isEmpty(traktToken(c)) || !TextUtils.isEmpty(traktUser(c)));
    }

    static void clearCache() { cache = null; cacheAt = 0; }

    // ------------------------------------------------------------------ Local quick-save Watchlist

    static boolean isSavedLocally(Context c, Nuvio.Item it) {
        if (it == null) return false;
        String k = itemKey(it);
        for (Nuvio.Item x : loadLocal(c)) if (k.equals(itemKey(x))) return true;
        return false;
    }

    static boolean toggleLocal(Context c, Nuvio.Item it) {
        if (it == null) return false;
        List<Nuvio.Item> list = loadLocal(c);
        String k = itemKey(it);
        for (int i = 0; i < list.size(); i++) {
            if (k.equals(itemKey(list.get(i)))) {
                list.remove(i);
                saveLocal(c, list);
                clearCache();
                return false;
            }
        }
        list.add(0, it);
        saveLocal(c, list);
        clearCache();
        return true;
    }

    private static String itemKey(Nuvio.Item it) {
        if (it.tmdbId > 0) return (it.type == null ? "movie" : it.type) + ":" + it.tmdbId;
        if (!TextUtils.isEmpty(it.imdbId)) return "imdb:" + it.imdbId;
        return "t:" + (it.title == null ? "" : it.title.toLowerCase(Locale.ROOT));
    }

    private static List<Nuvio.Item> loadLocal(Context c) {
        List<Nuvio.Item> out = new ArrayList<>();
        String raw = U.prefs(c).getString(P_LOCAL_ITEMS, "");
        if (TextUtils.isEmpty(raw)) return out;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                Nuvio.Item it = new Nuvio.Item();
                it.pkg = U.NUVIO;
                it.type = o.optString("type", "movie");
                it.tmdbId = o.optLong("tmdbId", 0);
                it.imdbId = emptyNull(o.optString("imdbId", ""));
                it.title = o.optString("title", "");
                it.year = emptyNull(o.optString("year", ""));
                it.rating = emptyNull(o.optString("rating", ""));
                it.genre = emptyNull(o.optString("genre", ""));
                it.desc = emptyNull(o.optString("desc", ""));
                it.poster = emptyNull(o.optString("poster", ""));
                it.thumb = emptyNull(o.optString("thumb", ""));
                it.posterTall = emptyNull(o.optString("posterTall", ""));
                it.logo = emptyNull(o.optString("logo", ""));
                it.intentUri = emptyNull(o.optString("intentUri", ""));
                if (!TextUtils.isEmpty(it.title)) out.add(it);
            }
        } catch (Throwable ignored) {}
        return out;
    }

    private static void saveLocal(Context c, List<Nuvio.Item> list) {
        try {
            JSONArray arr = new JSONArray();
            for (Nuvio.Item it : list) {
                JSONObject o = new JSONObject();
                o.put("type", it.type == null ? "movie" : it.type);
                o.put("tmdbId", it.tmdbId);
                if (it.imdbId != null) o.put("imdbId", it.imdbId);
                o.put("title", it.title == null ? "" : it.title);
                if (it.year != null) o.put("year", it.year);
                if (it.rating != null) o.put("rating", it.rating);
                if (it.genre != null) o.put("genre", it.genre);
                if (it.desc != null) o.put("desc", it.desc);
                if (it.poster != null) o.put("poster", it.poster);
                if (it.thumb != null) o.put("thumb", it.thumb);
                if (it.posterTall != null) o.put("posterTall", it.posterTall);
                if (it.logo != null) o.put("logo", it.logo);
                if (it.intentUri != null) o.put("intentUri", it.intentUri);
                arr.put(o);
            }
            U.prefs(c).edit().putString(P_LOCAL_ITEMS, arr.toString()).apply();
        } catch (Throwable ignored) {}
    }

    // ------------------------------------------------------------------ Load Watchlist Rows

    static void load(final Context c, boolean force, final Cb cb) {
        if (!force && cache != null && System.currentTimeMillis() - cacheAt < 5 * 60_000L) {
            cb.done(cache);
            return;
        }
        final Context app = c.getApplicationContext();
        U.IO.execute(() -> {
            final Result r = loadSync(app);
            cache = r;
            cacheAt = System.currentTimeMillis();
            U.MAIN.post(() -> cb.done(r));
        });
    }

    private static Result loadSync(Context app) {
        Result r = new Result();
        List<Nuvio.Item> movies = new ArrayList<>();
        List<Nuvio.Item> series = new ArrayList<>();
        Set<String> seenMovies = new HashSet<>();
        Set<String> seenSeries = new HashSet<>();

        String clientId = traktClientId(app);
        String token = traktToken(app);
        String user = traktUser(app);
        String tmdbKey = Streaming.tmdbKey(app);

        // 1. Trakt Watchlist (synced with Nuvio's Trakt library!)
        if (!TextUtils.isEmpty(clientId) && (!TextUtils.isEmpty(token) || !TextUtils.isEmpty(user))) {
            try {
                String base = !TextUtils.isEmpty(token)
                        ? "https://api.trakt.tv/sync/watchlist"
                        : "https://api.trakt.tv/users/" + URLEncoder.encode(user, "UTF-8") + "/watchlist";

                fetchTraktType(base + "/movies?extended=full", "movie", clientId, token, tmdbKey, movies, seenMovies);
                fetchTraktType(base + "/shows?extended=full", "series", clientId, token, tmdbKey, series, seenSeries);

                r.traktMovies = movies.size();
                r.traktSeries = series.size();
                r.sourceNote = !TextUtils.isEmpty(token)
                        ? "Synced with Trakt (Nuvio)"
                        : "Trakt @" + user + " (Nuvio)";
            } catch (Throwable t) {
                Log.w(TAG, "trakt watchlist", t);
                r.error = t.getMessage();
            }
        }

        // 2. Local saved Watchlist items (added via long-press inside Horizon)
        List<Nuvio.Item> local = loadLocal(app);
        r.localCount = local.size();
        for (Nuvio.Item it : local) {
            String k = itemKey(it);
            if ("series".equals(it.type)) {
                if (seenSeries.add(k)) series.add(it);
            } else {
                if (seenMovies.add(k)) movies.add(it);
            }
        }

        if (!movies.isEmpty()) {
            r.rows.add(new Streaming.Row("Saved Movies (" + movies.size() + ")", new ArrayList<>(movies)));
        }
        if (!series.isEmpty()) {
            r.rows.add(new Streaming.Row("Saved Series (" + series.size() + ")", new ArrayList<>(series)));
        }

        // 3. Also include Nuvio Continue Watching as a row so the page is always rich & actionable
        try {
            Nuvio.Result nr = Nuvio.load(app, false);
            if (nr != null && !nr.continueWatching.isEmpty()) {
                List<Nuvio.Item> cw = new ArrayList<>();
                for (Nuvio.Item it : nr.continueWatching) {
                    if (TextUtils.isEmpty(it.posterTall)) it.posterTall = it.poster != null ? it.poster : it.thumb;
                    cw.add(it);
                }
                r.rows.add(new Streaming.Row("Continue Watching on Nuvio", cw));
            }
        } catch (Throwable ignored) {}

        if (TextUtils.isEmpty(r.sourceNote)) {
            r.sourceNote = r.localCount > 0 ? "Saved in Horizon \u00b7 Opens in Nuvio" : "Connect Trakt to sync your Nuvio Watchlist";
        }
        return r;
    }

    private static void fetchTraktType(String url, String type, String clientId, String token,
                                       String tmdbKey, List<Nuvio.Item> out, Set<String> seen) throws Exception {
        String body = traktGet(url, clientId, token);
        JSONArray arr = new JSONArray(body);
        String objKey = "series".equals(type) ? "show" : "movie";
        int limit = Math.min(30, arr.length());
        for (int i = 0; i < limit; i++) {
            JSONObject entry = arr.optJSONObject(i);
            JSONObject obj = entry != null ? entry.optJSONObject(objKey) : null;
            if (obj == null) continue;
            JSONObject ids = obj.optJSONObject("ids");
            long tmdbId = ids != null ? ids.optLong("tmdb", 0) : 0;
            String imdbId = ids != null ? emptyNull(ids.optString("imdb", "")) : null;
            String title = obj.optString("title", "");
            if (TextUtils.isEmpty(title)) continue;

            Nuvio.Item it = new Nuvio.Item();
            it.pkg = U.NUVIO;
            it.type = type;
            it.tmdbId = tmdbId;
            it.imdbId = imdbId;
            it.title = title;
            int yr = obj.optInt("year", 0);
            if (yr > 0) it.year = String.valueOf(yr);
            double rat = obj.optDouble("rating", 0);
            if (rat > 0) it.rating = String.format(Locale.US, "\u2605 %.1f", rat);
            it.desc = emptyNull(obj.optString("overview", ""));
            JSONArray gs = obj.optJSONArray("genres");
            if (gs != null && gs.length() > 0) {
                List<String> gList = new ArrayList<>();
                for (int k = 0; k < Math.min(2, gs.length()); k++) {
                    String g = gs.optString(k, "");
                    if (!g.isEmpty()) gList.add(Character.toUpperCase(g.charAt(0)) + g.substring(1));
                }
                it.genre = TextUtils.join(", ", gList);
            }

            // Enrich poster & backdrop from TMDB so cards & spotlight look identical to Streaming Services!
            if (tmdbId > 0 && !TextUtils.isEmpty(tmdbKey)) {
                enrichFromTmdb(it, tmdbKey);
            }
            if (seen.add(itemKey(it))) out.add(it);
        }
    }

    private static void enrichFromTmdb(Nuvio.Item it, String tmdbKey) {
        try {
            String path = "series".equals(it.type) ? "tv" : "movie";
            String u = "https://api.themoviedb.org/3/" + path + "/" + it.tmdbId + "?api_key=" + tmdbKey;
            JSONObject o = new JSONObject(Http.get(u));
            String pp = emptyNull(o.optString("poster_path", ""));
            String bp = emptyNull(o.optString("backdrop_path", ""));
            if (pp != null) it.posterTall = "https://image.tmdb.org/t/p/w342" + pp;
            if (bp != null) {
                it.poster = "https://image.tmdb.org/t/p/w1280" + bp;
                it.thumb = "https://image.tmdb.org/t/p/w780" + bp;
            } else if (pp != null) {
                it.poster = "https://image.tmdb.org/t/p/w780" + pp;
                it.thumb = it.posterTall;
            }
            if (TextUtils.isEmpty(it.desc)) it.desc = emptyNull(o.optString("overview", ""));
        } catch (Throwable ignored) {}
    }

    // ------------------------------------------------------------------ Trakt Device Code Auth (for private profiles)

    static DeviceCode requestDeviceCode(Context c) throws Exception {
        String cid = traktClientId(c);
        if (TextUtils.isEmpty(cid)) throw new Exception("Missing Trakt Client ID");
        JSONObject req = new JSONObject().put("client_id", cid);
        JSONObject resp = new JSONObject(traktPost("https://api.trakt.tv/oauth/device/code", cid, req.toString()));
        DeviceCode dc = new DeviceCode();
        dc.deviceCode = resp.getString("device_code");
        dc.userCode = resp.getString("user_code");
        dc.verificationUrl = resp.optString("verification_url", "https://trakt.tv/activate");
        dc.intervalSec = Math.max(3, resp.optInt("interval", 5));
        dc.expiresInSec = resp.optInt("expires_in", 600);
        return dc;
    }

    /** Returns true when user completed activation and access token was saved; false while still pending. */
    static boolean pollDeviceToken(Context c, String deviceCode) throws Exception {
        String cid = traktClientId(c);
        String sec = traktClientSecret(c);
        JSONObject req = new JSONObject()
                .put("code", deviceCode)
                .put("client_id", cid);
        // Secret-less PKCE Trakt apps (developer.trakt.tv) must omit client_secret
        if (!TextUtils.isEmpty(sec)) req.put("client_secret", sec);
        HttpURLConnection con = (HttpURLConnection) new URL("https://api.trakt.tv/oauth/device/token").openConnection();
        try {
            con.setRequestMethod("POST");
            con.setConnectTimeout(8000);
            con.setReadTimeout(10000);
            con.setDoOutput(true);
            con.setRequestProperty("User-Agent", "HorizonHome/3.8 (Android TV)");
            con.setRequestProperty("Content-Type", "application/json");
            con.setRequestProperty("trakt-api-version", "2");
            con.setRequestProperty("trakt-api-key", cid);
            try (OutputStream os = con.getOutputStream()) {
                os.write(req.toString().getBytes(StandardCharsets.UTF_8));
            }
            int code = con.getResponseCode();
            if (code == 400 || code == 429) return false; // pending authorization or slow down
            if (code != 200) throw new Exception("Trakt auth HTTP " + code);
            JSONObject tok = new JSONObject(readStream(con.getInputStream()));
            String access = tok.optString("access_token", "");
            String refresh = tok.optString("refresh_token", "");
            if (TextUtils.isEmpty(access)) return false;
            SharedPreferences.Editor ed = U.prefs(c).edit()
                    .putString(P_TRAKT_TOKEN, access)
                    .putString(P_TRAKT_REFRESH, refresh);
            try {
                JSONObject me = new JSONObject(traktGet("https://api.trakt.tv/users/settings", cid, access));
                JSONObject u = me.optJSONObject("user");
                if (u != null && !TextUtils.isEmpty(u.optString("username"))) {
                    ed.putString(P_TRAKT_USER, u.optString("username"));
                }
            } catch (Throwable ignored) {}
            ed.apply();
            clearCache();
            return true;
        } finally {
            con.disconnect();
        }
    }

    private static String traktGet(String url, String clientId, String token) throws Exception {
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        try {
            con.setConnectTimeout(8000);
            con.setReadTimeout(12000);
            con.setRequestProperty("User-Agent", "HorizonHome/3.8 (Android TV)");
            con.setRequestProperty("Content-Type", "application/json");
            con.setRequestProperty("trakt-api-version", "2");
            con.setRequestProperty("trakt-api-key", clientId);
            if (!TextUtils.isEmpty(token)) con.setRequestProperty("Authorization", "Bearer " + token);
            int code = con.getResponseCode();
            if (code == 401 || code == 403) throw new Exception("Trakt profile is private or unauthorized (HTTP " + code + ")");
            if (code != 200) throw new Exception("Trakt HTTP " + code);
            return readStream(con.getInputStream());
        } finally {
            con.disconnect();
        }
    }

    private static String traktPost(String url, String clientId, String body) throws Exception {
        HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
        try {
            con.setRequestMethod("POST");
            con.setConnectTimeout(8000);
            con.setReadTimeout(12000);
            con.setDoOutput(true);
            con.setRequestProperty("User-Agent", "HorizonHome/3.8 (Android TV)");
            con.setRequestProperty("Content-Type", "application/json");
            con.setRequestProperty("trakt-api-version", "2");
            con.setRequestProperty("trakt-api-key", clientId);
            try (OutputStream os = con.getOutputStream()) {
                os.write(body.getBytes(StandardCharsets.UTF_8));
            }
            if (con.getResponseCode() != 200) throw new Exception("Trakt HTTP " + con.getResponseCode());
            return readStream(con.getInputStream());
        } finally {
            con.disconnect();
        }
    }

    private static String readStream(InputStream in) throws Exception {
        try (InputStream s = in) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int n;
            while ((n = s.read(b)) > 0) bo.write(b, 0, n);
            return bo.toString("UTF-8");
        }
    }

    private static String emptyNull(String s) {
        return s == null || s.trim().isEmpty() || "null".equalsIgnoreCase(s.trim()) ? null : s.trim();
    }
}
