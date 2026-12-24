import Toybox.Application;
import Toybox.Lang;
import Toybox.System;
import Toybox.WatchUi;

// Entry point. Marked (:glance) so the glance can start without loading the
// rest of the app: only HomeyGlanceView is created in glance mode. Marked
// (:background) too, for the lights-on check that runs while it's closed.
(:background :glance)
class HomeyApp extends Application.AppBase {

    private var _phoneLink;

    function initialize() {
        AppBase.initialize();
    }

    // Full app: listens for settings from the phone app. With a saved list
    // it opens on that list at once and reads the devices again behind it
    // (see Launch); without one, a loading screen fetches the devices and
    // swaps itself for the list.
    function getInitialView() {
        _phoneLink = new PhoneLink();
        _phoneLink.start();
        Comp.publishStored();
        WarnList.schedule();
        Sync.get();  // reads, refreshes and the retry of changes on "queue full"
        var cached = Devices.load();
        if (cached != null && HomeyConfig.isConfigured()) {
            var list = DeviceMenu.build(cached, "Updating");
            Launch.refresh(false);
            return list;
        }
        var view = new StatusView();
        return [view, new StatusDelegate(view)];
    }

    // Closing: changes still waiting for the first read go out now.
    function onStop(state as Dictionary?) as Void {
        if (_phoneLink != null) {
            sendHeldChanges();
        }
    }

    function getGlanceView() {
        Comp.publishStored();
        return [new HomeyGlanceView()];
    }

    function getServiceDelegate() as [System.ServiceDelegate] {
        return [new HomeyService()];
    }

    // The background check ended. It normally stored its result itself;
    // "saved" false means it couldn't, so store it here.
    function onBackgroundData(data as Application.PersistableType) as Void {
        if (data instanceof Dictionary) {
            if (data["saved"] == false) {
                data.remove("saved");
                Warn.save(data);
            } else {
                Warn.refresh();
            }
        }
        // Again here, in case publishing from the background didn't count.
        Comp.publishStored();
        if (_phoneLink != null) {
            showWarning();
        }
        WatchUi.requestUpdate();
    }

    // The background wrote to Storage while the app or glance was open.
    function onStorageChanged() as Void {
        WatchUi.requestUpdate();
    }

    // Settings changed on the phone while the app was open. Every request reads
    // the settings again, so redrawing is enough.
    function onSettingsChanged() {
        WatchUi.requestUpdate();
    }
}

// Sends the changes the first read is holding (see FirstRead). Only called
// in the app.
(:typecheck([disableBackgroundCheck, disableGlanceCheck]))
function sendHeldChanges() as Void {
    var flush = Net.flush;
    if (flush != null) {
        flush.invoke();
    }
}

// Updates the warning row in the open device list. Only called in the app.
(:typecheck([disableBackgroundCheck, disableGlanceCheck]))
function showWarning() as Void {
    DeviceMenu.refreshWarning();
}
