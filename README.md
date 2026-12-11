# Spotify Widget (Android, HyperOS-friendly)

A customisable Spotify now-playing home-screen widget: album art, title, artist,
play/pause, previous/next and a progress bar, all synced live to the current song.
Every element can be toggled and styled from the app (with a live preview).

No Spotify login or API key is used. The app reads Spotify's media session via
**Notification access**, which also lets the widget control playback.

## Build the APK with GitHub Actions
1. Create a new GitHub repo and push this whole folder to it (branch `main`).
2. Open the **Actions** tab -> **Build APK** (it runs on every push; or press *Run workflow*).
3. When it finishes, open the run and download the **SpotWidget-apk** artifact (zip -> `app-debug.apk`).
4. Optional: push a tag like `v1.0` and the APK is attached to a GitHub Release.

## First-time setup on the phone
1. Install the APK.
2. Open the app -> **Open notification access** -> enable *Spotify Widget*.
   If the switch is greyed out: App info -> menu (⋮) -> **Allow restricted settings**.
3. Add the widget: long-press home screen -> Widgets -> *Spotify Widget* (or use the button in the app).
4. HyperOS: enable **Autostart**, set battery to **No restrictions**, and lock the app in Recents.

Requires Android 12+ (minSdk 31).
