import Toybox.Graphics;
import Toybox.Lang;
import Toybox.WatchUi;

// First screen: loads the devices, then swaps itself for the device list.
// Shows what went wrong if loading fails; START tries again.
class StatusView extends WatchUi.View {

    private var _message as String = "Loading...";
    private var _detail as String? = null;
    private var _started as Boolean = false;
    private var _loading as Boolean = false;
    private var _reloadPending as Boolean = false;
    private var _list as Array<Array>? = null;  // loaded, waiting for the key check

    function initialize() {
        View.initialize();
    }

    function onShow() as Void {
        gStatusView = self;
        if (!_started) {
            _started = true;
            load();
        }
    }

    function onHide() as Void {
        if (gStatusView == self) {
            gStatusView = null;
        }
    }

    function load() as Void {
        if (_loading) {
            // New settings arrived mid-load: start again with them when this
            // load ends, instead of showing a list from the old settings.
            _reloadPending = true;
            return;
        }
        if (!HomeyConfig.isConfigured()) {
            _message = "Set up needed";
            _detail = "Keep this open and tap Send to watch in the phone app";
            WatchUi.requestUpdate();
            return;
        }
        _loading = true;
        _message = "Loading...";
        _detail = null;
        WatchUi.requestUpdate();
        // Starred devices are fetched one by one; without stars, the full
        // list in one request (fine for a small Homey).
        var favs = Devices.favourites();
        if (favs != null) {
            // The pending request holds the loader, so no field is needed.
            // Group ids are skipped; group members that aren't starred are added.
            new FavouritesLoader(Groups.loadIds(favs, Groups.extraIds()), method(:onList), method(:onProgress)).start();
        } else {
            HomeyApi.getDevices(method(:onDevices));
        }
    }

    function onProgress(index as Number, total as Number) as Void {
        _message = "Loading " + (index + 1) + "/" + total;
        WatchUi.requestUpdate();
    }

    function onDevices(code, data) as Void {
        if (HomeyApi.isSuccess(code) && data instanceof Dictionary) {
            onList(code, Devices.fromHomey(data, null));
        } else {
            onList(code, null);
        }
    }

    function onList(code as Number, list as Array<Array>?) as Void {
        _loading = false;
        if (_reloadPending) {
            _reloadPending = false;
            load();
            return;
        }
        if (list != null) {
            CompPlan.newLoad();
            Devices.save(list);
            // Check the key's permissions (at most hourly), then show the list.
            _list = list;
            _loading = true;
            new PermissionsCheck(method(:onChecked)).start();
            return;
        }
        var cached = Devices.load();
        if (cached != null) {
            DeviceMenu.show(cached, "Saved");
            Ui.toast(HomeyApi.errorText(code));
            return;
        }
        _message = HomeyApi.errorText(code);
        if (HomeyApi.isTooLarge(code)) {
            _detail = "Star the devices you want in the phone app, then tap Send to watch";
        } else {
            _detail = "Press START to try again";
        }
        WatchUi.requestUpdate();
    }

    // Key checked. For a warning that depends on presence, check who is home
    // (unless the background did in the last 15 minutes), then show the list.
    function onChecked() as Void {
        var warn = Warn.settings();
        if (warn != null && Warn.needsPresence(warn) && !Warn.presenceFresh()) {
            new WarnCheck(false, method(:onPresence)).start();
            return;
        }
        onPresence({});
    }

    // Then the home/away row's user, unless the warning just read the same one.
    function onPresence(result as Dictionary) as Void {
        var user = Presence.userId();
        var warn = Warn.settings();
        if (user != null) {
            if (warn != null && "me".equals(Warn.when(warn)) && user.equals(warn["user"]) && result.hasKey("away")) {
                var away = result["away"];
                Presence.storeHome(away instanceof Boolean ? !away : null);
            } else {
                new PresenceRead(method(:onReady)).start();
                return;
            }
        }
        onReady();
    }

    function onReady() as Void {
        _loading = false;
        var list = _list;
        _list = null;
        if (_reloadPending) {
            _reloadPending = false;
            load();
            return;
        }
        if (list != null) {
            DeviceMenu.show(list, "Homey");
        }
    }

    function onUpdate(dc as Graphics.Dc) as Void {
        var w = dc.getWidth();
        var h = dc.getHeight();
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_BLACK);
        dc.clear();

        // The message ("Loading...", "Set up needed", an error) in the accent.
        dc.setColor(Accent.forText(), Graphics.COLOR_TRANSPARENT);
        dc.drawText(w / 2, h * 0.38, Graphics.FONT_MEDIUM, _message,
            Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);

        var detail = _detail;
        if (detail != null) {
            var text = Graphics.fitTextToArea(detail, Graphics.FONT_XTINY, w * 0.72, h * 0.3, true);
            dc.setColor(Graphics.COLOR_LT_GRAY, Graphics.COLOR_TRANSPARENT);
            dc.drawText(w / 2, h * 0.52, Graphics.FONT_XTINY, text, Graphics.TEXT_JUSTIFY_CENTER);
        }
    }
}

class StatusDelegate extends WatchUi.BehaviorDelegate {

    private var _view as StatusView;

    function initialize(view as StatusView) {
        BehaviorDelegate.initialize();
        _view = view;
    }

    function onSelect() as Boolean {
        _view.load();
        return true;
    }
}
