# Development log

Written during development in the private repository this copy comes from. Links to its CI runs and releases point there and are not public.

## Gesture Control

Private Android development app that provides four independently configurable left- and right-edge
handles with twenty-four One Hand Operation-style gestures.

### Automatic GitHub APKs

Every push to `main` runs the [Android APK workflow](https://github.com/Rohit-Varma1/GestureControl/actions/workflows/android-apk.yml).
It runs unit tests and lint, builds the development APK, checks its signing certificate, and
publishes a [GitHub prerelease](https://github.com/Rohit-Varma1/GestureControl/releases) named with the app version and commit. Download
the `.apk` directly from the release's **Assets**; the checksum and build metadata are alongside it.
You must be signed in with access to this private repository. A failed build publishes no APK.
The workflow can also be started from **Actions → Android APK → Run workflow** on `main`.

GitHub uses the existing Android debug signing identity, stored only in the encrypted repository
secret `ANDROID_DEBUG_KEYSTORE_BASE64`. It is restored in the runner's temporary directory and
selected explicitly through `ANDROID_DEBUG_KEYSTORE_PATH` in Gradle. The APK is verified against
the installed app's public certificate fingerprint; the key is excluded from artifacts and caches.
The app version and version code continue to come from `app/build.gradle.kts`, so CI does not
silently raise the version code above local builds. APKs with a compatible version code can
update the existing app without uninstalling it or clearing data. A published commit's release
is retained unchanged when the workflow is rerun.

`app/lint-baseline.xml` is empty: the last baselined Bluetooth `MissingPermission` finding was
fixed in 0.36.32. New lint errors fail CI. Test and lint reports are available in the workflow
run for 14 days; build artifacts remain there for 30 days, and release APKs remain until deleted.

Physical testing and approval still happen before pushing device-facing changes to `main`.
GitHub builds do not constitute physical acceptance. RohitDownloads / Cloudflare uploads and
website deployments remain manual and are not triggered by this workflow.

For another project's setup, use the [reusable Android CI/CD guide](docs/README-ANDROID-CICD.md).

### In-app update check

Gesture Control is the updater for all of Rohit's apps. The website lists every app with an update
feed in `apps.json` (slug, name, package); each app's feed is `<slug>-latest.json`, the same file
that app's own update check reads. **About › Updates** opens a page listing each listed app installed
on this phone with its installed and newest version, **Update** per app, **Update all**, and
**Check now**. The settings home checks quietly at most once a day when opened; tapping the release
ping or a notification checks at once. When the app list can't be read, Gesture Control's own feed
is still checked, as before the list existed. A new app with an update feed also needs a
`<package>` entry in the manifest's `<queries>`, or it shows as "not on this phone".

Installing (`AppUpdateInstaller`): each APK is downloaded to the cache, its SHA-256 compared with
the feed, its package and `versionCode` checked, then installed as the shell through the Visual
Recents Shiiki helper (`installPackage`, streamed into `cmd package install -r
--dexopt-compiler-filter speed`, falling back to a plain install where Android lacks that option).
Gesture Control installs itself last: that ends its own process, and the helper (a daemon) then
opens `gesturecontrol://updates`. Pixel's SystemUI also relaunches the app after an update, before
or after that link, so a run started on the page leaves `reopenUpdatesUntil` (15 s) and any fresh
settings screen opens on Updates. The package-replaced broadcast or the reopened screen, whichever
comes first, completes the run's record (`completeSelfUpdate`). Without Shiiki, Update opens the
download in the browser instead.

The hub banner for Gesture Control's own update stays: **Update** installs it from the Updates page
(through Shiiki), **What's new** opens the release notes, and **Not now** hides the banner for that
version only.

**About › Update notifications** (on by default) runs a JobScheduler job every 12 hours, with no
flex window, needing a network and a battery that isn't low. It is persisted and rescheduled from
the boot and package-replaced receiver, so it survives reboots and in-place updates. It checks
every listed app and posts one notification ("2 app updates are ready") on the silent,
high-importance "App updates" channel, once per new `versionCode` per app, with **Update all**
(installs in the background; the same notification turns into the progress and then "Updated 2
apps") and **Open**. Turning the switch off and on again reschedules the job, which is the easy way
to make it run soon on a phone (or `adb shell cmd jobscheduler run -f com.rohitvarma.gesturecontrol
72020`).

Release ping: deploying the website with a raised `*-latest.json` posts to a private ntfy topic
(see RohitDownloads' README); Rohit's phones subscribe in the ntfy app, and tapping the ping opens
the Updates page (`UpdatesLinkActivity`).

To test without publishing, serve a copy of the site locally with test feeds (plain-HTTP downloads
are accepted only when the feed URL itself is `http://`), `adb reverse tcp:8787 tcp:8787`, and build
with `-PgestureControlUpdateManifestUrl=http://127.0.0.1:8787/gesture-control-latest.json`. A
self-update test needs a build with a higher `versionCode` than the phone has, and a phone can't go
back down, so test builds use up version codes.

A missing feed is not an error: Pages has no 404 page, so a missing file comes back as HTTP 200
with the homepage HTML. HTML, 404 and 410 all mean "not published". Background checks never show
errors; only a manual check reports one. Update state lives in its own preferences files,
`gesture_control_updates` and `gesture_control_all_updates`, not in the settings file the overlay service listens to, and like all
app data it is excluded from backup and device transfer.

#### Publishing the update feed

Each accepted publish writes the feed in the canonical RohitDownloads checkout on `main` (pull
first; other apps publish there too), next to `rohit-news-latest.json`, in the same site commit as
the release notes. After the accepted APK is uploaded to its immutable R2 path, run:

```bash
scripts/write-update-manifest.sh <accepted APK> <immutable R2 downloadUrl>
```

It reads the package, `versionCode` and `versionName` from the APK, refuses a local banner-test
build (wrong feed URL or cleartext allowed), checks that the URL is
`.../releases/gesture-control/v<ver>.<hash>/GestureControl-v<ver>.<hash>-Android.apk` for that
version and a commit in this repository, downloads the R2 copy and compares its SHA-256, refuses a
lower `versionCode` than the site already offers, and requires RohitDownloads to be on `main`.
The result looks like:

```json
{
  "versionCode": 162,
  "versionName": "0.36.57-dev",
  "commit": "abc1234",
  "downloadUrl": "https://pub-cc84abf69c0b4c66bfe34ead820d6b4b.r2.dev/releases/gesture-control/v0.36.57-dev.abc1234/GestureControl-v0.36.57-dev.abc1234-Android.apk",
  "sha256": "<64 lowercase hex characters of the uploaded APK>"
}
```

The app rejects a feed whose `versionCode` isn't a whole number, whose `downloadUrl` isn't HTTPS,
or whose `sha256` isn't 64 hex characters. Only publish a feed for a build Rohit accepted. Then
run `./scripts/validate-site.sh`, commit, push, deploy with `./scripts/deploy-pages.sh`, and
compare the live feed (fetched with a cache-busting query) with the committed file.

#### Testing the banner without publishing

Build with a local feed instead of publishing one:
`./gradlew :app:assembleDebug -PgestureControlUpdateManifestUrl=http://127.0.0.1:8765/latest.json`.
Serve a JSON file with a higher `versionCode` with
`python3 -m http.server 8765 --bind 127.0.0.1` and run `adb reverse tcp:8765 tcp:8765`. That
property alone allows cleartext traffic; normal and CI builds read the website feed with cleartext
off, and CI's `package-apk.py` refuses an APK that doesn't read the website feed. Afterwards
reinstall a normal build. `run-as` doesn't work on this app, but the normal build's next check
finds no newer feed and clears the test update, its "Not now" and its notification record.

### 0.36.75 development build

- Closing Visual Recents no longer shows your app sharp behind cards that are still there. The
  cards leave first; the blur and dimming hold until about half of them have gone.
- On Pixel and ColorOS the screen behind now comes into focus as Visual Recents closes: a sharp
  copy of it, kept only while Recents is open, loses its blur smoothly instead of a blurred
  picture fading out. Samsung's blur shrinks the same way.
- Pendulum's close is a released pendulum: a small back-swing, then the cards swing out and fade
  at the end of the swing instead of dissolving in place.
- Unit tests and debug assembly passed. Pendulum's close was recorded on Pixel 11 Pro before and
  after each change and checked frame by frame; Rohit tried it and asked to publish. The build
  was also installed on the Oppo; its close was not recorded there.

### 0.36.74 development build

- Long-pressing an app in Quick Apps opens the same app menu as Visual Recents, growing out of
  the pressed icon in its own full-screen window, so the dimming no longer stops in a hard edge.
  It offers App info, the floating window or app bubble, Split screen and Force stop; tapping
  the app's name opens it.
- Split screen works from Quick Apps even for an app with no window yet: the helper starts it
  quietly behind the current app, then splits it the way Visual Recents does.
- Four new app menu looks: Orb (a glass ball with the app's colour sloshing inside, actions
  budding off as beads), Jelly (a breathing jellyfish bell with bubbles on rope-physics
  tentacles), Origami (paper unfolding fold by fold in 3D) and Lens (the screen bends like a
  glass drop and a frosted card rises out of it).
- App menu dials: Length, Bounce, Background blur, Darkness and Glow for Orb, Jelly, Origami,
  Lens, Liquid and Spotlight, plus each new look's own dials, with Standard and Calm presets.
- Visual Recents gains three physics openings, Vortex, Pendulum and Elastic, with a Strength
  dial and Soft, Standard and Dramatic presets.
- All unit tests and debug assembly passed. Every new app menu look was rendered frame by frame
  through opening and closing; the goo and lens bend need the phone. Rohit tried the build on
  Pixel 11 Pro and asked to publish it.

### 0.36.73 development build

- Elastic Surface is a broad, edge-attached lobe with a soft pressure crease and a springy
  return. Layered Reveal opens three substantial curved surfaces in sequence and closes them
  in reverse order. Both use the existing Lobe size control and feedback colours.
- Each new surface look has live previews, four presets, short hints for every dial, and a
  Finish length control. Set its release-return dial to 0 to fade in place.
- Opal and Calla remain available from the preceding trial: a polished stone that rocks on a
  cushion and a porcelain petal that unfurls and folds closed, each with its own tuning.
- All 423 unit tests, lint with no errors, and debug assembly passed. The new surface looks
  were checked frame by frame at default and extreme settings, during cancellation and rapid
  successive swipes, and with different finish lengths. Live previews were recorded on Pixel
  11 Pro. Rohit tried the installed build, said it was good, and approved committing and publishing.

### 0.36.43 development build

- The Curved line arrow no longer pokes out of the lobe while it springs back into the edge. It
  used to keep its full size until the lobe was almost gone; it now shrinks and fades ahead of
  the lobe and is gone by the time the lobe is about a third of the way in. Opening and live
  dragging are unchanged.
- All 357 unit tests, lint, and debug assembly passed. A frame-by-frame recording on Pixel 11 Pro
  showed the arrow staying inside the retracting lobe, and Rohit approved it.

### 0.36.42 development build

- Fixes a Pixel soft reboot during keyboard edge dismissal. InputDispatcher aborts
  system_server ("Expected ACTION_HOVER_MOVE") when a pointer it still considers hovering a
  window sends anything other than HOVER_MOVE. The keyboard cancellation sent a virtual-mouse
  HOVER_ENTER/HOVER_EXIT pair; a lost EXIT, most likely when a Shizuku restart killed the
  helper mid-pair, left the pointer hovering and the next swipe's ENTER aborted the system.
- The cancellation now sends HOVER_MOVE then HOVER_EXIT. The dispatcher delivers the MOVE to
  the keyboard as its hover entry, and a MOVE stays legal after a lost EXIT, so stale state
  heals on the next swipe. Each injected action is logged before it is sent.
- Arming no longer changes session when only the reported foreground package flickers. Android
  System Intelligence briefly appeared as foreground while the same window kept focus, and one
  such flicker made a swipe look stale, so Back was skipped after a successful cancel.
- All 357 unit tests, lint, and debug assembly passed. On Pixel 11 Pro with Gboard, Rohit's
  swipes cancelled without typing, and 8 of 8 in the final round dismissed the keyboard.

### 0.36.41 development build

- Keyboard edge swipe no longer misses when Pixel relabels a palm as a finger. Two captured
  misses reported 12.9 and 17.4 dp of inward palm travel, then the first finger sample snapped
  back to the exact edge start; the detector read that as the finger retreating and rejected
  the swipe, so the key was typed and the keyboard stayed open.
- Backtracking is now measured only across finger samples. The 44 dp inward requirement, the
  32 dp vertical bound, and rejection of a real finger returning toward the edge are unchanged.
- All 357 unit tests, lint, and debug assembly passed. Rohit confirmed clean swipes on Pixel 11
  Pro with Gboard after the fix and continues daily testing.

### 0.36.40 development build

- Settings search: a search bar at the top of the settings home finds about 60 settings by name
  or by other words for them ("vibration", "transparent", "dark mode"; colour or color). Each
  result shows where it lives; opening one goes to its page, scrolls it toward the middle of
  the screen, and briefly glows its title. Settings that belong to each handle open Right
  handle 1. Back clears the search.
- App feedback colour: the Arrow, Outline, and Fill pickers gain an App choice that takes the
  colour of the app you are in when the swipe starts (the wallpaper's on the home screen or for
  grey icons), read once per app from its icon.
- Diagonals no longer open along-edge actions: a swipe that first rolls along the edge was
  locked as along-edge once it moved the along-edge distance, so a right-thumb diagonal down
  could open notifications. The lock is now released once the finger travels the Short inward
  distance into the screen, and the swipe becomes the diagonal in that direction.
- The Smart theme and App colour share one tested colour helper. 356 unit tests (22 new), lint,
  and debug assembly passed. On Pixel 11 Pro an edge-first diagonal opened Quick Apps, the
  curve took Calculator's teal and the wallpaper blue on home, and search results opened and
  highlighted settings on a page, a handle page, and the home screen.

### 0.36.39 development build

- The Curved line lobe keeps its dome shape while it springs back into the edge. Its height now
  shrinks along with its depth instead of staying full, which had thinned it into a tall,
  flat-fronted slab on the way in. The height holds up early in the retract and gives way near
  the end, where a shallow lobe would otherwise look flat. Opening and live dragging are
  unchanged.
- All 334 unit tests, lint, and debug assembly passed. On Pixel 11 Pro a frame-by-frame recording
  showed the retracting lobe staying rounded, and Rohit tested and approved the feel.

### 0.36.38 development build

- Quick Apps has a Recent row: your last four apps (skipping the one you are in, the home
  screen, and Gesture Control) in a softly tinted tray above your pinned apps. Tapping one brings
  the app back as you left it. A switch on the Quick panels page turns the row off.
- Drag to pick: put a finger down on Quick Apps and drag across the icons. The one under your
  finger grows with a haptic tick, and lifting opens it (or the folder). Lifting on empty space
  just lets go. When the grid scrolls, vertical drags still scroll and sideways drags pick.
- Smart theme: a new Appearance preset that takes its colours from the wallpaper image itself,
  so it works even with a monochrome or preset system palette. Floating panels lean toward the
  colour of the app underneath them, read once from its icon and cached, and the Quick Apps,
  Quick Controls, and list recents cards become a soft two-colour glass gradient that warms up to
  the app's colour as the panel opens. Switching presets now blends to the new colours.
- All 334 unit tests, lint, and debug assembly passed. On Pixel 11 Pro the Smart palette read blue
  and violet from the wallpaper, Quick Apps glowed teal-green over Calculator, and panel frame
  times with the glass fade matched panels without it.

### 0.36.37 development build

- Quick Apps and Quick Controls open beside the edge their gesture came from, centred on the
  touch and kept fully on screen clear of the system bars, and grow out of that edge. Later
  height changes (folders, the Bluetooth list) only nudge the panel back on screen. Panels opened
  without a gesture stay centred.
- Tactile controls: Quick Controls toggles and media buttons and Quick Apps icons, folders, and
  shortcuts squish when pressed and spring back, with a light haptic tick on tap and a firmer bump
  on long-press. Toggles fade between on and off, and the brightness and volume sliders tick at
  either end.
- All 334 unit tests, lint, and debug assembly passed. On Pixel 11 Pro, Quick Apps opened beside
  the right edge high and the left edge low, and Quick Controls beside the right edge.

### 0.36.36 development build

- Code structure: `MainActivity.kt` (5,505 lines) is split into focused files for the settings
  home, handles, cursor, panels, app edge compatibility, gesture tuning, and shared settings
  components, leaving 810 lines. `GestureOverlayService.kt` (5,126 lines) moves the gesture
  feedback view and the edge handle view into their own files, leaving 3,286 lines. These are
  pure moves: every code line was verified to be carried over, with only private-to-internal
  visibility changes.
- One shared Shiiki helper connection: `QuickControlConnection` becomes `HelperConnection`, and
  a new `ShizukuHelperBinding` performs the bind. Quick Controls, the brightness panel, the Quick
  Apps shortcut creator, and the edge-Back controller all use it, replacing four hand-written
  copies. The brightness panel and shortcut creator gain the bind timeout and backoff retry they
  lacked. Visual Recents keeps its tuned reconnect policy and the recovery job stays one-shot.
- All 334 unit tests, lint, and debug assembly passed. On Pixel 11 Pro every helper connected
  once, the edge-Back restore and re-apply cycle worked, and Quick Controls reported Shiiki ready.

### 0.36.35 development build

- The Widget panel animates in and out like Quick Apps and Quick Controls: the card grows into
  place from a partly visible start, widgets glide up one after another, and tapping outside
  closes it with a sink and fade.
- Panel animations: the Quick panels page has separate speed sliders for Quick Controls, Quick
  Apps, and Widgets, from Off (instant) through Normal to twice as fast. Normal is about 20%
  quicker than 0.36.34.
- The Accessibility service now caches parsed settings and rebuilds them only when a preference
  changes, instead of re-parsing every setting on each gesture start and foreground-app change.
  Settings sliders save a few times a second while dragging plus once on release, instead of on
  every frame.
- If a handle cannot be re-added while moving above a newly opened panel, that handle alone is
  rebuilt at once rather than staying missing until the periodic health check.
- All 334 unit tests, lint, and debug assembly passed. On Pixel 11 Pro the Widget panel was
  recorded frame by frame, a changed setting reached the service immediately, and Rohit tested
  the panel speeds.

### 0.36.34 development build

- Curve feel: when the Curved line feedback style is selected, Gesture tuning now offers
  Smooth, Balanced, Bouncy, and Snappy presets plus Size, Bounce (Smooth to Bouncy), Speed
  (Floaty to Snappy), and Flick pop sliders, with a restore button. Defaults reproduce the
  previous lobe exactly; the values scale every spring together so the lobe keeps one character.
- Quick Apps and Quick Controls now animate in and out. The card grows into place, the Quick
  Apps icons ripple in as a diagonal wave (and again when a folder opens), and Quick Controls
  modules and toggle rows glide up in order. Tapping outside, Home, and the Quick Apps idle timer
  close them with a short sink and fade; launching something, screen off, screenshots, and
  panel replacement stay instant. Motion is shared through OverlayMotion and skipped when
  Android animations are off.
- All 334 unit tests, lint, and debug assembly passed. Opening and closing both panels were
  recorded frame by frame on Pixel 11 Pro, and Rohit tested and approved them.

### 0.36.33 development build

- The Curved line gesture feedback is rebuilt as a physical, Samsung One Hand Operation+ style
  lobe. The existing G2 silhouette is kept, but the shape is now driven by springs: its depth
  follows the finger with a rubber-band response, it glides after the thumb and sits above it,
  its lean and arrow follow the finger's real angle and rotate smoothly between directions, and
  on release it springs back into the edge instead of fading out.
- Swipe energy shapes it: a slow drag draws a slim lobe that grows gently, while a quick flick
  shoots out plump with a slight overshoot and brief momentum after the finger lifts.
- Along-edge swipes in this style now use the same lobe, leaning up or down the edge, instead of
  the round badge. The other three feedback styles are unchanged.
- The lobe renders in its own overlay window on a dedicated display-priority thread. Opening a
  panel keeps the main thread busy for about 250 ms; the lobe no longer freezes and jumps during
  that time, and its window moves above new panels only after its retract finishes.
- All 331 unit tests (including new spring tests), lint, and debug assembly passed. On Pixel 11
  Pro, frame-by-frame recordings confirmed the retract continues while Quick Controls opens,
  short down-swipes finish pointing down, and quick flicks pop plump; Rohit tested and approved it.

### 0.36.32 development build

- Quick Controls Bluetooth connect can no longer hang on "connecting". One 8-second budget
  covers the whole attempt, it fails immediately when Bluetooth cannot start a profile
  connection, late profile connections are closed instead of leaked, a second tap is ignored
  while one attempt runs, and a result never clears a newer one. The explicit permission check
  also fixes the last baselined lint error, so the lint baseline is now empty.
- Every Shiiki helper command now runs through one helper with a 5-second limit; a stalled
  command (such as `dumpsys` under load) is killed and reported as failed instead of hanging the
  binder call and the toggle behind it.
- A Shiiki helper that died while starting left its bind pending forever, silently stopping
  three-finger screenshot, landscape Home, keyboard edge swipe, or the edge-Back owner until the
  service restarted. Pending binds now time out after 10 seconds and retry.
- Visual Recents and the Quick Apps system-shortcut creator shared the helper tag
  `task_switcher_control` with different versions, so each replaced the other's helper while it
  was still in use and extra helper processes piled up. Both now use one shared definition.
- All 326 unit tests, lint with an empty baseline, and debug assembly passed. On Pixel 11 Pro,
  killing helpers mid-start recovered both within the timeout, a version bump replaced every
  helper cleanly, and Rohit checked Bluetooth connect and everyday gestures.

### 0.36.31 development build

- Visual Recents no longer closes by itself when a notification pops up. It used to treat any
  window-state change from another package as an app switch, so heads-up notifications, the
  volume dialog, other SystemUI panels, and other apps' overlays closed it. It now closes on its
  own only when a real app screen (an activity outside SystemUI, not a pane) comes to the front,
  such as tapping a notification or an incoming call. Taps, Home, screen off, and launching from
  a card behave as before.
- Every automatic Visual Recents dismissal is now logged with its reason.
- All 323 unit tests, lint, and debug assembly passed. On Pixel 11 Pro the volume dialog left
  Visual Recents open, launching Settings on top closed it, and a real incoming
  heads-up notification no longer closes it.

### 0.36.30 development build

- Visual Recents now opens with a soft entrance. The system blur still arrives instantly, the
  tint deepens, the header rises in, and the cards brighten and settle into place in a gentle
  diagonal wave with ease-in-out motion, all within about 0.45 s. Cards start visible, so they
  appear exactly as early as before: the first two frames of every presentation are heavy
  thumbnail draws whether or not it animates.
- Closing by tapping, tapping outside, Home, or a screen change now animates inside the window:
  the cards sink and fade first, then the blur and tint unwind so the screen behind comes back
  into focus instead of snapping in. The empty window is removed at the end, with a fallback if
  no frame is drawn. Launching an app or replacing the panel with another one stays instant.
- Window flags, blur setup, status-bar and snapshot backdrops are unchanged; the animation only
  changes how content inside the window is drawn, and it is skipped when Android's animations
  are turned off.
- All 322 unit tests, lint, and debug assembly passed. On Pixel 11 Pro, opening and closing were
  recorded and checked frame by frame with system blur and in Battery Saver.

### 0.36.29 development build

- Full-length side edges can no longer leave the phone without any edge Back gesture. The
  Accessibility service now owns Android's edge-Back setting: it turns it off only while its
  handles are live and restores Android's Back as soon as it is unbound or destroyed. The
  settings screen restores it when the service is not running, and the recovery job restores it
  as a backstop after crashes, reboots, and app updates. All writes run on one serialized worker.
- A zero Back scale is never saved as the "original" value, so a restore can never keep Back off.
- The Accessibility self-restart now merges Gesture Control back into the *current*
  enabled-services list instead of writing back the snapshot taken before the restart, so
  services that Tasker or other apps enabled or disabled meanwhile keep their new state. It
  retries, verifies the result, and never deletes the setting.
- All 322 unit tests, lint, and debug assembly passed. On Pixel 11 Pro, disabling the service
  restored Android's edge Back within a second, and re-enabling it handed the edges back to the
  handles.

### 0.36.28 development build

- The settings home page is redesigned as a calm overview instead of one long scroll of
  expanding cards. A hero card holds the power switch, the live handle count, and chips for
  the service status and a short practice-mode explainer.
- Handles, handle setup, screen gestures, panels and tools, and app settings sit in grouped rows
  with colored icons and one-line summaries. Simple gestures toggle in place; everything else
  opens its own page with a shared back-arrow header and a slide transition.
- Nothing expands in place any more, status lines only appear when something needs attention,
  and long explanations throughout the app are cut to short, plain lines.
- All 319 unit tests, lint, and debug assembly passed. The hub, sub-pages, and back navigation
  were checked on Pixel 11 Pro.

### 0.36.27 development build

- One-hand cursor gains 37 icons in five new picker sections, for 61 in total. Pointers adds
  realistic desktop arrows (Standard, Midnight, Glass, Gradient, Chrome, Gold, Rounded), a
  faceted dart, a navigation arrow, Hairline, Stealth, and a pencil. Minimal, Glow, Retro
  (8-bit pixel arrows), and Playful (heart, star, paw, bolt, leaf) cover the rest.
- New icons use thin edges, soft shadows, gradients, and glow instead of the heavy dark outline.
  One shared renderer draws both the live cursor and the picker preview.
- Arrow-style additions tap at their drawn tip instead of the icon center; each style carries
  its own hotspot. The original 24 icons keep their centered tap point unchanged.
- Keyboard edge swipe accepts natural thumb arcs and curls up to 32 dp of total vertical drift,
  warms the helper's cancel path when the keyboard appears, and logs rejection reasons.
- All 319 unit tests, lint, and debug assembly passed. Every icon was checked in the picker on
  Pixel 11 Pro.

### 0.36.26 development build

- Keyboard edge swipe no longer types a stray character on fast swipes. On Pixel the edge contact
  stays labelled a palm for its first 70-100 ms, so recognition landed only 21-54 ms before the
  finger lifted, and the cancel then took a ~20 ms round trip through the Accessibility service.
  When the lift won that race, Gboard committed the key and Back was skipped.
- Accessibility now pre-sends the keyboard's cancel target when it arms, and the shell helper
  cancels the pending key the moment it recognizes the swipe. Accessibility still performs every
  freshness, lock-screen, and keyboard-window check before sending Back. The raw input reader
  runs at display priority so a delayed wakeup cannot push recognition past the lift.
- The service re-arms two or three times while a reopened keyboard settles. A swipe in progress
  now continues when the keyboard region is unchanged instead of being discarded; a hidden
  keyboard or any geometry change still invalidates it.
- Captured before the fix: 2 of 16 Pixel swipes typed a character (one late cancel, one re-arm).
  After it, Rohit physically confirmed 30 of 30 clean dismissals on Pixel 11 Pro with Gboard.

### 0.36.25 development build

- Fullscreen landscape Home now keeps a private, persistent history of its attempts: normalized
  swipe endpoints and timing, the exact rejection reason, navigation Pill visibility, foreground
  app, focused window type, Battery Saver transitions, Accessibility/Shizuku connection changes,
  and helper reader health. Detector thresholds are unchanged; the observation band is wider than
  the real Home edge, so a stroke that misses the edge is still recorded.
- The history is two rotating 512 KiB app-private files. Read the last 10 records with `adb shell
  dumpsys activity service com.rohitvarma.gesturecontrol/.GestureOverlayService`, or the last 200
  by appending `landscape-logs`. Logging runs only while landscape Home swipe is enabled, and
  nothing is uploaded.
- The one-minute helper health reply is recorded only when the reader state changes. Writing every
  reply pushed roughly 550 KiB a day through the journal and rotated real gesture history out
  within a day, which hid exactly the rare events the history exists for.
- The history already captured one real miss in a fullscreen player: the swipe was refused because
  the navigation bar was still visible (`reason=[navigation bar is already visible]`), and the
  release then found no armed start. No behavior change is included for that finding yet.
- All 310 unit tests, lint, and debug assembly passed for the release source.

### 0.36.24 development build

- Quick Apps now closes itself when it is left untouched, so an accidental gesture-open no longer
  stays on screen. Touching the popup, one of its folders, the window-action sheet, or the dim
  backdrop keeps it open and restarts the countdown, and a press in progress never expires.
- Quick panels gains a "Close Quick Apps after inactivity" slider. It defaults to 5 seconds and
  spans 0-20 seconds, where 0 shows as Off and restores the previous stay-open behavior. A new
  choice applies the next time Quick Apps opens.
- All 295 unit tests, lint, and debug assembly passed for the release source. The Pixel and Oppo
  in-place updates preserved saved preferences and enabled Accessibility services, and Rohit
  accepted the auto-close behavior after testing it on the Pixel.

### 0.36.23 development build

- Visual Recents now offers per-phone Background blur and Background darkness sliders, exact
  percentage entry, and a reset to each phone's defaults. Reopen Recents to apply changes.
- Pixel retains its separate Battery Saver blur control. Existing Pixel and Samsung rendering
  and default appearance are preserved.
- Oppo uses an opaque, pre-blurred background so launcher icons cannot show sharply through
  dimming when system blur is unavailable. Its default is 25% blur with 8% darkness.
- Oppo retains its native status-bar boundary for ColorOS Accessibility compatibility.
- Rohit accepted the controls and authorized release after testing the builds on his phones.

### 0.36.21 development build

- Optional Pixel screenshot Delete shortcut joins the native toolbar with matching buttons
  and a smooth entrance fade. Enable it beside the three-finger screenshot setting on Android 14+.
- Delete moves the current capture to Trash without surfacing GestureControl. Early taps wait
  for that capture to save; dismissal is checked and retried, with newer captures protected.
- Photo access identifies the screenshot; Android media-management access enables one-tap Trash.
  Without that special access, Android asks for confirmation.
- Rohit accepted the Pixel revision after ten successful on-device deletion tests, including
  Home, Display Settings, and rapid screenshot replacement. See [test evidence](docs/screenshot-delete-prototype.md).

### 0.36.20 development build

- Quick Apps offers Undo after removing an app, shortcut, or folder. It restores the most recent
  removal with its complete contents and original ordering, including unavailable app records.
- Undo survives closing and reopening the panel without a timer. A later Quick Apps edit or
  explicit dismissal clears it; unrelated settings remain untouched.
- Quick Controls groups paired Bluetooth records using Android's LE Audio group identity and
  keeps the A2DP-capable endpoint for connection. Saved aliases are displayed, and separate
  devices with the same name remain separate.
- All 287 unit tests, lint, and debug assembly passed for the focused release source. The lint
  baseline now contains only the existing Bluetooth connection permission finding.

### 0.36.18 local test build

- Quick Controls now gives a short vibration when switching to Vibrate and a brief tone when
  switching to Sound. Silent has no confirmation sound or vibration.
- Both the Accessibility overlay and fallback panel play feedback only after a successful,
  confirmed mode change. Rapid taps replace pending feedback, and hiding the panel stops the
  tone and invalidates late callbacks. Ring feedback uses the current ring volume.
- All 271 unit tests, lint, debug assembly, and signing checks passed. The test APK is installed
  on Pixel, Samsung Fold, and Oppo with saved settings and Accessibility configuration preserved.
- Physical sound and vibration acceptance is pending on all three phones.

### 0.36.17 development build

- Enable Fit to keyboard and Keyboard edge swipe (prototype) under Handle behavior to dismiss
  the keyboard with an inward swipe from either physical side. The handles stay above the
  keyboard and ordinary key taps remain direct. Requires Android 14+ and Shiiki; defaults off.
- A single finger must start within 12 dp of the edge and move inward at least 44 dp. The shell
  helper sends a button-free hover to the keyboard window to cancel its pending touch, then
  Accessibility sends normal Back. No text is read, edited, or removed to undo a swipe.
- Recognized contacts, keyboard sessions, foreground focus, and callback freshness are checked
  before cancellation and dismissal. Multi-touch, vertical motion, stale callbacks, and a
  locked or inactive screen cannot trigger dismissal. Pixel edge contacts can start with a
  temporary palm label but must become a finger before recognition.
- Samsung now requests the interactive window metadata the detector needs when the prototype
  is enabled. Pixel retains its existing window request. Bounded diagnostics distinguish raw
  recognition, window availability, hover delivery, and keyboard visibility without app text.
- Rohit physically confirmed clean keyboard dismissal on Pixel 11 Pro and Samsung Fold with
  Gboard. Existing settings survived the in-place updates. The recorded Pixel swipe traces and
  non-Pixel window-request regression are covered by unit tests. Other devices remain untested.
- All 271 unit tests, lint, debug assembly, and APK signing checks passed for the release source.
  The existing lint baseline still covers three Bluetooth permission findings.

### 0.36.9 development build

- Quick Controls now shows Pause while media is playing and Play when it is paused. The icon
  and accessibility label follow actual media activity, including changes outside the panel.
- Both the Accessibility overlay and fallback panel observe playback only while visible.
- Rohit physically confirmed the icon on Pixel 11 Pro. The in-place test update preserved all
  71 saved preferences and the enabled Accessibility configuration.
- All 244 unit tests, lint, and debug assembly passed. The existing lint baseline still covers
  three Bluetooth permission findings.

### 0.36.8 development build

- Restores three-finger screenshots and single-swipe fullscreen landscape Home after Android
  reconnects the Accessibility service. A delayed callback could let a destroyed service take
  ownership of the shared raw-touch monitor, leaving the active service without gesture events.
- Only the current Accessibility service can connect, retry, or receive raw-touch callbacks.
  A new connection explicitly registers its callback even when the helper is already running,
  and late teardown from an older service cannot disconnect its replacement.
- Rohit physically confirmed both gestures work again on Pixel 11 Pro. Automated checks covered
  three same-process Accessibility reconnects, delayed callbacks, and two in-place APK updates.
  All 71 saved app preferences and the enabled Accessibility configuration were preserved.
- All 244 unit tests, lint, and debug assembly passed, including four service ownership tests.
  Quick Controls Home dismissal was also checked. Earlier Quick Controls connection, Oppo Visual
  Recents compatibility, and Pixel blur fixes remain in this release. Other manufacturers were
  not physically retested; the existing Bluetooth lint baseline and rapid repeated tap-through
  limitation remain.

### 0.36.7 development build

- On Oppo CPH2797 running Android 16, opening Visual Recents in 0.36.5 caused ColorOS to
  remove Gesture Control from the enabled accessibility services after about two seconds.
  The app process stayed alive; the system logged `notifyFraudFloatingWindow` followed by
  `closeAccessibilityAndReport`. Fullscreen geometry introduced in `442b7f4` covered the
  native status bar even on devices that do not capture a replacement status-bar layer.
- Restore the previous status-bar offset, matching window height, and cutout/layout limits
  whenever that capture is absent. Pixel's captured status-bar overlay and edge-to-edge blur
  keep their existing geometry. System protection settings are unchanged.
- Automated Oppo checks passed a 30-second Home hold, a 15-second hold over Settings, repeated
  openings, Home/backdrop dismissal, and launching Settings from its recent-app card, with
  Accessibility still enabled. All 33 saved preferences remained byte-identical. All 240 unit
  tests, debug assembly, and lint passed with the existing three-error Bluetooth lint baseline.
- Rohit accepted the fix and confirmed the Pixel 11 Pro regression check before publication.
  The same test APK was installed on Pixel with all saved preferences preserved.

### 0.36.6 development build

- Quick Controls connects to Shiiki while Gesture Control is enabled, before the panel opens.
  It reuses the helper after an app restart, retries interrupted connections with bounded
  backoff, and keeps brightness ready without waiting for the next panel opening.
- Stopping Shiiki or denying its permission clears the old connection and ADB port and shows
  the unavailable state. Gesture Control reconnects when Shiiki returns; it does not start
  Shiiki itself after a phone reboot.
- Quick Controls now dismisses on the initial outside touch of a system Home swipe, matching
  Quick Apps. The bounds check ignores misclassified touches inside the panel and leaves
  ordinary slider drags and toolbar actions intact.
- Pixel 11 Pro checks covered helper recovery, app-process restart, recorded Home transitions,
  brightness and both volume sliders, and toolbar interaction. All 71 saved app preferences
  were preserved, and test brightness and volume changes were restored. Rohit approved
  committing both fixes and publishing them after the Pixel test build.
- All 240 unit tests, lint, and debug assembly passed. The existing lint baseline still covers
  three Bluetooth permission findings. Other manufacturers were not physically retested, and
  the known rapid repeated tap-through limitation remains.

### 0.36.5 development build

- Adds the optional **Fullscreen landscape Home** switch. With gesture navigation, swipe up
  once from the bottom edge near the middle to go Home while a fullscreen landscape app hides
  the navigation pill. Requires Accessibility and Shiiki; the switch defaults off on new setups.
- Observes the existing raw touchscreen stream without adding a touch-blocking overlay.
  It remembers navigation visibility at touch-down and invokes Home after a deliberate released
  swipe, while excluding taps, short reveals, long holds, corner swipes, and multi-finger input.
- Uses the live display rotation and Android window metrics. A recorded Pixel swipe verifies
  that ROTATION_90 starts at raw X=0; the overlay's own insets cannot identify pill visibility.
- Rohit physically accepted first-swipe Home in YouTube on Pixel 11 Pro running Android 17
  and approved publication on 2026-09-07. The feature applies across fullscreen apps; other
  players, reverse landscape, and other manufacturers have not been physically validated.
- All 224 unit tests and debug assembly passed, including 11 landscape gesture tests. All 70
  existing preferences were preserved; only the new switch was enabled on the test Pixel.
  Lint retains the three pre-existing Bluetooth `MissingPermission` errors in unchanged Quick
  Controls code. The known rapid repeated tap-through limitation remains.

### 0.36.4 development build

- Visual Recents now blurs the Pixel home screen all the way behind the status bar while
  keeping the time, notification, signal, and battery icons sharp and at their original brightness.
- On Pixels running Android 14 or later, capture SystemUI's separate status-bar window instead
  of repainting a display crop containing sharp wallpaper. Preserve the captured transparency
  and retain the full-screen geometry from the preceding visual polish.
- Window retrieval uses only type and bounds to identify the status bar; no app accessibility
  node content is read. Older and other-manufacturer capture paths remain available, and a
  bounded fallback prevents an unavailable SystemUI capture from delaying the switcher.
- Rohit physically accepted the home-screen fix on Pixel 11 Pro and approved publication on
  2026-09-07. Automated device checks also covered Play Store, the snapshot fallback when live
  blur is disabled, and restoration to live blur. Saved blur strength and gesture bindings remain.
- All 213 unit tests and debug assembly passed. Lint still reports three pre-existing Bluetooth
  `MissingPermission` errors in the unchanged `QuickControlOverlay.kt`; this release does not
  change Bluetooth behavior or the known rapid repeated tap-through limitation.

### 0.34.6 development build

- Gives each tap replay ownership of its temporary handle removal, so an older completion or
  watchdog cannot restore a handle during a newer tap. Successful restoration cancels the watchdog.
- Keeps touch/replay diagnostics and the earlier replay timing. Experimental 0.34.3–0.34.5
  synchronization and visibility changes were reverted after physical testing failed.
- Rohit reported the running 0.34.6 build felt good in normal use and approved committing and
  publishing it on 2026-09-05 with the known limitation: rapid repeated taps can still be lost.
- In the blank receiver probe, slow taps passed 32/32 and fast alternating 1010 passed 24/24.
  Very fast repeated taps (85 ms target spacing) received only 6–7 of 12. The next original
  touch cancelled the prior replay at the receiver despite its completed callback. Actual keyboard
  acceptance across typing speeds remains incomplete; this release is not a complete tap-through fix.
- `tap-probe` is a separate local diagnostic app, not part of the Gesture Control APK.
  Test details and results are in `docs/tap-through-investigation.md`.

### 0.34.2 local test build

- Each tap replay now owns its temporary handle removal. A delayed callback from an older tap
  cannot restore the handle during a newer tap, and successful restoration cancels its watchdog.
- When Gesture diagnostics is enabled, the `GestureTap` log reports touch classification,
  Android cancellation, replay completion/rejection, and handle restoration using only relative
  movement and timing. It records no key values, text, app names, or screen coordinates.
- Tap thresholds and keyboard behavior are unchanged. Intermittent isolated keyboard-edge misses
  still need reproduction; this local candidate fixes the identified callback race and adds the
  evidence needed to distinguish other causes.

### 0.34.1 development build

- Quick Controls now has an icon-only toolbar to the left, matching Quick Apps and keeping the
  controls card at its original size and position. Tap the rearrange icon, select a small control,
  move it with the arrows, then tap the checkmark to resume normal actions.
- Moves cross row boundaries and save immediately to the same order used in app settings.
  Hidden controls retain their saved slots. Brightness and volume stay in their fixed modules.

### 0.33.3 development build

- The violet Long-lock crossbar now marks the exact configured shared Long distance from the
  original touch-down point. A 64 dp setting therefore always draws a 64 dp threshold, regardless
  of how far the live thumb travels while the confirmation timer finishes. Coaching text now
  labels the fixed lock distance and changing finger or release distance separately.
- Completed Practice feedback no longer clears immediately on finger-up. The fixed threshold,
  live release position, gesture path, cancel zone, and result message remain available for review
  until the next practice swipe begins or Gesture Control leaves the foreground.

### 0.33.2 development build

- Gesture touch points recorded in absolute screen coordinates are now translated into the
  feedback window's local canvas coordinates before drawing. This removes the system-inset-sized
  downward offset that could place the live dot and locked endpoint below the actual thumb.
- The same conversion is applied consistently to the gesture start, complete path, live Practice
  coaching anchor, completion feedback, and configurable distance previews.

### 0.33.1 development build

- The locked Long guide for an along-edge gesture is now a perfectly vertical rail centered
  between the gesture's starting position and its position when Long locked, so thumb drift can no
  longer leave the guide visibly slanted.
- The fixed Long threshold is shown as a crossbar and label instead of a second dot. One separate
  live dot tracks the thumb's current vertical position on the rail and turns gold in the cancel
  zone, making the locked threshold and live position unambiguous.

### 0.33.0 development build

- Practice mode now makes a Long lock physically visible instead of relying on text alone: a
  violet rail freezes the exact confirmed reach and a `LOCK … dp` marker preserves its distance.
- A separate live finger dot continues moving after the lock, while the return-to-start cancel
  segment is overlaid in gold and the dot turns gold inside that zone.
- The recognizer retains the reliable Long latch against thumb wobble; the new layered guide makes
  the locked point, current finger position, and release-to-cancel area independently readable.

### 0.32.1 development build

- Practice coaching now follows a locked Long gesture all the way back toward its start, updates
  the live distance continuously, and switches to an explicit release-to-cancel message inside the
  return zone instead of leaving the original Long-ready message on screen.
- The old fixed 64 dp Shared Long floor is replaced by the real safety rule: Shared Long remains
  at least 12 dp above the larger of the Short inward and Short along-edge distances. With Short
  distances of 40 and 16 dp, exact Shared Long values from 52 dp—including 63 dp—are now accepted.
- Raising either Short distance automatically raises Shared Long only when needed to preserve that
  separation; Practice suggestions follow the same dynamic minimum and never change it silently.

### 0.32.0 development build

- Opening Gesture Control now automatically enters Practice mode: edge gestures still classify,
  animate, and vibrate, but their assigned actions stay paused until the app leaves the foreground.
- Live coaching identifies the current direction and shows the remaining Short or shared Long
  distance, along with the remaining Long confirmation hold after the distance line is crossed.
- Failed attempts explain short distance, angle, return-to-edge cancellation, or Android touch
  cancellation. Three consistent near-Long attempts can suggest a conservative shared Long value,
  but settings are never changed automatically.
- Successful practice gestures can be retained in Gesture diagnostics when testing diagnostics is
  enabled, including the action that was intentionally paused.

### 0.31.2 development build

- Gesture tuning now clearly separates the two Short activation distances from the shared Long
  distance and confirmation settings used by inward, diagonal, and along-edge gestures.
- Every slider value shown in dp is tappable for exact whole-number entry, including handle,
  cursor, gesture-distance, and per-app outer-strip settings.
- Adjusting a gesture distance briefly draws its physical reach from the center of every visible
  handle. Inward, along-edge, shared Long, and return-to-edge settings use direction-specific live
  guides that disappear automatically after the adjustment stops.

### 0.31.1 development build

- The lowest-handle short swipe now stops overriding its configured action as soon as the keyboard
  is dismissed instead of continuing to send Back from a stale cached keyboard state.
- Keyboard visibility refreshes for both window-state and window-list changes, and the app performs
  one final live IME check before dispatching each recognized gesture.

### 0.31.0 development build

- Quick Apps keeps its immediate one-tap behavior: tapping an app icon still opens that app
  normally with no extra menu or confirmation.
- Long-pressing a real app icon now reveals one device-specific floating action: Samsung Pop-up
  view, Oppo-family Floating window, or Pixel App bubble. Shortcuts and folders are unchanged.
- The floating action reuses an existing recent task when available and can prepare a new app task
  when needed, while preserving the proven OEM-specific Visual Recents launch paths.

### 0.30.1 development build

- Quick Apps now keeps destructive editing and safe rearranging in two separate live-panel modes.
  The dedicated Rearrange button sits beside Settings, so moving apps never requires entering the
  minus-badge removal screen.
- Rearrange mode removes every minus badge before an app can be selected, shows only safe movement
  controls, and continues to support both the main grid and apps inside folders.

### 0.30.0 development build

- Quick Apps can now be rearranged directly from its live floating panel without opening Gesture
  Control. Tap the existing settings button, select an app, and use the side arrows to move it one
  grid position at a time; the order saves immediately.
- The same live ordering controls work inside Quick Apps folders. Temporarily unavailable apps stay
  in the saved selection rather than being discarded while visible apps are reordered around them.
- Normal app tiles remain one-tap launchers outside edit mode, and the selected tile receives a
  clear accent outline while it is being moved.

### 0.29.0 development build

- Visual Recents adds **Open in split screen** beside each OEM floating-window action on Pixel,
  Samsung, and Oppo-family devices.
- The selected recent app enters the top/left split stage while the app already visible beneath
  Visual Recents stays in the other half, using Android's current Window Manager Shell controller.
- Every app menu now follows one consistent order: App info, Force stop, the device's floating
  action, and Split screen.
- The action verifies that the device exposes the modern split-task command and reports a clear
  failure without falling back to a fullscreen launch.

### 0.28.2 development build

- Pixel Visual Recents now includes **Open as app bubble**. It uses Android's conversation-bubble
  container with the selected app's own icon, then hands the bubble task to that app so it remains
  above other apps instead of opening fullscreen.
- Oppo/ColorOS 16 floating windows now use the exact recent-task bundle emitted by the current
  System Launcher: the selected task id, Flexible Window launch flag, and recents task metadata.
- Floating-window failures no longer blame the selected app when the OEM launch bridge itself was
  unable to complete the request.

### 0.28.0 development build

- Visual Recents now offers Samsung **Pop-up view** and ColorOS/OxygenOS/realme
  **Floating window** actions from the app menu. Pixel stays unchanged because its Android 17 app
  bubbles use a separate Launcher/System UI path rather than Android's freeform task launch.
- Floating windows open with centered, device-shaped bounds: tall phone windows stay roomy, while
  unfolded wide screens get a narrower movable window.

### 0.27.1 development build

- Visual Recents now derives its card height, top spacing, rows per page, and page capacity from the
  live window shape. The Pixel phone layout remains three columns by four rows, while an unfolded
  Fold reclaims the large-screen spacer and uses shorter wide-screen previews to fit another
  complete three-card row whenever the measured height allows it.
- Horizontal paging no longer removes a usable row just to make room for page dots. The indicator
  now lives beside the recent-app count in the header, so every page fills the card space first.

### 0.24.1 development build

- FoldBridge can request this app's existing full-screen Visual Recents through one explicit,
  signature-protected companion-app command. GestureControl remains the sole owner of the visual
  overlay, task snapshots, card actions, and Shiiki backend; none of that implementation is copied
  into FoldBridge.
- The command is accepted only while GestureControl's Accessibility service is genuinely connected.
  FoldBridge retains Android's stock Recents as its fallback when this app is unavailable.

### Phase 9 development build

- **Visual task switcher** is now a separate assignable action instead of replacing the existing
  compact **Task switcher list**. The visual choice uses the full screen with no colored outer
  panel, places a Samsung-style three-column recent-task grid over the system wallpaper, and asks
  Android for strong cross-window wallpaper blur.
- Visual cards show the app icon and name above Android's real cached task snapshot. The Shiiki
  backend now requests full-resolution snapshots before OEM low-resolution fallbacks and can
  capture a missing currently visible task while respecting Android's secure/theme-snapshot
  policy. A missing image is identified as unavailable rather than being disguised as a large app
  icon.
- Both recent-task styles dismiss immediately when the screen turns off, and neither can open over
  a locked keyguard screen.

### Phase 8 development build

- A persistent background Accessibility guardian now checks independently about every 15 minutes.
  It distinguishes a configured service from a genuinely live binding, gives Android a short
  normal-reconnect window, and then uses authorized Shiiki access to re-register only Gesture
  Control while preserving every other enabled Accessibility service.
- Live handle windows are checked every minute and rebuilt if Android drops one while the service
  remains connected. Unexpected same-boot process restarts are distinguished from normal app
  upgrades and phone reboots, and recovery is counted only after the live service and handle
  overlays have both been verified.
- Successful automatic repairs leave a **Gesture Control recovered** notification in the tray so
  the event is visible later without opening the app. Failed repairs leave a rate-limited attention
  notification instead. A compact Reliability card shows the last verified recovery, repair count,
  notification permission, and a manual **Check & repair** action.

### Phase 7 development build

- Pixel brightness now follows Android's perceptual slider curve instead of treating its position
  as a raw linear display value. Reopening Quick Controls reads Android's own displayed percentage,
  so the slider resumes at the real position without dead travel; Samsung keeps its verified scale.
- Samsung's protected adaptive-brightness key can no longer crash the app process. The slider uses
  Samsung's live display-controller command through the warm Shiiki worker, coalesces writes during
  a drag, and guards every direct Android settings write against OEM security exceptions.
- Task switcher labels and status text stay readable across every theme. Its Shiiki worker connection
  and last successful recent-task list now remain warm while the Accessibility service is active,
  so reopening the panel is immediate instead of repeating the connection screen.
- Quick Controls now treats only the surrounding scrim as an outside tap. Sliders, media buttons,
  and toggles stay interactive without dismissing the panel, and its Shiiki control connection
  remains warm between openings instead of briefly interrupting privileged actions.
- The Task switcher action opens a large glass grid of up to ten actual recent Android tasks over
  the current screen. Each card combines the app icon and name with Android's cached task preview;
  protected or unavailable previews fall back to a themed icon card. Phones use two columns while
  Folds and other wide displays use three. Tapping a card restores that exact task and closes the
  panel. Empty or non-launchable task records are omitted, and Shiiki supplies the privileged
  recent-task and snapshot access Android withholds from ordinary apps.
- A new Widget panel action opens a large floating frosted-glass surface over the current app.
  Each page starts blank, accepts real interactive Android home-screen widgets, and can be swiped
  horizontally without replacing the launcher. Touching and holding the panel exposes Add page,
  Add widget, and configurable Compact, Standard, or Large pop-up sizes. Populated widgets keep
  their complete touch stream for scrolling and interaction; hold the page-dot strip to edit them.
  Opening an event or other widget destination dismisses the panel as Android changes windows.
- Two mirrored left-edge handles join the existing two right-edge handles. All four handles have
  independent enable switches, six action assignments, touch width, length, position, visible
  thickness, edge inset, color, and opacity. The left handles default off so installing an update
  does not unexpectedly replace Android's left-edge Back gesture.
- Left-edge gestures swipe inward to the right, including mirrored diagonal arrows and feedback.
  Each side receives its own Android gesture-exclusion budget, and upper/lower handles are kept
  clear of one another only on their own side.
- A compact Handles card exposes all four enable switches together. Disabled handles are hidden
  and do not capture touches, while their saved actions and appearance remain configurable.

- Gesture feedback now appears immediately as a smooth circular badge offset from the fingertip,
  stays visible when a swipe changes from short to long, pulses at the long threshold, and lingers
  briefly after completion. Arrow, circle-outline, and circle-fill colors are independently
  configurable from a ten-color palette.
- The large action, Quick panel, handle, and gesture-tuning groups are collapsed by default and
  expand with a tap, keeping the main screen compact while preserving every setting.
- Testing diagnostics are enabled by default and explain captured misses with a brief overlay
  chip. A privacy-safe history keeps the latest 20 handle-started attempts with their distance,
  duration, signed angle, direction, action, and result; no coordinates or foreground-app data
  are stored.
- Gesture angles now use an OHO-style five-sector editor with independently draggable upward and
  downward boundaries. The existing 18° / 44° / 56° / 44° / 18° recognition map remains the
  default, and the chosen short direction carries into a long gesture.
- Two non-overlapping right-side handles remain enabled by default. Each handle has its own six
  action assignments, touch width, length, position, visible thickness, edge inset, color, and
  opacity. Handle 2 starts near the bottom and every handle can be disabled independently.
- A master power switch at the top of the app pauses or restores all handles immediately without
  disabling the Accessibility service.
- Android normally grants third-party apps only about 200 dp of protected right-edge gesture area.
  The standard mode shares that protected budget between the two handles on each edge. An optional Shiiki-powered
  full-length mode hands Android's right-side Back gesture to Gesture Control while preserving
  Android Back on the left edge; switching the app off restores the phone's original right-edge
  setting.

- Every short and long direction has an independent action selector. Short straight inward retains
  Android Back by default on every handle; the other five gestures safely default to no action.
- Available actions are Back, Home, Recents, launch a chosen installed app, Android's volume panel,
  the app's compact brightness panel, an OHO-style Quick control panel, a customizable Quick apps
  popup, the swipeable Widget panel, compact Task switcher list, full-screen Visual task switcher,
  and no action.
- Quick controls combine brightness, grouped media volume and playback, three-state
  sound/vibrate/silent, rotation, screenshot, Wi-Fi, Bluetooth, mobile hotspot, Cast, and
  adaptive-brightness shortcuts in one floating panel. Every module can be shown or hidden.
  When the maintained [thedjchi Shizuku fork](https://github.com/thedjchi/Shizuku) (Shiiki) is
  running and authorized, Wi-Fi, Bluetooth, mobile hotspot, and ringer mode use its
  ADB/root-backed service. Mobile hotspot now starts and stops directly through Android's
  tethering Binder instead of opening the Hotspot settings screen.
- Quick Apps is an ordered, borderless icon-only grid of any installed apps the user selects. A
  blue-glass settings button beside the popup opens an OHO-style icon picker with instant
  add/remove, selected markers, Clear, and keyboard-ready search. Back returns to the refreshed
  popup over the unchanged screen. The popup listens for every selection change while the editor
  is open and also performs an explicit refresh when the editor closes. The original editor in the
  main app remains available too.
- The brightness panel supports manual and adaptive brightness. Android requests one-time Modify
  system settings access before the slider can change system brightness.
- Compact animated single arrows identify short directions and double chevrons identify long
  directions. Their position and direction are eased, then they drift and fade cleanly when the
  gesture finishes. The full finger path is optional and disabled by default.
- Brightness, Quick controls, and Quick apps use compact blue glass panels with Android's real
  background blur on supported devices. They open in a dedicated translucent panel task, leaving
  the app or screen underneath visible and returning to it unchanged when the panel closes.
- Crossing the configurable Long upgrade distance starts a short confirmation timer. Releasing
  before its vibration remains Short; after the vibration, Long is locked against ordinary thumb
  wobble unless the finger returns to the edge cancel zone. A zero-millisecond confirmation turns
  it into distance-only recognition.
- Short and long gestures each have an independent Quick action switch. When enabled, the action
  runs once as soon as its configured threshold is reached instead of waiting for finger release;
  a quick short action consumes that swipe before it can become long. Both switches default off.
- Handle controls update live and remain independent across both sides and both vertical slots.
- Minimum gesture distance, Long upgrade distance and confirmation time, the five-sector direction
  map, cancel zone, haptics, direction
  arrows, diagnostics, and path visibility are configurable without rebuilding.
- The accessibility service cannot retrieve window content and the app has no Internet permission.
  Shiiki access is requested only for privileged Quick controls or optional full-length edge mode.

### Build

```sh
JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" \
  ./gradlew --no-daemon testDebugUnitTest lintDebug assembleDebug
```

Physical Samsung Z Fold 8 and Pixel 9 Pro gesture-navigation acceptance is pending until the
development APK is installed and tested on those phones.
