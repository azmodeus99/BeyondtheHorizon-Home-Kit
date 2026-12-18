package com.horizon.home;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;

/**
 * Multi-sport data engine for Pages 3 & 4 (Sports Hub dedicated pages):
 *  - Sports: Football (default), Cricket, Basketball, F1, MotoGP
 *  - Regions / Top 5 Leagues (or Racing Classes) per sport
 *  - Dynamic "My Team" selector (default: Real Madrid)
 *  - Automatic hero background collector:
 *      1) Default Real Madrid -> bundled Real Madrid Prism Champions wallpaper (assets/rm_hero.jpg)
 *      2) All other teams -> TheSportsDB HD fanart/stadium -> Wikipedia HD landscape fallback
 *  - Live upcoming Match / Race Calendar + Primary & Secondary Standings tables
 */
final class RealMadrid {
    private static final String TAG = "HorizonSportsData";

    static final String SPORT_FOOTBALL = "football";
    static final String SPORT_CRICKET = "cricket";
    static final String SPORT_BASKETBALL = "basketball";
    static final String SPORT_F1 = "f1";
    static final String SPORT_MOTOGP = "motogp";

    static final String DEFAULT_SPORT = SPORT_FOOTBALL;
    static final String DEFAULT_LEAGUE = "esp.1";
    static final String DEFAULT_TEAM_ID = "86";
    static final String DEFAULT_TEAM_NAME = "Real Madrid";
    static final String RM_LOGO = "https://a.espncdn.com/i/teamlogos/soccer/500/86.png";
    static final String ASSET_RM_BG = "asset://rm_hero.jpg";

    private static final String P_SPORT = "sp_sport";
    private static final String P_LEAGUE = "sp_league";
    private static final String P_TEAM_ID = "sp_team_id";
    private static final String P_TEAM_NAME = "sp_team_name";
    private static final String P_TEAM_LOGO = "sp_team_logo";

    static final String[][] SPORTS = {
            {SPORT_FOOTBALL, "Football"},
            {SPORT_CRICKET, "Cricket"},
            {SPORT_BASKETBALL, "Basketball"},
            {SPORT_F1, "F1"},
            {SPORT_MOTOGP, "MotoGP"}
    };

    static final class League {
        final String sport, slug, name, region, defaultTeamId, defaultTeamName;
        League(String sport, String slug, String name, String region, String defId, String defName) {
            this.sport = sport;
            this.slug = slug;
            this.name = name;
            this.region = region;
            this.defaultTeamId = defId;
            this.defaultTeamName = defName;
        }
        String displayLabel() { return name + " (" + region + ")"; }
    }

    static final League[] FOOTBALL_LEAGUES = {
            new League(SPORT_FOOTBALL, "esp.1", "LaLiga", "Spain", "86", "Real Madrid"),
            new League(SPORT_FOOTBALL, "eng.1", "Premier League", "England", "359", "Arsenal"),
            new League(SPORT_FOOTBALL, "ita.1", "Serie A", "Italy", "110", "Inter Milan"),
            new League(SPORT_FOOTBALL, "ger.1", "Bundesliga", "Germany", "132", "Bayern Munich"),
            new League(SPORT_FOOTBALL, "fra.1", "Ligue 1", "France", "160", "PSG")
    };

    static final League[] CRICKET_LEAGUES = {
            new League(SPORT_CRICKET, "19430", "ICC Test Champ.", "International", "6", "India"),
            new League(SPORT_CRICKET, "8048", "IPL", "India", "4346", "Mumbai Indians"),
            new League(SPORT_CRICKET, "8044", "Big Bash League", "Australia", "509667", "Adelaide Strikers"),
            new League(SPORT_CRICKET, "20921", "ILT20", "UAE", "", ""),
            new League(SPORT_CRICKET, "8039", "ICC World Cup", "International", "6", "India")
    };

    static final League[] BASKETBALL_LEAGUES = {
            new League(SPORT_BASKETBALL, "nba", "NBA", "USA", "13", "Los Angeles Lakers"),
            new League(SPORT_BASKETBALL, "wnba", "WNBA", "USA", "", ""),
            new League(SPORT_BASKETBALL, "mens-college-basketball", "NCAA Men's", "USA", "", ""),
            new League(SPORT_BASKETBALL, "womens-college-basketball", "NCAA Women's", "USA", "", ""),
            new League(SPORT_BASKETBALL, "fiba", "FIBA World", "International", "", "")
    };

    static final League[] F1_LEAGUES = {
            new League(SPORT_F1, "f1", "Formula 1", "World Champ.", "", "Ferrari")
    };

    static final League[] MOTOGP_LEAGUES = {
            new League(SPORT_MOTOGP, "motogp", "MotoGP", "Premier Class", "", "Ducati Lenovo Team"),
            new League(SPORT_MOTOGP, "moto2", "Moto2", "World Champ.", "", ""),
            new League(SPORT_MOTOGP, "moto3", "Moto3", "World Champ.", "", "")
    };

    static final String[][] IPL_FALLBACK_TEAMS = {
            {"4346", "Mumbai Indians", "https://a.espncdn.com/i/teamlogos/cricket/500/4346.png"},
            {"4343", "Chennai Super Kings", "https://a.espncdn.com/i/teamlogos/cricket/500/4343.png"},
            {"4340", "Royal Challengers Bengaluru", "https://a.espncdn.com/i/teamlogos/cricket/500/4340.png"},
            {"4341", "Kolkata Knight Riders", "https://a.espncdn.com/i/teamlogos/cricket/500/4341.png"},
            {"628333", "Sunrisers Hyderabad", "https://a.espncdn.com/i/teamlogos/cricket/500/628333.png"},
            {"4345", "Rajasthan Royals", "https://a.espncdn.com/i/teamlogos/cricket/500/4345.png"},
            {"4344", "Delhi Capitals", "https://a.espncdn.com/i/teamlogos/cricket/500/4344.png"},
            {"4342", "Punjab Kings", "https://a.espncdn.com/i/teamlogos/cricket/500/4342.png"},
            {"1298769", "Gujarat Titans", "https://a.espncdn.com/i/teamlogos/cricket/500/1298769.png"},
            {"1298768", "Lucknow Super Giants", "https://a.espncdn.com/i/teamlogos/cricket/500/1298768.png"}
    };

    static boolean isMotorsport(String sport) {
        return SPORT_F1.equals(sport) || SPORT_MOTOGP.equals(sport);
    }

    static League[] leaguesFor(String sport) {
        if (SPORT_CRICKET.equals(sport)) return CRICKET_LEAGUES;
        if (SPORT_BASKETBALL.equals(sport)) return BASKETBALL_LEAGUES;
        if (SPORT_F1.equals(sport)) return F1_LEAGUES;
        if (SPORT_MOTOGP.equals(sport)) return MOTOGP_LEAGUES;
        return FOOTBALL_LEAGUES;
    }

    static League findLeague(String sport, String slug) {
        League[] arr = leaguesFor(sport);
        for (League l : arr) if (l.slug.equals(slug)) return l;
        return arr[0];
    }

    static String sportLabel(String sport) {
        for (String[] s : SPORTS) if (s[0].equals(sport)) return s[1];
        return "Football";
    }

