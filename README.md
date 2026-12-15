# Map Timeline (Android)

[<img src="https://raw.githubusercontent.com/ImranR98/Obtainium/main/assets/graphics/badge_obtainium.png" alt="Get it on Obtainium" height="60">](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/wuttttta/maptimeline)

Tap the badge on your phone to add the app to [Obtainium](https://obtainium.imranr.dev/); it then
updates itself from this repo's [releases](https://github.com/wuttttta/maptimeline/releases). You can
also install the APK from the latest release by hand.

A native Android app that looks and works like Google Maps' own Timeline screen: a day-by-day
list of visits and activities connected by a vertical line (the signature Timeline visual), a map
for the selected day, date navigation, and import/export — built from the **same downloaded
exports** as the web sibling project ([cryptid11/timeline](https://github.com/cryptid11/timeline)),
reading the same two formats it settled on after a lot of trial and error with Google's actual
export behavior.

## First launch: the website's data

The app opens on the same data as the web version (cryptid11/timeline): paste the website's key,
or the whole link with the key after `#`. It downloads the site's encrypted `data.enc`, unlocks it
on the phone (same AES-256-GCM / PBKDF2 format the page uses), and keeps it locally. On later
launches it asks the site whether `data.enc` changed (ETag) and reloads it only if so; "Sync from
website" in the ⋮ menu forces a reload. The key is stored only in the app's private storage, and
Android backup is off so neither the key nor the history goes to a cloud backup.

Website data and hand-imported files are kept apart: a sync replaces the website's set, imports are
merged on top of it.

## What it reads

- **The on-device `Timeline.json`** — Settings → Location → Location services → Timeline → Export
  Timeline data. This is the **complete** format since Google moved Timeline on-device in 2024.
- **Old Google Takeout zips** containing `Location History (Timeline)/Semantic Location History/`
  — complete for anything exported before that migration.

**Not read:** Takeout's post-2024 server-side `Timeline Edits.json`. That file is a sparse leftover
dump, not your actual timeline — importing it would silently show mostly-empty days. See the web
sibling's README/history for how that was discovered.

## Features

- Day list with visit (place) and activity (movement) cards, connected by the vertical rail line
- Map of the selected day (OpenStreetMap tiles via osmdroid — no API key, no billing account; see
  "Map tiles" below for the tradeoff)
- Import merges into local storage rather than replacing it — importing an overlapping export only
  adds what's new (same kind + start-minute dedup rule as the web project)
- Export to GPX, GeoJSON, CSV, or KML, for the selected day or everything — same formats, same
  escaping rules (CSV formula defusing, XML escaping) as the web project's exporter, so a file from
  either app is interchangeable

## Map tiles

Google Maps Android SDK needs an API key restricted to this app's own release signing certificate
(SHA-1), which doesn't exist until this app has actually been signed and released once — a genuine
chicken-and-egg step that needs a Google Cloud Console action no one here has access to. OSM tiles
via osmdroid need no key at all, so that's the default. Swapping to real Google Maps tiles later is
a follow-up: get the release APK's SHA-1 (`keytool -list -v -keystore signing/release.p12 ...`),
create an Android-restricted Maps SDK key for it, and replace `MapViewComposable.kt`.

## Signing

`signing/release.p12` is committed. It's a throwaway key that only identifies this sideloaded app
to itself (so updates install in place) — not a secret, same pattern as this account's other
Obtainium-distributed apps.

## Honest limitations (as of first build)

- **Not compiled or run anywhere yet.** This machine has no Android SDK / emulator, so the first
  real compile happens in CI once this is pushed, and the first real look at it happens on an
  actual phone via Obtainium. The code was written and reviewed carefully, including a manual pass
  for Compose layout mistakes that a compiler would normally catch, but "builds and installs" is
  not yet verified by anyone.
- **Visual match to Google's app is a best-effort approximation**, not a pixel-measured clone —
  built from well-known patterns of the real Timeline UI (card list, connecting line, top bar with
  a date strip), not from the real app's assets or a side-by-side comparison, since no emulator was
  available here either.

## Build

    ./gradlew assembleRelease

CI (`.github/workflows/release.yml`) does this on every push to `main` and attaches the signed APK
to a GitHub Release, which is what Obtainium tracks.
