import Toybox.Application;
import Toybox.Graphics;
import Toybox.Lang;
import Toybox.WatchUi;

// First screen when there is no saved list yet (or no settings): loads the
// devices, then swaps itself for the device list. With a saved list the
// app opens on the list instead (see HomeyApp and Launch).
// Shows what went wrong if loading fails; START tries again.
class StatusView extends WatchUi.View {

    private var _message as String = "Loading...";
    private var _detail as String? = null;
    private var _started as Boolean = false;
    private var _loading as Boolean = false;
    private var _reloadPending as Boolean = false;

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
        // Starred devices are read one each (see Sync: two at a time once
        // an address answered), the list's first rows first; without stars,
        // the full list in one request (fine for a small Homey).
        var favs = Devices.favourites();
        if (favs != null) {
            // Group ids are skipped; group members that aren't starred are added.
            var first = ListPlan.orderOr(Application.Storage.getValue("order"), [] as Array<Array>, favs);
            if (!Sync.get().startLoad(Groups.loadIds(favs, Groups.extraIds()), first, method(:onList), method(:onProgress))) {
                // Another load is running: try again when it ends.
                _loading = false;
                _message = "Busy";
                _detail = "Press START to try again";
                WatchUi.requestUpdate();
            }
        } else {
            HomeyApi.getDevices(method(:onDevices));
        }
    }

    function onProgress(answered as Number, total as Number) as Void {
        _message = "Loading " + answered + "/" + total;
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
            // The list at once; the key check and presence come after it.
            DeviceMenu.show(list, "Homey");
            new AfterLoad().start();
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