    static final class Team {
        final String id, name, logo;
        Team(String id, String name, String logo) {
            this.id = id == null ? "" : id;
            this.name = name == null ? "" : name;
            this.logo = logo;
        }
    }

    static final class Selection {
        String sport, leagueSlug, teamId, teamName, teamLogo;

        boolean isDefaultRealMadrid() {
            return SPORT_FOOTBALL.equals(sport)
                    && (DEFAULT_TEAM_ID.equals(teamId)
                    || (teamName != null && teamName.toLowerCase(Locale.ROOT).contains("real madrid")));
        }

        boolean isMotorsport() { return RealMadrid.isMotorsport(sport); }

        String cacheKey() {
            return sport + "|" + leagueSlug + "|" + (teamId == null ? "" : teamId) + "|" + (teamName == null ? "" : teamName);
        }

        String shortTeamTag() {
            if (isDefaultRealMadrid()) return "RM";
            if (TextUtils.isEmpty(teamName)) return "TEAM";
            String[] parts = teamName.trim().split("\\s+");
            if (parts.length >= 2) {
                return ("" + parts[0].charAt(0) + parts[1].charAt(0)).toUpperCase(Locale.ROOT);
            }
            return teamName.substring(0, Math.min(3, teamName.length())).toUpperCase(Locale.ROOT);
        }
    }

    static Selection saved(Context c) {
        SharedPreferences p = U.prefs(c);
        Selection s = new Selection();
        s.sport = p.getString(P_SPORT, DEFAULT_SPORT);
        League lg = findLeague(s.sport, p.getString(P_LEAGUE, leaguesFor(s.sport)[0].slug));
        s.leagueSlug = lg.slug;
        s.teamId = p.getString(P_TEAM_ID, lg.defaultTeamId);
        s.teamName = p.getString(P_TEAM_NAME, lg.defaultTeamName);
        s.teamLogo = p.getString(P_TEAM_LOGO, s.isDefaultRealMadrid() ? RM_LOGO : null);
        if (TextUtils.isEmpty(s.teamName)) {
            s.teamId = lg.defaultTeamId;
            s.teamName = lg.defaultTeamName;
        }
        return s;
    }

    static void save(Context c, Selection s) {
        U.prefs(c).edit()
                .putString(P_SPORT, s.sport)
                .putString(P_LEAGUE, s.leagueSlug)
                .putString(P_TEAM_ID, s.teamId == null ? "" : s.teamId)
                .putString(P_TEAM_NAME, s.teamName == null ? "" : s.teamName)
                .putString(P_TEAM_LOGO, s.teamLogo == null ? "" : s.teamLogo)
                .apply();
    }

    static final class Fixture {
        String id, teamName, teamLogo, opponent, opponentLogo, league, leagueShort, venue, dateLabel, timeLabel, fullDateLabel;
        long dateMs;
        boolean home, live, isRace;

        String heroTitle() {
            if (isRace) {
                return TextUtils.isEmpty(opponent) ? (TextUtils.isEmpty(teamName) ? "Grand Prix" : teamName) : opponent;
            }
            String t = TextUtils.isEmpty(teamName) ? DEFAULT_TEAM_NAME : teamName;
            return t + " vs " + (TextUtils.isEmpty(opponent) ? "TBD" : opponent);
        }

        String heroMeta() {
            List<String> parts = new ArrayList<>();
            if (isRace && !TextUtils.isEmpty(teamName)) parts.add(teamName);
            if (!TextUtils.isEmpty(league)) parts.add(league);
            if (!TextUtils.isEmpty(fullDateLabel)) parts.add(fullDateLabel);
            if (!TextUtils.isEmpty(venue)) parts.add(venue);
            return TextUtils.join("  \u00b7  ", parts);
        }
    }

    static final class Standing {
        int rank;
        String teamId, name, logo, col1, col2, col3;
        boolean isSelected;
    }

    static final class Data {
        Selection selection;
        String teamLogo;
        String heroBgUrl;
        String calendarTitle = "Match Calendar";
        String primaryTableTitle = "LaLiga Table";
        String secondaryTableTitle = "UCL Table";
        String col1Head = "P", col2Head = "GD", col3Head = "PTS";
        String entityHead = "Club";
        String secondaryEntityHead = null;
        final List<Team> teams = new ArrayList<>();
        final List<Fixture> calendar = new ArrayList<>();
        final List<Standing> primaryTable = new ArrayList<>();
        final List<Standing> secondaryTable = new ArrayList<>();

        Fixture nextMatch() { return calendar.isEmpty() ? null : calendar.get(0); }

        int rankIn(List<Standing> table) {
            for (Standing s : table) if (s.isSelected) return s.rank;
            return 0;
        }
    }

    interface Cb { void done(Data d); }

    private static final Map<String, Data> cacheMap = new LinkedHashMap<>();
    private static final Map<String, Long> cacheTime = new LinkedHashMap<>();
    private static Data lastData;

    private RealMadrid() {}

    static Data cached(Selection sel) {
        if (sel != null) {
            Data d = cacheMap.get(sel.cacheKey());
            if (d != null) return d;
        }
        return lastData;
    }

    static void load(final Context c, final Selection sel, boolean force, final Cb cb) {
        final String key = sel.cacheKey();
        Long ts = cacheTime.get(key);
        Data cached = cacheMap.get(key);
        if (!force && cached != null && ts != null && System.currentTimeMillis() - ts < 15 * 60_000L) {
            lastData = cached;
            cb.done(cached);
            return;
        }
        final Context app = c.getApplicationContext();
        U.IO.execute(() -> {
            final Data d = loadSync(app, sel);
            U.MAIN.post(() -> cb.done(d));
        });
    }

