# Kids Aquarium — Scanner App (Android)

Photographs a coloured-in A4 template, perspective-corrects it using the four
black corner markers, removes the white paper, and sends the cut-out animal to
the aquarium server. Geometry, pipeline, and API follow `../SPEC.md`.

## Build

### Android Studio
Open the `android-app` folder in Android Studio (Ladybug or newer). The Gradle
wrapper (Gradle 8.14, AGP 8.7.3, Kotlin 2.0.21) is checked in; Studio builds it
out of the box. If `local.properties` is missing (it is gitignored), Studio
recreates it — or create it yourself:

```properties
sdk.dir=/Users/<you>/Library/Android/sdk
```

### Command line

```bash
cd android-app
JAVA_HOME=/opt/homebrew/Cellar/openjdk@21/21.0.9/libexec/openjdk.jdk/Contents/Home \
  ./gradlew assembleDebug        # APK -> app/build/outputs/apk/debug/app-debug.apk
JAVA_HOME=... ./gradlew test     # JVM unit tests for the imaging pipeline
```

Any JDK 17–21 works; JDK 25 is too new for this AGP version. Install on a
device with `adb install app/build/outputs/apk/debug/app-debug.apk`.

## How pairing works

1. Start the aquarium server + UI on the laptop (see `../server`). While the
   aquarium is empty it shows a QR code containing its base URL, e.g.
   `http://192.168.1.23:4000`.
2. In the app: Home → connection chip → **QR-Code scannen**. Alternatively type
   the URL manually (with or without `http://`).
3. The app calls `GET /api/info` and only accepts servers answering
   `{"app":"kids-aquarium", ...}`. The URL is persisted in SharedPreferences.

## How scanning works

1. **Scannen** → the camera scans **live and continuously**: every preview
   frame is analysed for the 4 black corner squares. The first ~2 seconds
   after the camera starts are a warm-up grace period (no auto-capture), so
   a phone already lying on the sheet doesn't fire instantly. The four corner dots
   flip to green as soon as the sheet is locked, and the big status banner
   tells you what to do ("Point at the sheet" → "Looking for the 4 corners…"
   → "Hold still!").
2. When all 4 corners are detected steadily across a few consecutive frames,
   the app **automatically takes the photo** — no shutter timing needed. The
   manual **📸 Foto!** button and **Import** (photo picker, handy for testing
   without paper) still work as fallbacks. If the full-resolution photo
   unexpectedly fails detection, live scanning simply resumes ("Nochmal…").
3. Marker detection uses an adaptive local threshold (integral-image local
   mean), so uneven lighting and soft shadows on real paper are tolerated.
   All square-ish dark blobs in the whole frame become candidates and the best
   4-candidate quad is picked by template geometry (marker size ≈ 6.7% of the
   sheet's crop width, A4 crop aspect, convexity, plus size/centeredness
   bonus) — several sheets lying side by side are fine, the sheet you aim at
   (centered, filling the frame) wins over neighbours at the frame edge.
   The app then warps the marker centers to a 1068x1590 px rect (6 px/mm),
   erases the 72 px border band, removes paper white (luminance/saturation
   feathering against the sampled paper white point), drops specks, and
   autocrops.
4. The animal type is pre-selected from the ID squares on the bottom band but
   can always be overridden with the four big buttons. Optional name, then
   save to the gallery and/or send to the aquarium
   (`POST /api/animals` with `{type, name, image: <base64 PNG>}`).

Gallery data lives in `filesDir/gallery/` (`<uuid>.png` + `gallery.json`).

## Troubleshooting

- **"Can't connect"** — phone and laptop must be on the **same Wi-Fi**, and the
  network must allow client-to-client traffic (guest Wi-Fi often doesn't).
  Check the laptop firewall allows inbound port 4000.
- **Cleartext HTTP** — the server is plain `http://` on the LAN; the app sets
  `android:usesCleartextTraffic="true"`, so no extra setup is needed. If you
  fork the app, keep that flag.
- **Corner dots won't turn green / no auto-capture** —
  - lay the sheet flat; all four black corner squares must be fully visible,
  - fill the frame with the page and hold the phone roughly parallel to it,
  - don't cover a marker with a finger; reprint if a marker is scribbled over,
  - hard shadows directly on a corner square can still hide it — turn the
    sheet or add light; soft/uneven lighting is fine (adaptive threshold),
  - other template sheets may lie nearby, but aim so YOUR sheet is centered
    and fills most of the frame — the centered sheet wins,
  - hold still for a moment once all four dots are green — capture triggers
    after a few stable frames.
- **Animal looks ragged / paper remains** — even lighting helps; the white
  filter samples the paper next to the border, so heavy shadows on one side can
  survive. Colour with saturated pens, not light grey/yellow pencils.
- **Type not detected** — that's fine; detection is best-effort by SPEC. Pick
  the animal manually on the review screen.
- **Debugging a failing scan** — every still-processing attempt logs its whole
  story (decode size, EXIF rotation, candidate count, quad score + corners,
  per-stage timings, failure reasons with stacktraces) to logcat:
  `adb logcat -s KidsAquarium`.

## Module layout

- `app/src/main/java/ch/kidsaquarium/scanner/imaging/` — pure-Kotlin pixel
  pipeline (marker detection, white removal, specks, autocrop, type ID). No
  Android imports; covered by JVM tests in `app/src/test/...`.
- `scan/ScanProcessor.kt` — Bitmap/EXIF glue + perspective warp
  (`Matrix.setPolyToPoly`); `scan/LiveMarkerAnalyzer.kt` — CameraX
  ImageAnalysis (Y-plane grayscale, throttled, KEEP_ONLY_LATEST);
  `scan/StabilityTracker.kt` — auto-capture decision (pure Kotlin, tested).
- `data/` — gallery repository, server prefs, OkHttp API client.
- `ui/` — Jetpack Compose (Material 3) screens: Home, Connect (QR), Scan
  (CameraX live scanning + auto-capture), Review, Gallery.
