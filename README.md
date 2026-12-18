# BeyondtheHorizon - Home Kit

> **A customized fork of [`jyotiprakash101/horizon-home-kit`](https://github.com/jyotiprakash101/horizon-home-kit)** — an ad-free, Veil-inspired Android TV & Google TV launcher built around **Nuvio**, upgraded with **BetterPosters** artwork & slideshow screensaver, **Gaussian Blur / Apple Liquid Glass** pills, a dedicated **Multi-Sport Hub** (Football, Cricket, Basketball, F1 & MotoGP), **The Buzz** YouTube feed, **AI Recommendations**, **Region-aware Streaming Service hubs**, a **System-Wide Night Filter & Brightness controller**, and an **Auto-Hiding Top Bar**.

Works on **Google Chromecast with Google TV**, **Sony Bravia (Android TV / Google TV)**, projectors, and any **Android TV 9+ (API 28+)** device (32-bit `armeabi-v7a` and 64-bit `arm64-v8a`).

---

## Screenshots

### Home — Page 1: Continue Watching & Minimalist Top Bar
Full-bleed backdrop enriched via [`StrayBer/nuvio-better-posters-addon`](https://github.com/StrayBer/nuvio-better-posters-addon) with official transparent PNG title logos, progress bar, and an auto-hiding top bar (profile pill, **Sports Hub** logo pill, clock & weather, and 5 compact round icon buttons: Trash/Memory, Shield/NextDNS, Moon/Night Filter, Wi-Fi, Settings).

![Home Page 1 - Continue Watching](screenshots/01-home-continue.png)

### Home — Page 2: Streaming Services, Apps & AI Recommendations
100% Gaussian-blurred backdrop from Page 1 housing your Streaming Services (`TV Guide`, Netflix, Apple TV+, Prime Video, etc.), pinned Apps + All Apps, and 3-up widescreen **AI Recommendations** tailored from your Continue Watching history via TMDB — all with pulsating theme-colored outer glow rings.

![Home Page 2 - Streaming Services, Apps & AI Picks](screenshots/02-home-page2.png)

### Dedicated Sports Hub (Page 1 & Page 2)
Opened directly from the **Sports Hub** pill in the Home top bar with full Back navigation:
- **Sports Hero**: Switch between **Football, Cricket, Basketball, F1, and MotoGP**, choose from the **Top 5 Leagues / Championships**, and pick **My Team** (defaults to **Real Madrid**; all other teams automatically fetch HD fanart/stadium backgrounds from TheSportsDB & Wikimedia).
- **Standings, Live Matches & The Buzz**: Bold **Standings** heading with 3 glass-pill columns (**Match/Race Calendar**, **Primary Standings**, **Secondary Standings**), live & upcoming **Sports Hub** matches opening in Nuvio, and **The Buzz** (latest YouTube news & highlights for your team).

![Home Page 3 - Sports Hub Hero](screenshots/03-sports-hero.png)

### Home — Page 4: Match / Race Calendar, Standings Tables & Live Sports Hub
Side-by-side glass columns for **Match/Race Calendar**, **Primary Standings** (e.g., LaLiga / Premier League / NBA East / F1 Constructors / MotoGP Teams), and **Secondary Standings** (e.g., UCL / NBA West / F1 Drivers / MotoGP Riders), plus live & upcoming **Sports Hub** matches opening directly in Nuvio.

![Home Page 4 - Match Calendar, Standings & Live Sports Hub](screenshots/04-sports-tables.png)

### All Screens

| | |
|---|---|
| ![Streaming Service Page](screenshots/05-streaming-service.png)<br>**Streaming Service Hub** — Top-right Region Selector (`U.S`, `U.K`, `India`, `South Korea`) with 8 live rows (Top 10 Movies, Top 10 Series, New Series, New Movies, Top Rated, Documentaries, Reality Shows, Regional) | ![Night Filter & Brightness](screenshots/06-night-filter.png)<br>**System-Wide Night Filter & Brightness** — Twilight-style Warm Yellow blue-light filter, Black dimmer, and system brightness applied across all apps |
| ![All Apps](screenshots/07-all-apps.png)<br>**All Apps** — Categorized app banners (Watch / Play / Listen / Tools), unified top bar pills, and long-press Pin / Hide / Show on Home | ![Settings](screenshots/08-settings.png)<br>**Personalized Settings** — `Welcome <your name>`, theme picker, and `Auto hide top bar after 3 seconds` toggle |

### BetterPosters Slideshow Screensaver
Full-screen 10-second slideshow (`HorizonDream` Android TV `DreamService` + idle Ambient mode) powered by [`StrayBer/nuvio-better-posters-addon`](https://github.com/StrayBer/nuvio-better-posters-addon) with HD poster backdrops, official PNG title logos, Ken Burns zoom, and a progressive bottom Gaussian blur.

![Custom Screensaver](screenshots/09-screensaver.png)

---

## What's New in This Fork (`v3.18`)

- **Gaussian Blur & Apple Liquid Glass Selector** (`Settings → LOOK → Pill & button style`): Switch live between borderless 100% heavy **Gaussian blur** and Apple-style **Liquid Glass** (optical refraction, specular sheen, prismatic catchlight rim), with theme-colored focus fills and pulsating theme-colored **outer glow** rings on all cards.
- **BetterPosters Integration & 10s Slideshow Screensaver** (`BetterPosters.java`, `PosterScreensaverView.java`, `HorizonDream.java`): Upgrades Home Continue Watching backdrops & logos from `nuvio-better-posters-addon`, and powers a lightweight 10-second screensaver slideshow with bottom Gaussian blur.
- **2-Page Fade-Deck Home + Dedicated `SportsHubActivity`** (`HomeActivity.java`, `SportsHubActivity.java`): Home is a clean 2-page fade-in/fade-out deck; the top-bar **Sports Hub** pill launches the dedicated 2-page Sports experience with Back navigation.
- **Multi-Sport Engine & The Buzz** (`RealMadrid.java`, `SportsHub.java`, `TeamBuzz.java`): Supports **Football**, **Cricket**, **Basketball**, **Formula 1**, and **MotoGP**, with **Standings** tables, live **Sports Hub** streams in Nuvio, and **The Buzz** latest YouTube highlights for your selected team.
- **AI Recommendations & Region-Aware Streaming Hubs** (`AiPicks.java`, `ServiceActivity.java`, `Streaming.java`): 3-up widescreen AI Picks plus Streaming Service hubs with Region Selector (`U.S`, `U.K`, `India`, `South Korea`) and 8 curated rows.
- **System-Wide Night Filter & Brightness** (`NightFilter.java`, `HomeButtonService.java`): Moon button in the top bar opens a Twilight-style overlay (Warm Yellow blue-light filter, Black dimmer, and System Brightness) running system-wide across every app.
- **Minimalist Auto-Hiding Top Bar**: Compact round icon buttons for Memory (Trash), NextDNS (Shield), Night Filter (Moon), Wi-Fi, and Settings, plus **`Auto hide top bar after 3 seconds`** and **`Hero black tint`** toggles under Settings → **LOOK**.

---

## How to Install

### Prerequisites
- An **Android TV / Google TV** device running **Android 9 (API 28) or newer** (tested on **Google Chromecast HD — Android 14** and **Sony BRAVIA 4K — Android 12**).
- **ADB** (`platform-tools`) on your PC (or sideload via USB / *Send Files to TV*).
- *(Recommended)* [**Nuvio**](https://nuvio.tv) (`com.nuvio.app`) for deep-linking movies, series, and live sports, and **BitChord TV** (`com.music.bitchord.tv`) for the `♪ Music` button.
- *(Recommended)* A free [**TMDB v3 API key**](https://www.themoviedb.org/settings/api) for title logos, Streaming Service rows, and AI Recommendations.

### Step 1: Get `HorizonHome.apk`
- **Option A (Easiest):** Download the latest `HorizonHome.apk` from [**Releases → latest**](../../releases/latest) (built automatically by GitHub Actions).
- **Option B (Build locally without Gradle):** Requires JDK 17 + Android SDK (`build-tools;34.0.0`, `platforms;android-34`):
  ```bash
  # macOS / Linux
  launcher/build.sh
  ```
  On Windows, compile with `aapt2`, `javac -source 8 -target 8`, `d8`, `zipalign`, and `apksigner` using `launcher/kit.keystore` (password: `horizonkit`).

### Step 2: Connect Your TV via ADB

#### On Google Chromecast / Android TV 11–14 (Wireless Debugging)
1. On TV: **Settings → System → About → Android TV OS build** (press **OK** 7 times to unlock Developer options).
2. Open **Settings → System → Developer options → Wireless debugging → ON**.
3. Select **Pair device with pairing code** and run on your PC:
   ```bash
   adb pair <TV_IP>:<PAIR_PORT>
   adb connect <TV_IP>:<CONNECT_PORT>
   ```

#### On Sony Bravia / Android TV 9–12 (Network / USB Debugging on Port 5555)
1. On TV: **Settings → System → About → Android TV OS build** (press **OK** 7 times).
2. Enable **Developer options → USB debugging**.
3. Find the TV's IP under **Settings → Network & Internet** and run:
   ```bash
   adb connect <TV_IP>:5555
   ```
   Accept the **"Allow USB debugging?"** prompt on the TV screen (tick *Always allow*).

### Step 3: Install & Configure

Replace `<DEV>` with your connected device (`<TV_IP>:5555` or `<TV_IP>:<PORT>`) and `<YOUR_TMDB_KEY>` with your free TMDB v3 API key:

```bash
# 1. Install Horizon Home
adb -s <DEV> install -r -g HorizonHome.apk

# 2. Set Horizon as your default Home launcher (without disabling stock Google TV!)
#    Android 14 / Chromecast:
adb -s <DEV> shell cmd role add-role-holder --user 0 android.app.role.HOME com.horizon.home
#    Android 9-12 / Sony Bravia:
adb -s <DEV> shell cmd package set-home-activity com.horizon.home/.HomeActivity

# 3. Enable Home button interception + System-Wide Night Filter overlay
adb -s <DEV> shell settings put secure enabled_accessibility_services com.horizon.home/com.horizon.home.HomeButtonService
adb -s <DEV> shell settings put secure accessibility_enabled 1
adb -s <DEV> shell appops set com.horizon.home SYSTEM_ALERT_WINDOW allow
adb -s <DEV> shell appops set com.horizon.home WRITE_SETTINGS allow

# 4. Enable the Custom Screensaver
adb -s <DEV> shell settings put secure screensaver_components com.horizon.home/com.horizon.home.HorizonDream
adb -s <DEV> shell settings put secure screensaver_enabled 1

# 5. Launch Horizon Home with your TMDB key & display name
adb -s <DEV> shell am start -n com.horizon.home/.HomeActivity --es tmdb "<YOUR_TMDB_KEY>" --es name "YourName"
```

> **ISP blocking TMDB? (e.g., JioFiber in India)**
> Enable Cloudflare Private DNS on the TV so TMDB posters, logos, and rows load reliably:
> ```bash
> adb -s <DEV> shell settings put global private_dns_specifier one.one.one.one
> adb -s <DEV> shell settings put global private_dns_mode hostname
> ```

### Step 4: Undo / Restore Original TV Launcher Anytime
No system packages are ever disabled or removed. To restore your TV's stock Google TV launcher and Backdrop screensaver:

```bash
adb -s <DEV> shell cmd package set-home-activity com.google.android.apps.tv.launcherx/.home.HomeActivity
adb -s <DEV> shell settings delete secure enabled_accessibility_services
adb -s <DEV> shell settings put secure accessibility_enabled 0
adb -s <DEV> shell settings put secure screensaver_components com.google.android.apps.tv.dreamx/.service.Backdrop
adb -s <DEV> uninstall com.horizon.home
```

---

## Credits & Attribution

- **Upstream project:** Forked from [**Horizon Home Kit**](https://github.com/jyotiprakash101/horizon-home-kit) by [@jyotiprakash101](https://github.com/jyotiprakash101).
- **Sports data & artwork:** ESPN public APIs (Football, Cricket, Basketball, F1), MotoGP Pulselive API, TheSportsDB, Wikimedia Commons, and [Nuvio Live Sports](https://nuviosports.xyz).
- **Metadata & media:** [TMDB](https://www.themoviedb.org/), [Nuvio](https://nuvio.tv), and [Nuvio Personalized](https://personalized.virtualpavi.com).
- **Live TV & EPG:** [iptv-org](https://github.com/iptv-org), [Free-TV/IPTV](https://github.com/Free-TV/IPTV), [i.mjh.nz](https://github.com/matthuisman/i.mjh.nz), [epg.pw](https://epg.pw).
- **Typography:** Manrope (SIL Open Font License).

*Not affiliated with Google, Sony, Real Madrid, ESPN, F1, MotoGP, Nuvio, or any streaming service.*
