# Homey for Garmin: notes for Claude

Read this first. The project was started on 2026-12-14 and has moved between computers, so this file holds what earlier conversations knew. This repository is public: keep personal details (names, paths with user names, IPs, Homey IDs, keys) out of it. [README.md](README.md) is the user guide; this file covers status, decisions and pitfalls.

## The user and the goal

- Hardware: a **Homey Pro (Early 2023)**, a **fēnix 8 Solar 51 mm** watch and a **Pixel 10 Pro Fold** phone (Android 17).
  - The watch's USB ID is 091E:51B5 = part 006-B4533, which is Connect IQ device `fenix8solar51mm`. It has no LTE.
  - The phone has Garmin Connect and the Connect IQ app. It has two displays, so `adb screencap` needs `-d <display id>`. Other apps on it can show unrelated toast popups.
- The goal is to control Homey from the watch: toggle devices on/off, and set blinds by position (or open/close; the user's blinds have no stop).
  - It must work over Bluetooth through the phone.
  - Using the watch's own Wi-Fi without the phone is a bonus.
  - The user also wants control from the phone, and wants it to look nicer than the existing community app.
- The user is not a developer. Explain in plain words and give exact clicks.
- Never ask for the Homey API key in chat: the user types it into the phone app. If a key ends up in `watch/resources/settings/properties.xml`, that file and any build must not be shared.

## Status (2026-12-15)

Working on the user's real Homey: settings sent from the phone, the watch loads starred devices, and switching a light on/off from the watch works.

Built and covered by unit tests (and phone screenshots), not all tried on the real devices yet:

- Phone: Material 3 Expressive, glass bar (Controls / Flows / Sorting / Settings) with a watch button beside it, two-pane unfolded layout. Controls: on/off, dimmers, light colour and white temperature, blinds (slider, or Open/Close), thermostats, sensors, groups, home/away card, "On your watch" card, Batteries screen (battery button with a low-battery badge). Flows tab by folder. Sorting tab: drag order, two layouts (One list / By room), room order, Sort A–Z with Undo, remove with X; new groups are starred. Settings: connection, appearance, watch glance and lights-on warning, "On your watch" (buzz, home/away, "Who are you?", watch face), Groups editor, Send to watch, missing-permission card. Home-screen widget. Essentials Island card.
- Watch: device list with coloured icons (three-look blind icons) and the connection icon, blind and dimmer drag screens, thermostat menu and temperature screen, read-only sensors with a detail screen, starred Flows, groups (a row controls the whole group), a "Flows" row in the By room layout, list layouts (one list / by room; the watch also still understands room headings, which the phone no longer offers), glance lines chosen on the phone, accent colour from the phone, lights-on warning with presence and a 15-minute background check, API key permission row, home/away row, buzz, watch-face complication, "Saved" list when offline.

Changed on 2026-12-27 without the Connect IQ SDK, so never compiled: `Devices.temperature` rounds whole negative temperatures properly (−5° showed as "-4°"), with a check in `HomeyTests.mc`. Build and run the watch tests before sideloading.

Still to test on the real devices:

- thermostat control;
- opening on the saved list with "Updating", two reads at a time over Bluetooth (watch for -101), and the re-read about 2 s after a change (thermostat mode/fan after power);
- control over watch Wi-Fi without the phone;
- blind direction (the apps assume 0% = closed, 100% = open);
- the reply shape of `GET /api/manager/presence/<id>/present` (the docs only say "any"; both apps accept true/false, quoted or not, or an object with `value`/`present`, then fall back to `GET /api/manager/users/user/<id>` `present`);
- the complication updating from the background service;
- the widget on the real phone;
- the Essentials Island: allowing it, the card, whether the page's height, colours and camera space are right (folded and unfolded), taps not opening the app, blinds, and what the thermostat row does (only tested with a pretend Essentials). The card, folded page and thermostat row look right on the phone (2026-12-27);
- Sorting drag on the real phone.

API key permissions, as in `Permissions.kt` (`neededPermissions`) and `Permissions.mc`:

- Always needed: *View devices* (`homey.device.readonly`), *Control devices* (`homey.device.control`), *View Flows* (`homey.flow.readonly`), *Start Flows* (`homey.flow.start`).
- Optional: *View zones* (`homey.zone.readonly`), groups by room.
- Lights-on warning that depends on who is away: *View presence* (`homey.presence.readonly`) + *View users* (`homey.user.readonly`).
- Home/away row: *Change presence* (`homey.presence`, which also covers View presence) + *View users*.

A debug build signed on a different computer can't update the installed phone app: Android asks to uninstall the old one first.

## Releases (phone app only)

- Every push to `main` that touches `android/`, `ci/` or the workflow runs the unit tests, opens the app on an emulator (`ci/try.sh`) and, if both pass, publishes `HomeyWatch.apk` as a GitHub release. The user installs that on the phone, without a laptop.
- It's the release build, so `run-as` and other debugging over USB don't work with it. The version code is the number of commits, so never rewrite `main`'s history.
- The signing key is only in the repository's `HOMEY_KEYSTORE` secret and in the file the user was given on 2026-12-27 (a base64 PKCS12 keystore, alias `homey`). Never commit it: this repository is public. Without the secret a push is only tested. The workflow refuses any other key (`KEY_SHA256`). If it's lost, a new key means uninstalling once.
- A build from a computer has another key: it can't install over a release, or the other way round, without uninstalling (which erases the settings).
- `ci/try.sh` failed once on 2026-12-27 without a crash (Settings never seen) and passed on a second try of the same APK; the cause isn't known. It now prints what was on screen.

## Setting up a new computer

The current laptop was set up on 2026-12-15 (`<you>` = the Windows user name):

- JDK: `C:\Program Files\Eclipse Adoptium\jdk-17.0.21.10002-hotspot` (JAVA_HOME is set machine-wide).
- Connect IQ SDK 9.3.1: `%APPDATA%\Garmin\ConnectIQ\Sdks\connectiq-sdk-win-9.3.1-2026-12-07-7ab200325`. The SDK Manager is unzipped in `%LOCALAPPDATA%\Programs\ConnectIQ-SDK-Manager`, with a Start menu shortcut.
- Developer key: `C:\Users\<you>\.garmin\developer_key.der`.
- Git: `C:\Program Files\Git\cmd\git.exe` (not on PATH in Claude's shell; use the full path).
- Android SDK: `%LOCALAPPDATA%\Android\Sdk`. Android Studio is in `C:\Program Files\Android\Android Studio`.
- **adb pitfall:** from Claude's shell, `adb start-server` (and any adb command that auto-starts it) hangs forever. Run `adb nodaemon server` as a background task first, then the other adb commands work.

`.vscode/settings.json` and `android/local.properties` hold this machine's paths and are git-ignored. On a new machine, copy `.vscode/settings.example.json` to `.vscode/settings.json` and fill in the paths, and let Android Studio create `local.properties`.

- **Java 17** (Temurin). Set `JAVA_HOME` and put its `bin` on PATH.
- **Garmin Connect IQ SDK Manager**. The user signs in with their Garmin account, then downloads the latest SDK (9.3.1 was used) and the fēnix 8 Solar devices.
- **VS Code** with the **Monkey C** extension (Garmin).
- **Developer key**: each computer has its own. Make a new one with "Monkey C: Generate a Developer Key" and keep it outside the project; `*.der` and `*.pem` are git-ignored. A different key only matters for Store publishing, not for sideloading.
- **Android Studio**. Let it install the SDK. It needs platform 37.x (with `compileSdkMinor = 2`, AGP fetches Platform 37.2) and build-tools 37.0.0.
  - Accepting the Android SDK licence needs the user's OK.
- The phone needs **USB debugging** allowed for the new computer: there is a prompt on the phone.

## Build, test, run

Watch: SDK = `<Connect IQ SDK folder>` (`%APPDATA%\Garmin\ConnectIQ\Sdks\...`).

```text
java -Xms1g -Dfile.encoding=UTF-8 -jar <SDK>/bin/monkeybrains.jar -o bin/HomeyApp-fenix8solar51mm.prg -f watch/monkey.jungle -y <developer_key.der> -d fenix8solar51mm -w
```

- In PowerShell, quote `"-Dfile.encoding=UTF-8"`. Products: `fenix8solar47mm` and `fenix8solar51mm` (`watch/manifest.xml`).
- Add `--unit-test` for a test build and write it to `%TEMP%`, never `bin/`. Don't put a test build on the watch.
- To run tests, start `<SDK>/bin/simulator.exe`, then run `java -classpath <SDK>/bin/monkeybrains.jar com.garmin.monkeybrains.monkeydodeux.MonkeyDoDeux -f <prg> -d fenix8solar51mm -s <SDK>/bin/shell.exe -t`.
- Test counts (2026-12-15): watch 49 `(:test)` functions in `watch/source/HomeyTests.mc`; phone (2026-12-27) see `android/app/src/test`; the screenshots are in `ScreenshotTest.kt`.

Phone (from `android/`):

- `gradlew assembleDebug` builds `app/build/outputs/apk/debug/app-debug.apk`.
- `gradlew testDebugUnitTest` runs the unit tests.
- `gradlew recordRoborazziDebug` writes screenshots to `app/build/outputs/roborazzi/`.
- Install and open with `adb install -r <apk>`, then `adb shell am start -n dev.garminhomey.companion/.MainActivity`.
- In Git Bash, set `MSYS_NO_PATHCONV=1` before `adb push`/`shell` with `/sdcard/...` paths. Otherwise Git Bash rewrites them.

## How it fits together

- **The watch talks to Homey itself** with `Communications.makeWebRequest`. On a phone connection the request goes through Garmin Connect; on watch Wi-Fi it goes direct. That is why there is no relay through the phone app.
  - It tries the local URL `https://<ip-with-dashes>.homey.homeylocal.com` first, then the cloud URL `https://<homeyId>.connect.athom.com`. It remembers which worked (Storage `baseIndex`).
  - It uses a Bearer API key.
- **Homey Web API** calls (see the header of `HomeyApi.mc`):
  - `GET /api/manager/devices/device/` returns an object keyed by ID with `name`, `zone`, and `capabilitiesObj.<cap>.value`. `GET /api/manager/devices/device/<id>` fetches one device.
  - `GET /api/manager/zones/zone/` (phone app only).
  - `PUT /api/manager/devices/device/<id>/capability/<cap>` with body `{"value": …}`. The background reads `GET .../capability/<cap>` (small replies, `Warn.mc`, `Comp.mc`).
  - `POST /api/manager/flow/flow/<id>/trigger` (or `advancedflow`) starts a Flow.
  - `GET /api/manager/sessions/session/me` gives the key's scopes (permission warnings).
  - `GET /api/manager/users/user/<id>`, and `GET`/`PUT /api/manager/presence/<id>/present` (`{"value": true/false}`) for the away warning and the home/away row.
  - Capabilities used: `onoff`, `dim`, `windowcoverings_set` (0..1), `windowcoverings_state` (up/idle/down), `windowcoverings_closed`, `target_temperature`, `thermostat_mode` (and enums with "mode"/"fan" in the id), `measure_temperature`, `measure_humidity`, `measure_battery`, `alarm_contact`, `alarm_motion`, `alarm_battery`; the phone also uses `light_hue` and friends for colour (see `Devices.mc` / `Devices.kt`).
- **Phone → watch settings.** Sideloaded apps can't use Garmin Connect's settings screen, so the phone app sends them. It uses the Connect IQ Mobile SDK `sendMessage` with `{"type":"config", "url", "cloud", "key", "favs", ...}`. The full list of keys is in the header comment of `watch/source/PhoneLink.mc` (the reference): also `glance`, `accent`, `flows`, `groups`, `extra`, `warn` `{on, devices, when, user}`, `buzz`, `presence` `{on, user}`, `comp` `{show, id}`, `order` and `layout` `{mode, rooms}`. The phone side is `GarminLink.kt`.
  - The watch's `PhoneLink.mc` stores them in Storage (`cfgUrl`, `cfgCloud`, `cfgKey`, `favs`, ...). These override `properties.xml`. A message without a key is ignored.
  - The watch registers for phone messages only in app mode, not in the glance.
- **Starred devices and order.** Stars (devices, groups, Flows) choose what is sent; `favs` can hold group ids (`g:...`). The Sorting tab's `order` (`reconcileOrder(settings.watchOrder, ...)` in `GarminLink.kt`) and `layout` decide the watch's rows (`ListPlan.mc`: one list, or room folders with a last "Other" room, called "By room" on the phone; the watch still handles "headings", but the phone sends a saved "headings" as folders, see `layoutChoice` in `Settings.kt`). Without `order` (older phone app) the watch uses flows, then favs, as one list. With nothing starred, the watch shows all devices sorted by name.
- **Groups.** Made in the phone's Settings › Groups (`Groups.kt`), starred on Controls. Sent as `groups` `[[id "g:...", name, type, [member ids]], ...]`, type `onoff`/`dim`/`position`/`updown`; members that aren't starred themselves come in `extra` (loaded, no row of their own). On the watch a group row controls the whole group like one device (`DeviceMenuDelegate.controlGroup`; there is no group screen). New groups are starred on the phone (`saveGroup`), and groups from before were starred once (`groupsStarred`). In folders mode the flows go into one "Flows" row (`ListPlan.FLOWS`, `DeviceMenu.openFlows`).
- **Launch and refresh** (`Sync.mc`, 2026-12-15): with a saved list (Storage `devices`) and settings, the app opens straight on the list titled "Updating" (`HomeyApp.getInitialView` → `DeviceMenu.build`, `Launch.refresh`) and reads each starred device again, rows on screen first (`DeviceMenu.shownOrder`), one at a time until an address answers (`Net.confirmed`), then two at a time; a -101 (`BLE_QUEUE_FULL`) drops to one at a time and retries after 1 s. Fresh values are copied into the shown entries in place (`Devices.copyInto`); the menu is rebuilt only if the devices changed (or new settings came): at once if the list is on top, else when it is back (`DeviceMenu.pendingList`, `DeviceList.onShow`; saves use `Devices.saveCurrent` so an older list never overwrites it), keeping the last tapped row in focus. Reads pause while a change is on its way, and a change that gets -101 is sent once more after 0.7 s (`HomeyRequest.retryFull`, `Net.full`). Then `AfterLoad`: key scopes (hourly), warning presence (15 min), home/away (5 min). Without a saved list, `StatusView` loads the same way and shows the list as soon as devices are in. After every accepted change (`CapabilityAction`, `DimAction`, `ClimateAction` call `Sync.get().begin/end`), the device is read again 1.8 s later, one read at a time, only while no other request is open (`Net.open`, `Net.idle`); a reply is ignored if a change to that device started after the read was sent or is still on its way (`Sync.isStale`). An open thermostat menu follows (`ThermostatMenu.refreshOpen`).
- **Phone, after a change** (2026-12-27): a dimmable light or thermostat is read again 2 s later (`readBack` in `HomeyViewModel.kt`), like on the watch, as dimming can switch a light on. Several quick changes that all fail go back to what Homey is known to have, not to the row the last tap was made on: `presenceHas`, `onTheirWay` in `WidgetStore.kt`, `homeyHas` in `IslandControls.kt`. A widget refresh never overwrites a row that changed while it was reading (`refreshedRows`).
- **Phone, which address** (`HomeyApi.request`): a Flow (the only POST) isn't sent to the other address once the first has connected, or it could start twice. A read that the cloud answers with 502 to 504 is tried at the other address. The watch does neither yet.
- **Background service** (`HomeyService` in `Warn.mc`, returned by `HomeyApp.getServiceDelegate`, registered in `Warn.mc`): a temporal event every 15 minutes while the app is closed runs the lights-on warning check (`WarnCheck`), then the complication values (`CompCheck`). Runs get 30 s, so no new requests after about 18-20 s; exit data is limited to about 8 KB, so results are stored and only a small note goes back. Needs the `Background` permission in `manifest.xml`.
- **Complication** (`Comp.mc`, `CompPlan.mc`, `resources/complications/complications.xml`, `ComplicationPublisher` permission): the phone's `comp` `{show: lights|device|temp|battery, id}` becomes a plan worked out when devices are saved; "battery" is a fixed text (the background doesn't read batteries). Phone: Settings › On your watch › On your watch face (`WatchSettings.kt`).
- **Home/away** (`Presence.mc`): the phone's `presence` `{on, user}`; the row reads and sets the user's presence. **Buzz** (`Buzz.mc`): one pulse on success, two on failure, app only; `buzz` false turns it off.
- **Widget** (`widget/`): a Glance app widget of the starred devices, refreshed by WorkManager every 30 minutes (`WidgetWorker.kt`).
- **Essentials Island** (`island/`, 2026-12-27; [design](docs/superpowers/specs/2026-12-27-essentials-island-design.md)): a "Homey" card in the Brief that opens a page of up to 8 devices or groups (`Settings.islandIds`, separate from stars); never a pill.
  - It uses Essentials' own provider SDK, copied unchanged into `com/sameerasw/island` (see `NOTICE.txt`) as it isn't published. No Tasker Island Integration, unlike Awake.
  - Since the end of 2026 the Island is an app of its own (`com.sameerasw.island`), and Essentials one of the apps in it. The SDK accepts both; `IslandHome.link` goes by the Island app where that is installed.
  - The Island binds `IslandService` while it runs, once allowed there. `IslandControls` has the logic (tested with a pretend Homey); `IslandHome` makes the one that the app, widget and Island share. Changes are passed around: `syncWidget` and `WidgetWorker` call `adopt`, and `settled` updates the widget.
  - The Island opens the app if a touch gets no answer within about 350 ms, hence `keepAlive` on every touch down. This isn't in the SDK's documentation (Tasker Island Integration's source says so).
  - A thermostat's row (`WidgetRow.climate`, which the widget ignores) has power, − and +, and fan speeds while it's on (`IslandControls.changeClimate`). Only the last target goes to Homey, 0.8 s after the taps stop; when several changes are on their way, the last to finish reads it back, after 2 s, for all. Only Low, Medium and High are offered, as the user asked (`FAN_SPEEDS`); no mode, as it changes once a season.
  - A blind is read again for about 22 s after Open or Close, and shows "Opening…" until its position changes.
- **Watch Storage keys** (what each file reads and writes):
  - From the phone (`PhoneLink.mc`): `cfgUrl`, `cfgCloud`, `cfgKey`, `favs`, `groups`, `extra`, `glance`, `accent`, `flows`, `warn`, `buzz` (stored only when false), `presence`, `comp`, `order`, `layout`.
  - Devices (`Devices.mc`): `devices` (cached list), `summary`, `updated`, `glanceLines`. Connection (`Net.mc`): `baseIndex`.
  - Permissions (`Permissions.mc`): `keyScopes`, `keyScopesAt`.
  - Warning (`Warn.mc`): `warnIds`, `warnOn`, `warnAway`, `warnAwayAt`, `warnLine`, `warnWhy`. Home/away (`Presence.mc`): `presHome`, `presHomeAt` (read again after 5 minutes).
  - Complication (`Comp.mc`, `CompPlan.mc`): `compPlan`, `compVals`, `compText`, `compTried`.
- **App ID** `3e7df91b15cf45fcbc9f0136a88dae3e` must match in `watch/manifest.xml` and `android/.../GarminLink.kt` (`WATCH_APP_ID`). The Android package is `dev.garminhomey.companion`.
- **Memory limits** on the fēnix 8 Solar: app 768 KB, glance 64 KB. Keep the glance code `(:glance)`-annotated and small.

## Things learned the hard way

- **Monkey C callback types**: `makeWebRequest` callbacks must be typed exactly as `onResponse(code as Number, data as Null or Dictionary or String or PersistedContent.Iterator)` (`Net.mc`'s `HomeyRequest` also lists `ByteArray`), with `import Toybox.PersistedContent`. With `Any`, the build fails with "Invalid Method … passed as parameter 4".
- **Android SDK level**: Compose BOM 2026.12 needs compileSdk ≥ 37.1, hence `compileSdk = 37` with `compileSdkMinor = 2`.
- **targetSdk** stays at 35 on purpose, to avoid Android's new local-network permission.
- **Compose deprecations**: use `Slider(state = SliderState(value, steps, range))` (positional constructor arguments) and `OutlinedSecureTextField`; the older forms are deprecated.
- **Theme colours**: Material3 leaks its default purple from a hand-made colour scheme unless every role is set. Since 2026-12-15 `ui/Theme.kt` generates every role instead: Material You (`dynamicDark/LightColorScheme`) or, with "Phone colours" off in Settings, material-kolor's `rememberDynamicColorScheme` from the picked colour.
- **Phone app design (2026-12-15)**: Material 3 Expressive in the style the user asked for, after sameerasw's Essentials app. Folded: a floating bar with Controls, Flows, Sorting and Settings tabs, and a watch button beside it. Since 2026-12-30 it is the glass bar of the user's other apps, Doorman and Awake (`ui/Glass.kt`, tested by `GlassBarTest`), in the app's colours: a lens of clear glass over the open tab, which can be dragged; only an outline before Android 13. Since 2026-12-31 the lens bounces a little as it lands, and *See-through bar* (Settings › Appearance, off at first, Android 13 and up) makes the bar and the watch button frosted glass, with an opacity to choose; Doorman's notes say how it's made. Unlike there, swiping a page does not change the tab, as a finger that lands on a slider would move a real blind or light. Unfolded (≥ 600 dp): `TwoPaneFrame` puts Controls, Flows or Sorting left (with their own bar, `LeftPaneTabs`) and Settings right, split on the hinge (material3-adaptive `currentWindowAdaptiveInfoV2().windowPosture`). Up/down-only blinds have Open and Close but no Stop: the user's Aqara blinds have no stop.
- **Watch: big Homeys**: the full device list is too big for the watch (-402/-403, "Too many devices"). With starred devices, the watch fetches each with `GET /api/manager/devices/device/<id>` (`SyncEngine`/`ListLoad` in `Sync.mc`), so starring devices in the phone app is required on a big Homey.
- **Thermostats (2026-12-15)**: a device with `target_temperature` is a thermostat (checked before `onoff`). Mode is `thermostat_mode` or any enum with "mode" in its id; fan is any enum with "fan" in its id; power is `onoff`. Watch: `Thermostat.mc` (menu + temperature screen); phone: `ui/ThermostatCard.kt`. Not yet tried against the user's real device.
- **Watch touch**: drag events fire for taps and sideways swipes too, so `DragGesture.mc` only counts a drag after 12 px, mostly vertical, and ignores a tap just after a drag. Number fonts have digits only: draw "°" in a text font.
- **Glance (2026-12-15)**: the phone's Settings › Watch glance picks two lines, each "summary", "" (nothing), a starred device id or a starred group id, sent as `"glance"` in the config message. The watch app works the lines out on every save (`Devices.saveGlance` → Storage `glanceLines`), so the glance only reads strings. Phone `ui/GlanceSection.kt` `glanceStatus` must match watch `Devices.shortStatus`.
- **Connection on the watch**: the glance and device list titles show a drawn icon (`Link.mc`, (:glance)): white phone, blue Wi-Fi, grey phone with red line for none. The menu title is a Drawable (`LinkTitle`). The watch turns Wi-Fi on only when needed, so "No phone" doesn't mean controls fail.
- **Simulator**: it can't be driven by sending keystrokes. Use the unit tests, and ask the user to click through the screens.
- **gradlew executable bit**: Git on Windows adds files as 100644. `android/gradlew` is staged with `git add --chmod=+x` so `./gradlew` works on macOS/Linux and CI; if it is ever re-added, check `git ls-files -s android/gradlew` shows 100755. `.gitattributes` keeps it LF and `*.bat` CRLF.
- **Router DNS rebinding protection** can block `homeylocal.com` names at home. The fix is in the README table.
