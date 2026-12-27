# Homey in the Essentials Island: design

**Why:** switch a few chosen devices from the phone's Island without opening the app. It needn't show at all times, so it
lives only in the Brief (the Island's expanded overview), never as a pill.

## Approaches
1. **One card that opens a page of buttons (chosen).** One extra tap, but more than 4 devices, and several can be switched in a row.
2. A card per device: one tap, but Brief allows 4 cards per app and a handled tap appears to close the Island.
3. Through Tasker Island Integration, as Awake does: an extra app and a token, and taps only reach an app that's running
   (or Tasker). Essentials' own provider SDK needs neither, so it's used directly.

## What it does
- **Card:** "Homey" with "2 on", "All off", or what's missing ("Choose devices in the app", which opens the app).
- **Page:** up to 8 chosen devices and groups in the chosen order. Switches are tiles, two in a row; blinds are full-width rows
  with their position, Open and Close (no Stop: the user's blinds have none).
- **Tap:** shown at once, sent, then read back from Homey. A failure goes back and says why. Blinds move slowly, so they're read again for a while.
- **Fresh:** read each time the page opens; the app's and widget's own changes are passed on. The card can lag behind changes made elsewhere.
- **Settings › Essentials Island:** whether it's connected and how to connect, the devices, their order. Separate from stars.
- **Not included:** dimming, colours, thermostats, sensors, Flows, any pill, anything on the watch.

## Constraints
- The SDK isn't published, so its sources (MIT) are copied in unchanged, with the licence and the commit they came from.
- Pages need Android 11. The app's minSdk stays 26 and its targetSdk 35.
- Only Essentials and its separate Island app can connect, and only after the user approves it there (the SDK checks this).
- The API key never goes to the Island: only names, states and pictures drawn by this app.

## Added later on 2026-12-27: thermostats

The user asked for the thermostat too. It gets a full-width row: room temperature and mode, − target +, and a tap on the row for power (if it has `onoff`). It counts as one of the 8. Mode stays in the app; the fan speed is a line of buttons (Low, Medium and High only, as the user asked) that shows while the thermostat is on.