    private static Data loadSync(Context app, Selection sel) {
        Data d = new Data();
        d.selection = sel;
        League lg = findLeague(sel.sport, sel.leagueSlug);

        if (SPORT_FOOTBALL.equals(sel.sport)) {
            d.calendarTitle = "Match Calendar";
            d.primaryTableTitle = lg.name + " Table";
            d.secondaryTableTitle = "UCL Table";
            d.entityHead = "Club";
            d.col1Head = "P"; d.col2Head = "GD"; d.col3Head = "PTS";

            fetchFootballStandings("https://site.api.espn.com/apis/v2/sports/soccer/" + lg.slug + "/standings", d.primaryTable, d.teams, sel);
            ensureTeamSelected(app, sel, d.teams, lg);
            markSelected(d.primaryTable, sel);
            fetchFootballStandings("https://site.api.espn.com/apis/v2/sports/soccer/uefa.champions/standings", d.secondaryTable, null, sel);
            fetchFootballSchedule(sel, d.calendar);
        } else if (SPORT_BASKETBALL.equals(sel.sport)) {
            d.calendarTitle = "Match Calendar";
            d.entityHead = "Team";
            d.col1Head = "W"; d.col2Head = "L"; d.col3Head = "PCT";

            fetchBasketballStandings(lg, d, sel);
            ensureTeamSelected(app, sel, d.teams, lg);
            markSelected(d.primaryTable, sel);
            markSelected(d.secondaryTable, sel);
            fetchBasketballSchedule(lg, sel, d.calendar);
        } else if (SPORT_F1.equals(sel.sport)) {
            d.calendarTitle = "Race Calendar";
            d.primaryTableTitle = "F1 Constructors";
            d.secondaryTableTitle = "F1 Drivers";
            d.entityHead = "Team";
            d.secondaryEntityHead = "Driver";
            d.col1Head = "R"; d.col2Head = "W"; d.col3Head = "PTS";

            fetchF1(app, lg, d, sel);
        } else if (SPORT_MOTOGP.equals(sel.sport)) {
            d.calendarTitle = "Race Calendar";
            d.primaryTableTitle = lg.name + " Teams";
            d.secondaryTableTitle = lg.name + " Riders";
            d.entityHead = "Team";
            d.secondaryEntityHead = "Rider";
            d.col1Head = "W"; d.col2Head = "POD"; d.col3Head = "PTS";

            fetchMotoGp(app, lg, d, sel);
        } else {
            // Cricket
            d.calendarTitle = "Match Calendar";
            d.primaryTableTitle = lg.name;
            d.secondaryTableTitle = "19430".equals(lg.slug) ? "ICC World Cup" : "ICC Test Champ.";
            d.entityHead = "Team";
            d.col1Head = "M"; d.col2Head = "W"; d.col3Head = "PTS";

            fetchCricketStandings("https://site.api.espn.com/apis/v2/sports/cricket/" + lg.slug + "/standings", d.primaryTable, d.teams, sel);
            if ("8048".equals(lg.slug) && d.teams.isEmpty()) {
                for (String[] t : IPL_FALLBACK_TEAMS) d.teams.add(new Team(t[0], t[1], t[2]));
            }
            ensureTeamSelected(app, sel, d.teams, lg);
            markSelected(d.primaryTable, sel);
            String secSlug = "19430".equals(lg.slug) ? "8039" : "19430";
            fetchCricketStandings("https://site.api.espn.com/apis/v2/sports/cricket/" + secSlug + "/standings", d.secondaryTable, null, sel);
            fetchCricketSchedule(lg, sel, d.calendar);
        }

        // Resolve logo from selected team or table
        d.teamLogo = sel.teamLogo;
        if (TextUtils.isEmpty(d.teamLogo)) {
            for (Team t : d.teams) {
                if (matchesTeam(sel, t.id, t.name) && !TextUtils.isEmpty(t.logo)) {
                    d.teamLogo = t.logo;
                    sel.teamLogo = t.logo;
                    break;
                }
            }
        }
        if (TextUtils.isEmpty(d.teamLogo) && sel.isDefaultRealMadrid()) d.teamLogo = RM_LOGO;

        // Resolve hero background (bundled Real Madrid wallpaper, or auto-collected for every other team)
        d.heroBgUrl = resolveHeroBackground(app, sel);

        synchronized (cacheMap) {
            if (!d.calendar.isEmpty() || !d.primaryTable.isEmpty() || !d.secondaryTable.isEmpty() || !d.teams.isEmpty()) {
                cacheMap.put(sel.cacheKey(), d);
                cacheTime.put(sel.cacheKey(), System.currentTimeMillis());
                lastData = d;
            }
        }
        return d;
    }

    private static void ensureTeamSelected(Context app, Selection sel, List<Team> teams, League lg) {
        if (teams.isEmpty()) return;
        for (Team t : teams) {
            if (matchesTeam(sel, t.id, t.name)) {
                sel.teamId = t.id;
                sel.teamName = t.name;
                if (!TextUtils.isEmpty(t.logo)) sel.teamLogo = t.logo;
                save(app, sel);
                return;
            }
        }
        Team pick = teams.get(0);
        if (!TextUtils.isEmpty(lg.defaultTeamId) || !TextUtils.isEmpty(lg.defaultTeamName)) {
            for (Team t : teams) {
                if ((!TextUtils.isEmpty(lg.defaultTeamId) && lg.defaultTeamId.equals(t.id))
                        || (!TextUtils.isEmpty(lg.defaultTeamName) && t.name.toLowerCase(Locale.ROOT).contains(lg.defaultTeamName.toLowerCase(Locale.ROOT)))) {
                    pick = t;
                    break;
                }
            }
        }
        sel.teamId = pick.id;
        sel.teamName = pick.name;
        sel.teamLogo = pick.logo;
        save(app, sel);
    }

    private static void markSelected(List<Standing> table, Selection sel) {
        for (Standing s : table) s.isSelected = matchesTeam(sel, s.teamId, s.name);
    }

    static boolean matchesTeam(Selection sel, String id, String name) {
        if (sel == null) return false;
        if (!TextUtils.isEmpty(sel.teamId) && !TextUtils.isEmpty(id) && sel.teamId.equals(id)) return true;
        if (!TextUtils.isEmpty(sel.teamName) && !TextUtils.isEmpty(name)) {
            String a = sel.teamName.toLowerCase(Locale.ROOT).trim();
            String b = name.toLowerCase(Locale.ROOT).trim();
            return a.equals(b) || a.contains(b) || b.contains(a);
        }
        return false;
    }

    // ------------------------------------------------------------------ Formula 1 (ESPN)

