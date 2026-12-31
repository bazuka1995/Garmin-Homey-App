# Homey for Garmin

Control a Homey Pro from a Garmin fēnix 8 Solar watch and from an Android phone: switch lights and plugs on and off, dim lights, set blinds and thermostats, read sensors and start Flows.

```text
watch/      Garmin watch app with glance and watch-face value (Monkey C)
android/    Android companion app "Homey Watch", with a home-screen widget (Kotlin, Jetpack Compose)
art/        App icon artwork, used by both apps
```

## What you need

- A **Homey Pro** and an account on [my.homey.app](https://my.homey.app).
- A **fēnix 8 Solar** (47 mm or 51 mm).
- An **Android phone** with the **Garmin Connect** app, paired with the watch.
- A **Windows PC** to build and install both apps (see [One-time setup](#one-time-setup)).

## Homey details you need

1. **API key:** go to [my.homey.app](https://my.homey.app), open **Settings → API Keys** and create a new key. Copy the key: Homey only shows it once. Tick these permissions:

   | Permission | Needed for |
   | --- | --- |
   | *View devices* | Always |
   | *Control devices* | Always |
   | *View Flows* | Always (the Flows tab and Flows on the watch) |
   | *Start Flows* | Always |
   | *View zones* | Optional: groups devices by room |
   | *View presence* and *View users* | Only for a lights-on warning that depends on who is away |
   | *Change presence* and *View users* | Only for the home/away switch |

   If the key lacks something, the phone app shows a red **Key permissions** chip on Controls and a red card in Settings listing what is missing, and the watch shows a **Key missing permissions** row.
2. **Local IP address** of your Homey, for example `192.168.1.20`. You can find it in the Homey app's settings or in your router's list of devices.
3. **Homey ID** (optional, for use away from home): the long code in the address bar when you're signed in to my.homey.app.

You type these into the phone app once, and it sends them to the watch.

## Keeping your API key private

Anyone with the key can control your home.

- Type the key only into the phone app (or, without the phone app, into `properties.xml`, see below). Don't paste it into chats, emails or screenshots.
- Never commit `watch/resources/settings/properties.xml` with a key in it, and never share a watch build made with one. To stop Git picking up your local changes to that file, run once in this folder (after the first commit or after cloning): `git update-index --skip-worktree watch/resources/settings/properties.xml`.
- If a key ever leaks, delete it in my.homey.app straight away and make a new one.

## One-time setup

On a new computer, install these first. Claude can do this for you; see [CLAUDE.md](CLAUDE.md).

- **Java 17**.
- **VS Code** with the **Monkey C** extension.
- The **Garmin Connect IQ SDK Manager**.
- **Android Studio** (for the phone app). The first time it opens, let its setup wizard install the Android SDK.
- A **developer key**: in VS Code, Ctrl+Shift+P → **Monkey C: Generate a Developer Key**. Keep it outside this folder.

Then:

1. Open **Garmin Connect IQ SDK Manager** from the Start menu and sign in with your Garmin account.
2. In **SDK**, download the latest SDK and click **Use this SDK**.
3. In **Devices**, download **fēnix 8 Solar** (both sizes is fine).
4. In this folder, copy `.vscode/settings.example.json` to `.vscode/settings.json`. Open the copy and fill in where Java 17 is installed and where you saved your developer key. This also tells the Monkey C extension that the watch project is in `watch/monkey.jungle`; without it, **Run**, **Build for Device** and **Run Tests** can't find the project.
5. Restart VS Code so the Monkey C extension sees the SDK and the settings.

## Install the phone app

**From GitHub (no computer needed):** on the phone, download [HomeyWatch.apk](https://github.com/bazuka1995/Garmin-Homey-App/releases/latest/download/HomeyWatch.apk) and open it. Android may ask you to allow installs from your browser first. Newer versions install over the top and keep your settings. A copy that came from a computer has to be uninstalled first, which erases its settings.

Then open **Settings** in the app, fill in **Local IP address**, **Homey ID (optional)** and **API key**, and tap **Save and connect**.

**From a computer, with Android Studio:**

1. On the phone: **Settings → About phone** → tap **Build number** 7 times. Then **Settings → System → Developer options** → turn on **USB debugging**.
2. Plug the phone into the PC. On the phone, tap **Allow** when it asks about USB debugging.
3. Open Android Studio, choose **Open**, then pick the `android` folder. Wait until the sync at the bottom finishes.
4. At the top, pick your phone, then press **Run** (the green triangle). The app **Homey Watch** opens on the phone.
5. In the app, open **Settings**, fill in **Local IP address**, **Homey ID (optional)** and **API key**, and tap **Save and connect**.

If Android says the app must be uninstalled first, the copy on the phone came from GitHub or another computer. Uninstall **Homey Watch** on the phone and press **Run** again (the phone app's settings will need typing in again).

## Install the watch app

1. In VS Code: Ctrl+Shift+P → **Monkey C: Build for Device** → pick your fēnix 8 Solar size → choose an output folder.
2. Connect the watch to the PC by USB. In File Explorer, open the watch → **Internal Storage → GARMIN → Apps** and copy the `.prg` file there.
3. Unplug the watch. **Homey** appears in the watch's app list.
4. Open **Homey** on the watch. It says **Set up needed**: keep it open.
5. On the phone, tap the watch button beside the bottom bar (or **Settings → Send to watch**), then **Send**. The watch shows "Settings received" and loads your devices. If the watch app isn't open, tap **Open on watch** first and confirm on the watch.
6. To add the glance: from the watch face, scroll through the glances, choose **Edit**, and add **Homey**.

Send again whenever you change stars, groups, sorting or watch options on the phone. The watch must have Homey open to receive them.

## The phone app

The floating bar at the bottom has four tabs: **Controls**, **Flows**, **Sorting** and **Settings**, with a watch button beside it that opens **Send to watch**. On an unfolded phone, Controls, Flows or Sorting show on the left and Settings on the right.

### Controls

- Your devices grouped by room (devices without a room are under "Other"):
  - Lights, plugs and switches: an on/off switch. Dimmable lights get a brightness slider; colour lights get a colour and white-temperature picker.
  - Blinds with a position: a slider. Blinds that only go up and down: **Open** and **Close** (no Stop).
  - Thermostats and air conditioners: target temperature, and power, mode and fan where the device has them.
  - Sensors (temperature, humidity, doors, motion, batteries): their readings.
- **Stars** choose what appears on the watch (and on the widget). With nothing starred, the watch shows every device.
- The **On your watch** card at the top says what is starred; tap it to send to the watch.
- **Groups** you made in Settings are listed at the top and work like one device.
- If the home/away switch is on, a **You're home** / **You're away** card at the top tells Homey when you leave or get home.
- The battery button at the top right opens **Batteries**: every device with a battery, lowest first. A red number on it counts low batteries.

### Flows

Your Homey Flows by folder; Advanced Flows are marked. Tap one to start it. Tap its star to put it on the watch.

### Sorting

Everything starred (devices, groups and Flows) in the order the watch shows it. Drag a row by its handle to move it; tap **X** to take it off the watch. Pick the watch's layout:

- **One list:** everything in your order.
- **By room:** devices grouped by room. Tap a room on the watch to see its devices. Groups come first, and your Flows sit together in one **Flows** row.

With **By room**, the rooms can be dragged into order too, and the **A–Z** button sorts everything by name.

### Settings

- **Homey connection:** Local IP address, Homey ID and API key, then **Save and connect**.
- **Appearance:** **Phone colours** (Material You, from your wallpaper) or, with it off, an **App colour** of your own. The watch and the widget use the same colour. On Android 13 or newer, **See-through bar** makes the bar at the bottom frosted glass, with an opacity you choose.
- **Watch glance:** what the glance's two lines show (a summary, a starred device or group, or nothing), and **Warn when lights are left on**: which devices (**All starred** or **Choose…**) and **Only when**: **Always**, **I'm away** or **Everyone is away** (**I'm away** needs you to pick yourself under **On your watch › Who are you?**).
- **On your watch:** **Vibrate when done**, **Show home/away switch**, **Who are you?** (your Homey user, shown when the home/away switch or "I'm away" needs it), and **On your watch face**: lights on, a device or group, a temperature, or low batteries.
- **Groups:** **New group** puts 2 or more lights, plugs or switches (or blinds of the same kind) together, so one tap controls them all. Tap a group to rename it, change it or **Delete group**. A new group is starred, so it goes to the watch; unstar it on Controls to take it off.
- **Send to watch** sends the Homey details, your API key, the starred devices, groups and Flows, their order and layout, and the watch options (glance, warning, vibration, home/away, watch face, colour) to the watch through Garmin Connect.

### Island

If you use the [Island](https://github.com/sameerasw/Island) app (it used to be part of [Essentials](https://github.com/sameerasw/essentials)), Homey can have a card in its Brief (what you see when you expand the Island). Nothing shows in the small pill.

1. In the phone app: **Settings › Island › Choose**, and tick up to 8 lights, plugs, blinds, thermostats or groups. The arrows change their order. They don't have to be starred.
2. In the Island app: open **Island apps**, turn on **Homey** and tap **Allow**.
3. Expand the Island and tap the **Homey** card. Tap a light or plug to switch it, or **Open** or **Close** on a blind. On a thermostat, **−** and **+** change the temperature, and a tap on the rest of its row switches it on or off, if it has a power switch. While it's on, **Low**, **Medium** and **High** set its fan speed. Its mode and other fan speeds are in the app.

The page asks Homey for the latest each time it opens; the card itself can be a little behind when something was switched elsewhere. It needs Android 11 or later.

### Home-screen widget

Long-press the phone's home screen › **Widgets** › **Homey Watch** › **Homey**. It shows your starred devices and groups with a switch, or **Open** and **Close**, or their readings. Tap a name to open the app. It refreshes every 30 minutes, or when you tap its refresh button.

## The watch app

- **Glance:** "HOMEY" with a connection icon (white phone: via the phone; blue Wi-Fi: the watch's own Wi-Fi; grey phone with a red line: neither), then the two lines you chose on the phone. When lights are left on, an orange warning line takes the bottom line's place. Select the glance to open the app.
- **Device list:** your starred Flows, groups and devices, in the order and layout from the **Sorting** tab. With nothing starred, all devices A-Z.
  - Lights, plugs and switches: tap to switch on or off.
  - Dimmable lights: a brightness ring. Drag up or down, or press UP/DOWN for 10% steps; tap the middle to switch on or off. The change is sent a second after you stop, or press START to send it at once.
  - Blinds with a position: a window picture. Drag up or down, press UP/DOWN, or tap the top or bottom half for 10% steps. Sent a second after you stop, or press START.
  - Blinds that only go up and down: **Open** / **Close**.
  - Thermostats: a menu with **Power**, **Temperature**, **Mode** and **Fan** (whatever the device has).
  - Sensors: read-only; tap one to see all its readings.
  - Flows: tap to start (**Run**).
  - Groups: work like one device. On/off groups switch all at once (any on: all off), dimmers and blinds open the brightness or position screen for the whole group.
  - Flows row (By room layout): opens your Flows.
  - By room (if chosen): tap a room to see its devices.
  - **Refresh** at the bottom reloads the list.
- **Rows at the top**, when they apply: **You: Home / You: Away** (tap to change), **Key missing permissions** (tap to see which), and a lights-on warning such as "2 lights on".
- **Lights-on warning:** while the app is closed, the watch checks every 15 minutes.
- **Vibration:** one short buzz when a change worked, two when it didn't (can be turned off on the phone).
- **Watch face value:** one value from Homey in a watch-face data field: lights on, a device or group, a temperature, or how many batteries are low. Pick it on the phone (**Settings › On your watch › On your watch face**) and send. On the watch: hold the watch face › **Edit** › pick a data field › **Homey**. It updates every 15 minutes and whenever the app loads.
- **Connection:** the watch talks to Homey itself, through the phone over Bluetooth. It tries Homey's local address first, then the cloud address (if you set a Homey ID), and remembers which worked.
- **Offline:** if Homey can't be reached, the last list loaded is shown with the title "Saved", with a short message saying why.

Blind positions assume Homey's usual scale: 0% closed, 100% open.

## Without the phone app

The watch can also take its settings from [watch/resources/settings/properties.xml](watch/resources/settings/properties.xml). Type them between the tags before building:

```xml
<property id="homeyUrl" type="string">192.168.1.20</property>
<property id="cloudUrl" type="string">your-homey-id</property>
<property id="apiKey" type="string">your-api-key</property>
```

Settings sent from the phone app take priority over this file. Read [Keeping your API key private](#keeping-your-api-key-private) first.

## Try it in the simulator

In VS Code: **Run → Run Without Debugging**, then choose the fēnix 8 Solar. The simulator runs on the PC, so it reaches Homey over your home Wi-Fi (it uses `properties.xml`).

The simulator opens on the glance. Click the watch's top-right (START) button, or press Enter, to open the app. Arrow keys are UP/DOWN and Esc is BACK.

## Tests

- **Watch:** Ctrl+Shift+P → **Monkey C: Run Tests** runs the checks in `watch/source/HomeyTests.mc`: addresses, reading devices, thermostats and sensors, groups, Flows, the lights-on warning, home/away, the watch-face value, the list layouts and the glance.
- **Phone:** in the `android` folder, `.\gradlew testDebugUnitTest` (PowerShell) checks reading Homey's answers, groups, what is sent to the watch, permissions, the glance, the widget and the Island. `.\gradlew recordRoborazziDebug` draws the screens with sample data into `app/build/outputs/roborazzi/`.

## If something doesn't work

| Message | Likely cause |
| --- | --- |
| Set up needed | No address or API key on the watch yet. Keep Homey open on the watch and tap **Send** in the phone app. |
| No answer from the watch (phone) | The watch isn't connected to the phone, is plugged into a computer, or Homey isn't open on it. Check Garmin Connect, open Homey on the watch, and send again. |
| Too many starred devices or Flows (phone) | The settings message is too big for the watch. Unstar some devices or Flows and send again. |
| API key rejected | Key mistyped, or deleted in my.homey.app. Make a new key and send it again. |
| Key lacks permission / Key missing permissions | The key doesn't allow something the app needs. Tap the row on the watch (or see the red card in the phone's Settings) for the list. In my.homey.app, add those permissions to the key, or make a new key with them. |
| Homey timed out (at home) | Some routers block `homeylocal.com` addresses that point inside your network ("DNS rebinding protection"). Allow `homeylocal.com` in the router settings. |
| No phone or Wi-Fi | The watch isn't connected to the phone. Check Garmin Connect. |
| Homey offline | Homey is switched off or has no internet, so Homey's cloud address can't reach it. Check that Homey is on and online in the Homey app. |
| Connection problem | Bluetooth or network trouble between the watch and the phone. Wait a moment and try again; if it keeps happening, restart Garmin Connect on the phone. |
| Not found | Homey doesn't know that device any more (deleted or re-paired). Star it again in the phone app and send. |
| Homey is offline (phone) | The cloud address answered but couldn't reach Homey, and neither did the home address. Check that Homey is on and has internet. |
| Homey didn't confirm the Flow (phone) | The connection dropped after the Flow was sent. It isn't sent again by itself, as it could run twice. Check whether it ran first. |
| Homey error and a number | Anything else Homey answered with. Try again; if it stays, note the number. |
| Too many devices | Homey's device list is too big for the watch. Star the devices you want in the phone app and send again. |
| List titled "Saved" | Homey couldn't be reached, so the watch shows the last list it loaded. The short message tells you why. |
| Blind moves the wrong way | Your blind uses the reverse scale (0% open). Say so and the apps can be flipped. |
| No Homey card in the Island | Check **Settings › Island** in the phone app: it says whether the Island has allowed it. After reinstalling the app, allow it in the Island app again. |
| Android asks to uninstall first | The copy on the phone came from GitHub or another computer, so it's signed differently. Uninstall **Homey Watch** and install again. |
| Build error "invalid device" | The device IDs in `watch/manifest.xml` don't match the SDK. Check the names in `%APPDATA%\Garmin\ConnectIQ\Devices`. |

## Licence

[MIT](LICENSE). It includes the Island SDK from [Essentials](https://github.com/sameerasw/essentials) by Sameera Sandakelum, also MIT ([notice](android/app/src/main/java/com/sameerasw/island/NOTICE.txt)). Homey is a trademark of Athom, and Garmin, fēnix and Connect IQ are trademarks of Garmin. This project is not made or endorsed by either company.
