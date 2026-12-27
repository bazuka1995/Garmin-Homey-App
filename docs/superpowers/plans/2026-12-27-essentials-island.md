# Essentials Island plan

**Goal:** a "Homey" card in the Island's Brief with a page that switches up to 8 chosen devices.
**Architecture:** `IslandService` (Essentials' provider SDK) shows what `IslandControls` holds. `IslandControls` has no Android in it, so it's unit
tested with a pretend Homey; it reuses the widget's rows (`WidgetRow`, `widgetCommand`).
**Spec:** [design](../specs/2026-12-27-essentials-island-design.md)

## Review focus
- Two quick taps on one device: sent in order, and the older answer doesn't undo the newer tap.
- A read that started before a tap doesn't put the old state back.
- Another Homey, or other devices, chosen while a read is running: the old answer is dropped.
- A blind that still reports its old position straight after Open.
- A chosen group is deleted, or a chosen device is gone from Homey.

## Tasks
- [x] 1. Copy the SDK (`com.sameerasw.island.sdk`), AIDL and Gson in; it builds.
- [x] 2. `island/IslandControls.kt` (`refresh`, `tap`, `adopt`, `settingsChanged`, `state`) and `island/IslandCard.kt` (`islandLayout`, `islandSummary`), tests first in `IslandTest.kt`; `Settings.islandIds`, at most 8.
- [x] 3. `island/IslandPage.kt` and `island/IslandService.kt`, the manifest, and a screenshot of the page.
- [x] 4. `ui/IslandSection.kt` in Settings, the view model, and passing changes between app, widget and Island; screenshots.
- [x] 5. README and CLAUDE.md; all tests and a debug build; review; commit and push.