    private static void fetchF1(Context app, League lg, Data d, Selection sel) {
        // 1) Standings: children[0] = Driver Standings, children[1] = Constructor Standings
        try {
            JSONObject root = new JSONObject(Http.get("https://site.api.espn.com/apis/v2/sports/racing/f1/standings"));
            JSONArray children = root.optJSONArray("children");
            if (children != null) {
                // Constructors (children[1]) -> primaryTable & teams picker
                if (children.length() > 1) {
                    JSONObject cObj = children.optJSONObject(1);
                    JSONObject stObj = cObj != null ? cObj.optJSONObject("standings") : null;
                    JSONArray entries = stObj != null ? stObj.optJSONArray("entries") : null;
                    if (entries != null) {
                        for (int i = 0; i < entries.length(); i++) {
                            JSONObject e = entries.optJSONObject(i);
                            if (e == null) continue;
                            JSONObject tObj = e.optJSONObject("team");
                            if (tObj == null) continue;
                            Standing s = new Standing();
                            s.teamId = tObj.optString("id", "");
                            s.name = tObj.optString("displayName", tObj.optString("shortDisplayName", ""));
                            s.logo = firstLogo(tObj);
                            s.rank = i + 1;
                            int played = 0;
                            String pts = "-";
                            JSONArray stats = e.optJSONArray("stats");
                            if (stats != null) {
                                for (int k = 0; k < stats.length(); k++) {
                                    JSONObject st = stats.optJSONObject(k);
                                    if (st == null) continue;
                                    String n = st.optString("name", "");
                                    String v = st.optString("displayValue", "").trim();
                                    if ("rank".equals(n)) {
                                        try { s.rank = Integer.parseInt(v); } catch (Throwable ignored) {}
                                    } else if ("points".equals(n) || "championshipPts".equals(n)) {
                                        pts = v;
                                    } else if (st.optBoolean("played", false)) {
                                        played++;
                                    }
                                }
                            }
                            s.col1 = played > 0 ? String.valueOf(played) : "-";
                            s.col2 = "-";
                            s.col3 = pts;
                            d.primaryTable.add(s);
                            d.teams.add(new Team(s.teamId, s.name, s.logo));
                        }
                    }
                }
                ensureTeamSelected(app, sel, d.teams, lg);
                markSelected(d.primaryTable, sel);

                // Drivers (children[0]) -> secondaryTable
                if (children.length() > 0) {
                    JSONObject dObj = children.optJSONObject(0);
                    JSONObject stObj = dObj != null ? dObj.optJSONObject("standings") : null;
                    JSONArray entries = stObj != null ? stObj.optJSONArray("entries") : null;
                    if (entries != null) {
                        for (int i = 0; i < entries.length(); i++) {
                            JSONObject e = entries.optJSONObject(i);
                            if (e == null) continue;
                            JSONObject ath = e.optJSONObject("athlete");
                            if (ath == null) continue;
                            Standing s = new Standing();
                            s.teamId = ath.optString("id", "");
                            s.name = ath.optString("displayName", ath.optString("shortName", ""));
                            JSONObject flag = ath.optJSONObject("flag");
                            if (flag != null) s.logo = flag.optString("href", null);
                            s.rank = i + 1;
                            int played = 0, wins = 0;
                            String pts = "-";
                            JSONArray stats = e.optJSONArray("stats");
                            if (stats != null) {
                                for (int k = 0; k < stats.length(); k++) {
                                    JSONObject st = stats.optJSONObject(k);
                                    if (st == null) continue;
                                    String n = st.optString("name", "");
                                    String v = st.optString("displayValue", "").trim();
                                    if ("rank".equals(n)) {
                                        try { s.rank = Integer.parseInt(v); } catch (Throwable ignored) {}
                                    } else if ("championshipPts".equals(n) || "points".equals(n)) {
                                        pts = v;
                                    } else if (st.optBoolean("played", false)) {
                                        played++;
                                        if (st.optDouble("value", 0) >= 25.0) wins++;
                                    }
                                }
                            }
                            s.col1 = played > 0 ? String.valueOf(played) : "-";
                            s.col2 = String.valueOf(wins);
                            s.col3 = pts;
                            d.secondaryTable.add(s);
                        }
                    }
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "f1 standings", t);
        }

        // 2) Race Calendar from ESPN F1 scoreboard leagues[0].calendar
        try {
            JSONObject root = new JSONObject(Http.get("https://site.api.espn.com/apis/site/v2/sports/racing/f1/scoreboard"));
            JSONArray leagues = root.optJSONArray("leagues");
            JSONArray cal = (leagues != null && leagues.length() > 0) ? leagues.optJSONObject(0).optJSONArray("calendar") : null;
            if (cal != null) {
                SimpleDateFormat fmtShortDate = new SimpleDateFormat("d MMM", Locale.getDefault());
                SimpleDateFormat fmtFull = new SimpleDateFormat("EEE, d MMM \u00b7 h:mm a", Locale.getDefault());
                long now = System.currentTimeMillis() - 6 * 3600_000L;
                List<Fixture> upcoming = new ArrayList<>();
                List<Fixture> allRaces = new ArrayList<>();

                for (int i = 0; i < cal.length(); i++) {
                    JSONObject r = cal.optJSONObject(i);
                    if (r == null) continue;
                    String label = cleanGpName(r.optString("label", ""));
                    if (TextUtils.isEmpty(label)) continue;
                    Fixture f = new Fixture();
                    f.isRace = true;
                    f.teamName = sel.teamName;
                    f.teamLogo = sel.teamLogo;
                    f.opponent = label;
                    f.league = "Formula 1";
                    f.leagueShort = "F1";
                    Date start = parseIso(r.optString("startDate", ""));
                    Date end = parseIso(r.optString("endDate", ""));
                    if (start != null) {
                        f.dateMs = start.getTime();
                        f.dateLabel = fmtShortDate.format(start);
                        f.fullDateLabel = fmtFull.format(start);
                        long checkMs = end != null ? end.getTime() : start.getTime();
                        if (start.getTime() <= System.currentTimeMillis() && checkMs >= System.currentTimeMillis()) f.live = true;
                        if (checkMs >= now) upcoming.add(f);
                    }
                    allRaces.add(f);
                }
                if (!upcoming.isEmpty()) {
                    d.calendar.addAll(upcoming);
                } else if (!allRaces.isEmpty()) {
                    // Season finished: show final races in reverse so calendar stays informative
                    for (int i = allRaces.size() - 1; i >= Math.max(0, allRaces.size() - 10); i--) {
                        d.calendar.add(allRaces.get(i));
                    }
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "f1 calendar", t);
        }
    }

    // ------------------------------------------------------------------ MotoGP (Official Pulselive API)

    private static void fetchMotoGp(Context app, League lg, Data d, Selection sel) {
        try {
            JSONArray seasons = new JSONArray(Http.get("https://api.motogp.pulselive.com/motogp/v1/results/seasons"));
            if (seasons.length() == 0) return;

            int calYear = 0;
            List<String> seasonIds = new ArrayList<>();
            for (int i = 0; i < Math.min(3, seasons.length()); i++) {
                JSONObject s = seasons.optJSONObject(i);
                if (s == null) continue;
                int yr = s.optInt("year", 0);
                if (calYear == 0 || s.optBoolean("current", false)) calYear = yr;
                String id = s.optString("id", "");
                if (!TextUtils.isEmpty(id)) seasonIds.add(id);
            }

            // Pick the most recent season that actually has standings data (handles pre-season cleanly!)
            String wantCat = "moto2".equals(lg.slug) ? "moto2" : ("moto3".equals(lg.slug) ? "moto3" : "motogp");
            for (String sId : seasonIds) {
                JSONArray cats = new JSONArray(Http.get("https://api.motogp.pulselive.com/motogp/v1/results/categories?seasonUuid=" + sId));
                String catId = null;
                for (int i = 0; i < cats.length(); i++) {
                    JSONObject cObj = cats.optJSONObject(i);
                    if (cObj == null) continue;
                    String nm = cObj.optString("name", "").toLowerCase(Locale.ROOT);
                    if (nm.startsWith(wantCat)) { catId = cObj.optString("id", ""); break; }
                }
                if (TextUtils.isEmpty(catId)) continue;

                JSONObject riderRoot = null;
                JSONObject teamRoot = null;
                try {
                    riderRoot = new JSONObject(Http.get("https://api.motogp.pulselive.com/motogp/v2/results/world-standings?type=rider&season=" + sId + "&category=" + catId));
                } catch (Throwable ignored) {}
                try {
                    teamRoot = new JSONObject(Http.get("https://api.motogp.pulselive.com/motogp/v2/results/world-standings?type=team&season=" + sId + "&category=" + catId));
                } catch (Throwable ignored) {}

                JSONArray riders = riderRoot != null ? riderRoot.optJSONArray("rider") : null;
                JSONArray teamsArr = teamRoot != null ? teamRoot.optJSONArray("team") : null;
                if ((riders == null || riders.length() == 0) && (teamsArr == null || teamsArr.length() == 0)) continue;

                // Teams Table (primary)
                if (teamsArr != null) {
                    for (int i = 0; i < teamsArr.length(); i++) {
                        JSONObject t = teamsArr.optJSONObject(i);
                        if (t == null) continue;
                        Standing s = new Standing();
                        s.rank = t.optInt("position", i + 1);
                        s.teamId = t.optString("id", String.valueOf(i));
                        s.name = t.optString("team", "");
                        s.col1 = "-";
                        s.col2 = "-";
                        s.col3 = String.valueOf(t.optInt("points", 0));
                        if (!TextUtils.isEmpty(s.name)) {
                            d.primaryTable.add(s);
                            d.teams.add(new Team(s.teamId, s.name, null));
                        }
                    }
                }
                ensureTeamSelected(app, sel, d.teams, lg);
                markSelected(d.primaryTable, sel);

                // Riders Table (secondary)
                if (riders != null) {
                    for (int i = 0; i < riders.length(); i++) {
                        JSONObject r = riders.optJSONObject(i);
                        if (r == null) continue;
                        JSONObject rInfo = r.optJSONObject("rider");
                        String rName = rInfo != null ? rInfo.optString("full_name", "") : "";
                        String rTeam = r.optString("team_name", "");
                        if (TextUtils.isEmpty(rName)) continue;
                        Standing s = new Standing();
                        s.rank = r.optInt("position", i + 1);
                        s.teamId = rInfo != null ? rInfo.optString("id", "") : "";
                        s.name = rName;
                        s.isSelected = matchesTeam(sel, "", rTeam);
                        s.col1 = String.valueOf(r.optInt("race_wins", 0));
                        s.col2 = String.valueOf(r.optInt("podiums", 0));
                        s.col3 = String.valueOf(r.optInt("points", 0));
                        d.secondaryTable.add(s);
                    }
                }
                break;
            }

            // Race Calendar from official MotoGP events endpoint
            if (calYear > 0) {
                fetchMotoGpCalendar(calYear, lg, sel, d.calendar);
                if (d.calendar.isEmpty()) fetchMotoGpCalendar(calYear - 1, lg, sel, d.calendar);
            }
        } catch (Throwable t) {
            Log.w(TAG, "motogp", t);
        }
    }

    private static void fetchMotoGpCalendar(int year, League lg, Selection sel, List<Fixture> out) {
        try {
            JSONArray evs = new JSONArray(Http.get("https://api.motogp.pulselive.com/motogp/v1/events?seasonYear=" + year));
            SimpleDateFormat fmtShortDate = new SimpleDateFormat("d MMM", Locale.getDefault());
            SimpleDateFormat fmtFull = new SimpleDateFormat("EEE, d MMM", Locale.getDefault());
            long now = System.currentTimeMillis() - 24 * 3600_000L;
            List<Fixture> upcoming = new ArrayList<>();
            List<Fixture> allGps = new ArrayList<>();

            for (int i = 0; i < evs.length(); i++) {
                JSONObject e = evs.optJSONObject(i);
                if (e == null) continue;
                String rawName = e.optString("name", "");
                if (TextUtils.isEmpty(rawName) || rawName.toUpperCase(Locale.ROOT).contains("TEST")) continue;
                Fixture f = new Fixture();
                f.isRace = true;
                f.id = e.optString("id", "");
                f.teamName = sel.teamName;
                f.opponent = toTitleCase(cleanGpName(rawName));
                f.league = lg.name + " " + year;
                f.leagueShort = lg.name;
                JSONObject circ = e.optJSONObject("circuit");
                if (circ != null) {
                    String cn = circ.optString("name", "");
                    String ct = circ.optString("country", "");
                    f.venue = !TextUtils.isEmpty(cn) && !TextUtils.isEmpty(ct) ? cn + ", " + ct : (!TextUtils.isEmpty(cn) ? cn : ct);
                }
                Date dt = parseIso(e.optString("date_start", ""));
                if (dt != null) {
                    f.dateMs = dt.getTime();
                    f.dateLabel = fmtShortDate.format(dt);
                    f.fullDateLabel = fmtFull.format(dt);
                    if (dt.getTime() >= now) upcoming.add(f);
                }
                allGps.add(f);
            }
            if (!upcoming.isEmpty()) out.addAll(upcoming);
            else out.addAll(allGps);
        } catch (Throwable ignored) {}
    }

    // ------------------------------------------------------------------ Football

    private static void fetchFootballSchedule(Selection sel, List<Fixture> out) {
        if (TextUtils.isEmpty(sel.teamId)) return;
        String url = "https://site.api.espn.com/apis/site/v2/sports/soccer/all/teams/" + sel.teamId + "/schedule?fixture=true";
        parseEspnSchedule(url, sel, out, true);
    }

    private static void fetchFootballStandings(String url, List<Standing> out, List<Team> teamsOut, Selection sel) {
        try {
            JSONObject root = new JSONObject(Http.get(url));
            JSONArray children = root.optJSONArray("children");
            if (children == null || children.length() == 0) return;
            JSONObject standings = children.optJSONObject(0).optJSONObject("standings");
            if (standings == null) return;
            JSONArray entries = standings.optJSONArray("entries");
            if (entries == null) return;

            for (int i = 0; i < entries.length(); i++) {
                JSONObject e = entries.optJSONObject(i);
                if (e == null) continue;
                JSONObject tObj = e.optJSONObject("team");
                if (tObj == null) continue;
                Standing s = new Standing();
                s.teamId = tObj.optString("id", "");
                s.name = tObj.optString("shortDisplayName", tObj.optString("displayName", ""));
                s.logo = firstLogo(tObj);
                s.isSelected = matchesTeam(sel, s.teamId, s.name);
                s.rank = i + 1;
                s.col1 = "-"; s.col2 = "-"; s.col3 = "-";
                JSONArray stats = e.optJSONArray("stats");
                if (stats != null) {
                    for (int k = 0; k < stats.length(); k++) {
                        JSONObject st = stats.optJSONObject(k);
                        if (st == null) continue;
                        String n = st.optString("name", "");
                        String v = st.optString("displayValue", "");
                        if ("rank".equals(n)) {
                            try { s.rank = Integer.parseInt(v); } catch (Throwable ignored) {}
                        } else if ("gamesPlayed".equals(n)) s.col1 = v;
                        else if ("pointDifferential".equals(n)) s.col2 = v;
                        else if ("points".equals(n)) s.col3 = v;
                    }
                }
                out.add(s);
                if (teamsOut != null) teamsOut.add(new Team(s.teamId, s.name, s.logo));
            }
        } catch (Throwable t) {
            Log.w(TAG, "football standings " + url, t);
        }
    }

    // ------------------------------------------------------------------ Basketball

    private static void fetchBasketballStandings(League lg, Data d, Selection sel) {
        String url = "https://site.api.espn.com/apis/v2/sports/basketball/" + lg.slug + "/standings";
        try {
            JSONObject root = new JSONObject(Http.get(url));
            JSONArray children = root.optJSONArray("children");
            if (children == null || children.length() == 0) {
                d.primaryTableTitle = lg.name + " Table";
                d.secondaryTableTitle = lg.name + " Conf. 2";
                return;
            }
            Set<String> seenIds = new HashSet<>();
            for (int cIdx = 0; cIdx < children.length(); cIdx++) {
                JSONObject child = children.optJSONObject(cIdx);
                if (child == null) continue;
                String cname = child.optString("shortName", child.optString("name", lg.name));
                if (cIdx == 0) d.primaryTableTitle = shortConfTitle(lg.name, cname);
                else if (cIdx == 1) d.secondaryTableTitle = shortConfTitle(lg.name, cname);

                JSONObject stObj = child.optJSONObject("standings");
                JSONArray entries = stObj != null ? stObj.optJSONArray("entries") : null;
                if (entries == null) continue;

                List<Standing> target = cIdx == 0 ? d.primaryTable : (cIdx == 1 ? d.secondaryTable : null);
                for (int i = 0; i < entries.length(); i++) {
                    JSONObject e = entries.optJSONObject(i);
                    if (e == null) continue;
                    JSONObject tObj = e.optJSONObject("team");
                    if (tObj == null) continue;
                    Standing s = new Standing();
                    s.teamId = tObj.optString("id", "");
                    s.name = tObj.optString("shortDisplayName", tObj.optString("displayName", ""));
                    s.logo = firstLogo(tObj);
                    s.isSelected = matchesTeam(sel, s.teamId, s.name);
                    s.rank = i + 1;
                    s.col1 = "-"; s.col2 = "-"; s.col3 = "-";
                    JSONArray stats = e.optJSONArray("stats");
                    if (stats != null) {
                        for (int k = 0; k < stats.length(); k++) {
                            JSONObject st = stats.optJSONObject(k);
                            if (st == null) continue;
                            String n = st.optString("name", "");
                            String v = st.optString("displayValue", "");
                            if ("playoffSeed".equals(n) || "rank".equals(n)) {
                                try { s.rank = Integer.parseInt(v); } catch (Throwable ignored) {}
                            } else if ("wins".equals(n)) s.col1 = v;
                            else if ("losses".equals(n)) s.col2 = v;
                            else if ("winPercent".equals(n)) s.col3 = v;
                        }
                    }
                    if (target != null) target.add(s);
                    if (seenIds.add(s.teamId) && d.teams.size() < 40) {
                        d.teams.add(new Team(s.teamId, tObj.optString("displayName", s.name), s.logo));
                    }
                }
            }
            if (children.length() < 2) d.secondaryTableTitle = lg.name + " Standings";
        } catch (Throwable t) {
            Log.w(TAG, "basketball standings " + url, t);
            d.primaryTableTitle = lg.name + " Table";
            d.secondaryTableTitle = lg.name + " West";
        }
    }

    private static void fetchBasketballSchedule(League lg, Selection sel, List<Fixture> out) {
        if (TextUtils.isEmpty(sel.teamId)) return;
        String url = "https://site.api.espn.com/apis/site/v2/sports/basketball/" + lg.slug + "/teams/" + sel.teamId + "/schedule";
        parseEspnSchedule(url, sel, out, false);
    }

    private static String shortConfTitle(String lg, String conf) {
        if (TextUtils.isEmpty(conf)) return lg + " Table";
        String c = conf.replace("Conference", "").trim();
        if (c.toLowerCase(Locale.ROOT).contains(lg.toLowerCase(Locale.ROOT))) return c;
        return lg + " " + c;
    }

    // ------------------------------------------------------------------ Cricket

    private static void fetchCricketStandings(String url, List<Standing> out, List<Team> teamsOut, Selection sel) {
        try {
            JSONObject root = new JSONObject(Http.get(url));
            JSONArray children = root.optJSONArray("children");
            if (children == null || children.length() == 0) return;
            JSONObject stObj = children.optJSONObject(0).optJSONObject("standings");
            if (stObj == null) return;
            JSONArray entries = stObj.optJSONArray("entries");
            if (entries == null) return;
            for (int i = 0; i < entries.length(); i++) {
                JSONObject e = entries.optJSONObject(i);
                if (e == null) continue;
                JSONObject tObj = e.optJSONObject("team");
                if (tObj == null) continue;
                Standing s = new Standing();
                s.teamId = tObj.optString("id", "");
                s.name = tObj.optString("displayName", tObj.optString("shortDisplayName", ""));
                s.logo = firstLogo(tObj);
                s.isSelected = matchesTeam(sel, s.teamId, s.name);
                s.rank = i + 1;
                s.col1 = "-"; s.col2 = "-"; s.col3 = "-";
                JSONArray stats = e.optJSONArray("stats");
                if (stats != null) {
                    for (int k = 0; k < stats.length(); k++) {
                        JSONObject st = stats.optJSONObject(k);
                        if (st == null) continue;
                        String n = st.optString("name", "");
                        String v = st.optString("displayValue", "");
                        if ("rank".equals(n)) {
                            try { s.rank = Integer.parseInt(v); } catch (Throwable ignored) {}
                        } else if ("matchesPlayed".equals(n)) s.col1 = v;
                        else if ("matchesWon".equals(n)) s.col2 = v;
                        else if ("matchPoints".equals(n) || "points".equals(n)) s.col3 = v;
                    }
                }
                out.add(s);
                if (teamsOut != null) teamsOut.add(new Team(s.teamId, s.name, s.logo));
            }
        } catch (Throwable t) {
            Log.w(TAG, "cricket standings " + url, t);
        }
    }

    private static void fetchCricketSchedule(League lg, Selection sel, List<Fixture> out) {
        List<Fixture> teamMatches = new ArrayList<>();
        List<Fixture> leagueMatches = new ArrayList<>();
        Set<String> seen = new HashSet<>();

        parseCricketEvents("https://site.web.api.espn.com/apis/site/v2/sports/cricket/" + lg.slug + "/scoreboard",
                lg.name, sel, teamMatches, leagueMatches, seen);

        try {
            JSONObject root = new JSONObject(Http.get("https://site.web.api.espn.com/apis/site/v2/sports/cricket/scorepanel"));
            JSONArray scores = root.optJSONArray("scores");
            if (scores != null) {
                for (int i = 0; i < scores.length(); i++) {
                    JSONObject sc = scores.optJSONObject(i);
                    if (sc == null) continue;
                    JSONArray lgs = sc.optJSONArray("leagues");
                    String lgName = (lgs != null && lgs.length() > 0) ? lgs.optJSONObject(0).optString("name", "Cricket") : "Cricket";
                    JSONArray evs = sc.optJSONArray("events");
                    collectCricketArray(evs, lgName, sel, teamMatches, leagueMatches, seen);
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "cricket scorepanel", t);
        }

        out.addAll(teamMatches);
        if (out.size() < 6) {
            for (Fixture f : leagueMatches) {
                if (out.size() >= 10) break;
                out.add(f);
            }
        }
    }

    private static void parseCricketEvents(String url, String defLeague, Selection sel,
                                           List<Fixture> teamMatches, List<Fixture> leagueMatches, Set<String> seen) {
        try {
            JSONObject root = new JSONObject(Http.get(url));
            collectCricketArray(root.optJSONArray("events"), defLeague, sel, teamMatches, leagueMatches, seen);
        } catch (Throwable ignored) {}
    }

    private static void collectCricketArray(JSONArray evs, String lgName, Selection sel,
                                            List<Fixture> teamMatches, List<Fixture> leagueMatches, Set<String> seen) {
        if (evs == null) return;
        SimpleDateFormat fmtShortDate = new SimpleDateFormat("d MMM", Locale.getDefault());
        SimpleDateFormat fmtShortTime = new SimpleDateFormat("h:mm a", Locale.getDefault());
        SimpleDateFormat fmtFull = new SimpleDateFormat("EEE, d MMM \u00b7 h:mm a", Locale.getDefault());

        for (int i = 0; i < evs.length(); i++) {
            JSONObject e = evs.optJSONObject(i);
            if (e == null) continue;
            String eid = e.optString("id", "");
            if (!TextUtils.isEmpty(eid) && !seen.add(eid)) continue;
            JSONArray comps = e.optJSONArray("competitions");
            JSONObject comp = comps != null && comps.length() > 0 ? comps.optJSONObject(0) : null;
            if (comp == null) continue;
            JSONObject st = comp.optJSONObject("status");
            JSONObject stType = st != null ? st.optJSONObject("type") : null;
            String state = stType != null ? stType.optString("state", "pre") : "pre";
            if ("post".equals(state)) continue;

            JSONArray teams = comp.optJSONArray("competitors");
            if (teams == null || teams.length() < 2) continue;

            JSONObject c0 = teams.optJSONObject(0);
            JSONObject c1 = teams.optJSONObject(1);
            JSONObject t0 = c0 != null ? c0.optJSONObject("team") : null;
            JSONObject t1 = c1 != null ? c1.optJSONObject("team") : null;
            if (t0 == null || t1 == null) continue;

            String id0 = t0.optString("id", ""), n0 = t0.optString("displayName", t0.optString("shortDisplayName", ""));
            String id1 = t1.optString("id", ""), n1 = t1.optString("displayName", t1.optString("shortDisplayName", ""));
            String l0 = firstLogo(t0), l1 = firstLogo(t1);
            boolean m0 = matchesTeam(sel, id0, n0);
            boolean m1 = matchesTeam(sel, id1, n1);

            Fixture f = new Fixture();
            f.id = eid;
            f.live = "in".equals(state);
            f.league = cleanLeague(lgName);
            f.leagueShort = shortLeague(f.league);
            JSONObject venue = comp.optJSONObject("venue");
            if (venue != null) f.venue = venue.optString("fullName", "");

            if (m1 && !m0) {
                f.teamName = n1; f.teamLogo = l1;
                f.opponent = n0; f.opponentLogo = l0;
                f.home = "home".equalsIgnoreCase(c1.optString("homeAway", ""));
            } else {
                f.teamName = n0; f.teamLogo = l0;
                f.opponent = n1; f.opponentLogo = l1;
                f.home = "home".equalsIgnoreCase(c0.optString("homeAway", ""));
            }
            Date dt = parseIso(e.optString("date", ""));
            if (dt != null) {
                f.dateMs = dt.getTime();
                f.dateLabel = fmtShortDate.format(dt);
                f.timeLabel = fmtShortTime.format(dt).toLowerCase(Locale.ROOT);
                f.fullDateLabel = fmtFull.format(dt);
            }
            if (m0 || m1) teamMatches.add(f);
            else leagueMatches.add(f);
        }
    }

    // ------------------------------------------------------------------ Shared ESPN schedule parser

    private static void parseEspnSchedule(String url, Selection sel, List<Fixture> out, boolean soccer) {
        try {
            JSONObject root = new JSONObject(Http.get(url));
            JSONArray evs = root.optJSONArray("events");
            if (evs == null) return;

            SimpleDateFormat fmtShortDate = new SimpleDateFormat("d MMM", Locale.getDefault());
            SimpleDateFormat fmtShortTime = new SimpleDateFormat("h:mm a", Locale.getDefault());
            SimpleDateFormat fmtFull = new SimpleDateFormat("EEE, d MMM \u00b7 h:mm a", Locale.getDefault());

            for (int i = 0; i < evs.length(); i++) {
                JSONObject e = evs.optJSONObject(i);
                if (e == null) continue;
                JSONArray comps = e.optJSONArray("competitions");
                JSONObject comp = comps != null && comps.length() > 0 ? comps.optJSONObject(0) : null;
                if (comp == null) continue;
                JSONObject st = comp.optJSONObject("status");
                JSONObject stType = st != null ? st.optJSONObject("type") : null;
                String state = stType != null ? stType.optString("state", "pre") : "pre";
                if ("post".equals(state)) continue;

                Fixture f = new Fixture();
                f.id = e.optString("id", "");
                f.live = "in".equals(state);
                f.teamName = sel.teamName;
                f.teamLogo = sel.teamLogo;

                JSONObject lg = e.optJSONObject("league");
                String lgName = lg != null ? lg.optString("name", "") : "";
                if (TextUtils.isEmpty(lgName)) {
                    JSONObject seasonType = e.optJSONObject("seasonType");
                    lgName = seasonType != null ? seasonType.optString("name", "") : "";
                }
                if (TextUtils.isEmpty(lgName)) lgName = findLeague(sel.sport, sel.leagueSlug).name;
                f.league = cleanLeague(lgName);
                f.leagueShort = shortLeague(f.league);

                JSONObject venue = comp.optJSONObject("venue");
                if (venue != null) f.venue = venue.optString("fullName", "");

                JSONArray teams = comp.optJSONArray("competitors");
                if (teams != null) {
                    for (int k = 0; k < teams.length(); k++) {
                        JSONObject tm = teams.optJSONObject(k);
                        if (tm == null) continue;
                        JSONObject tObj = tm.optJSONObject("team");
                        if (tObj == null) continue;
                        String tid = tObj.optString("id", "");
                        String tname = tObj.optString("shortDisplayName", tObj.optString("displayName", ""));
                        if (matchesTeam(sel, tid, tname)) {
                            f.home = "home".equalsIgnoreCase(tm.optString("homeAway", ""));
                            if (TextUtils.isEmpty(f.teamLogo)) f.teamLogo = firstLogo(tObj);
                        } else {
                            f.opponent = tname;
                            f.opponentLogo = firstLogo(tObj);
                        }
                    }
                }
                if (TextUtils.isEmpty(f.opponent)) continue;

                Date dt = parseIso(e.optString("date", ""));
                if (dt != null) {
                    f.dateMs = dt.getTime();
                    f.dateLabel = fmtShortDate.format(dt);
                    f.timeLabel = fmtShortTime.format(dt).toLowerCase(Locale.ROOT);
                    f.fullDateLabel = fmtFull.format(dt);
                }
                out.add(f);
            }
        } catch (Throwable t) {
            Log.w(TAG, "schedule " + url, t);
        }
    }

    // ------------------------------------------------------------------ Automatic Hero Background Collector

    private static String resolveHeroBackground(Context app, Selection sel) {
        if (sel.isDefaultRealMadrid()) return ASSET_RM_BG;
        if (TextUtils.isEmpty(sel.teamName)) return null;

        String prefKey = "sp_bg_" + sel.sport + "_" + sel.teamName.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_");
        SharedPreferences p = U.prefs(app);
        String savedUrl = p.getString(prefKey, null);
        if (!TextUtils.isEmpty(savedUrl)) return savedUrl;

        // Tier 1: TheSportsDB HD Team Fanart / Stadium / Banner (free public key 123)
        String query = sel.teamName;
        if (SPORT_F1.equals(sel.sport) && "Ferrari".equalsIgnoreCase(query)) query = "Scuderia Ferrari";
        String url = fetchSportsDbBackground(query, sel.sport);

        // Tier 2: Wikipedia / Wikimedia Commons HD landscape stadium / car / bike photo fallback
        if (TextUtils.isEmpty(url)) {
            url = fetchWikiBackground(sel.teamName, sel.sport);
        }

        if (!TextUtils.isEmpty(url)) {
            p.edit().putString(prefKey, url).apply();
        }
        return url;
    }

    private static String fetchSportsDbBackground(String teamName, String sport) {
        try {
            String q = URLEncoder.encode(teamName, "UTF-8");
            JSONObject root = new JSONObject(Http.get("https://www.thesportsdb.com/api/v1/json/123/searchteams.php?t=" + q));
            JSONArray teams = root.optJSONArray("teams");
            if (teams == null || teams.length() == 0) return null;

            String wantSport = SPORT_BASKETBALL.equals(sport) ? "basketball"
                    : SPORT_CRICKET.equals(sport) ? "cricket"
                    : isMotorsport(sport) ? "motorsport" : "soccer";

            JSONObject best = null;
            for (int i = 0; i < teams.length(); i++) {
                JSONObject t = teams.optJSONObject(i);
                if (t == null) continue;
                String s = t.optString("strSport", "").toLowerCase(Locale.ROOT);
                boolean sportMatch = s.contains(wantSport);
                String img = pickSportsDbImg(t);
                if (sportMatch && !TextUtils.isEmpty(img)) return img;
                if (best == null && !TextUtils.isEmpty(img)) best = t;
            }
            return best != null ? pickSportsDbImg(best) : null;
        } catch (Throwable t) {
            Log.w(TAG, "thesportsdb bg " + teamName, t);
            return null;
        }
    }

    private static String pickSportsDbImg(JSONObject t) {
        String[] fields = {"strFanart1", "strFanart2", "strFanart3", "strFanart4", "strStadiumThumb", "strBanner"};
        for (String f : fields) {
            String v = t.optString(f, "");
            if (!TextUtils.isEmpty(v) && !"null".equalsIgnoreCase(v) && v.startsWith("http")) return v;
        }
        return null;
    }

    private static String fetchWikiBackground(String teamName, String sport) {
        try {
            String hint = SPORT_CRICKET.equals(sport) ? " cricket team"
                    : SPORT_BASKETBALL.equals(sport) ? " basketball arena"
                    : SPORT_F1.equals(sport) ? " Formula One"
                    : SPORT_MOTOGP.equals(sport) ? " MotoGP"
                    : " football stadium";
            String q = URLEncoder.encode(teamName + hint, "UTF-8");
            String url = "https://en.wikipedia.org/w/api.php?action=query&generator=search&gsrsearch=" + q
                    + "&gsrlimit=4&prop=pageimages&piprop=original&format=json";
            JSONObject root = new JSONObject(Http.get(url));
            JSONObject query = root.optJSONObject("query");
            JSONObject pages = query != null ? query.optJSONObject("pages") : null;
            if (pages == null) return null;

            Iterator<String> it = pages.keys();
            while (it.hasNext()) {
                JSONObject pg = pages.optJSONObject(it.next());
                JSONObject orig = pg != null ? pg.optJSONObject("original") : null;
                if (orig == null) continue;
                String src = orig.optString("source", "");
                int w = orig.optInt("width", 0), h = orig.optInt("height", 0);
                String low = src.toLowerCase(Locale.ROOT);
                if (w >= 600 && w > h && (low.endsWith(".jpg") || low.endsWith(".jpeg") || low.endsWith(".png"))) {
                    return src;
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    // ------------------------------------------------------------------ Helpers

    private static String firstLogo(JSONObject tObj) {
        if (tObj == null) return null;
        JSONArray logos = tObj.optJSONArray("logos");
        if (logos != null && logos.length() > 0) {
            String h = logos.optJSONObject(0).optString("href", null);
            if (!TextUtils.isEmpty(h)) return h;
        }
        String direct = tObj.optString("logo", null);
        return TextUtils.isEmpty(direct) ? null : direct;
    }

    private static Date parseIso(String ds) {
        if (TextUtils.isEmpty(ds)) return null;
        // Strip timezone offset like +01:00 -> Z if present for simple parsing
        String norm = ds.replaceFirst("([+-]\\d\\d):(\\d\\d)$", "$1$2");
        String[] pats = {
                "yyyy-MM-dd'T'HH:mm'Z'",
                "yyyy-MM-dd'T'HH:mm:ss'Z'",
                "yyyy-MM-dd'T'HH:mm:ssZ",
                "yyyy-MM-dd"
        };
        for (String p : pats) {
            try {
                SimpleDateFormat df = new SimpleDateFormat(p, Locale.US);
                if (p.endsWith("'Z'")) df.setTimeZone(TimeZone.getTimeZone("UTC"));
                return df.parse(norm);
            } catch (Throwable ignored) {}
        }
        return null;
    }

    private static String cleanGpName(String s) {
        if (s == null) return "";
        // Remove common title sponsors for a crisp Grand Prix name on TV
        String out = s.replaceFirst("(?i)^(Qatar Airways|Heineken|Aramco|Gulf Air|STC|Crypto\\.com|Lenovo|MSC Cruises|Pirelli|AWS|Tag Heuer|Singapore Airlines|Etihad Airways|Motul|Red Bull|Monster Energy|Michelin|Liqui Moly|Gran Premio)\\s+", "");
        return out.trim();
    }

    private static String toTitleCase(String s) {
        if (TextUtils.isEmpty(s)) return "";
        String[] parts = s.toLowerCase(Locale.ROOT).split("\\s+");
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            if ("of".equals(p) || "de".equals(p) || "del".equals(p)) sb.append(p);
            else if ("gp".equals(p)) sb.append("GP");
            else sb.append(Character.toUpperCase(p.charAt(0))).append(p.substring(1));
        }
        return sb.toString();
    }

    private static String cleanLeague(String s) {
        if (s == null) return "";
        String l = s.toLowerCase(Locale.ROOT);
        if (l.contains("champions league")) return "UEFA Champions League";
        if (l.contains("laliga")) return "LaLiga";
        if (l.contains("premier league")) return "Premier League";
        if (l.contains("serie a")) return "Serie A";
        if (l.contains("bundesliga")) return "Bundesliga";
        if (l.contains("ligue 1")) return "Ligue 1";
        if (l.contains("copa del rey")) return "Copa del Rey";
        if (l.contains("fa cup")) return "FA Cup";
        if (l.contains("regular season")) return "Regular Season";
        return s.trim();
    }

    private static String shortLeague(String s) {
        if (s == null) return "";
        String l = s.toLowerCase(Locale.ROOT);
        if (l.contains("champions")) return "UCL";
        if (l.contains("laliga")) return "LaLiga";
        if (l.contains("premier")) return "EPL";
        if (l.contains("serie a")) return "Serie A";
        if (l.contains("bundesliga")) return "Bundes";
        if (l.contains("ligue 1")) return "Ligue 1";
        if (l.contains("copa")) return "Copa";
        if (l.contains("regular")) return "NBA";
        if (l.contains("big bash")) return "BBL";
        if (l.contains("test")) return "Test";
        if (l.contains("t20")) return "T20";
        if (l.contains("odi")) return "ODI";
        if (l.contains("formula")) return "F1";
        if (l.contains("motogp")) return "MotoGP";
        return s.length() > 8 ? s.substring(0, 8) : s;
    }
}
