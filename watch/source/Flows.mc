import Toybox.Application;
import Toybox.Graphics;
import Toybox.Lang;
import Toybox.WatchUi;

// Starred Flows sent by the phone app, shown at the top of the device list.
// Each is stored as [id, name, advanced].
module Flows {

    const F_ID = 0;
    const F_NAME = 1;
    const F_ADVANCED = 2;

    // Flows being started: flow id -> true, so a second tap is ignored.
    var starting as Dictionary = {} as Dictionary;

    // The phone's "flows" value, checked: entries without an id are dropped,
    // a missing name becomes "Flow" and a missing type a normal Flow.
    function parse(value) as Array<Array> {
        var flows = [] as Array<Array>;
        if (!(value instanceof Array)) {
            return flows;
        }
        for (var i = 0; i < value.size(); i++) {
            var f = (value as Array)[i];
            if (!(f instanceof Array) || f.size() < 1) {
                continue;
            }
            var id = (f as Array)[0];
            if (!(id instanceof String) || id.length() == 0) {
                continue;
            }
            var name = f.size() > 1 ? (f as Array)[1] : null;
            if (!(name instanceof String) || name.length() == 0) {
                name = "Flow";
            }
            var advanced = f.size() > 2 && (f as Array)[2] == true;
            flows.add([id, name, advanced]);
        }
        return flows;
    }

    // Same Flow id in two [id, name, advanced] arrays.
    function isSame(a as Array, b as Array) as Boolean {
        return a.size() > 0 && b.size() > 0 && a[F_ID] instanceof String && (a[F_ID] as String).equals(b[F_ID]);
    }

    function load() as Array<Array> {
        return parse(Application.Storage.getValue("flows"));
    }

    // The text after a start: "Started", "Flow not found" or the error.
    function resultText(code as Number) as String {
        if (HomeyApi.isWriteOk(code)) {
            return "Started";
        } else if (code == 404) {
            return "Flow not found";
        }
        return HomeyApi.errorText(code);
    }
}

// Starts one Flow and shows the result in its row and a toast.
class FlowAction {

    private var _flow as Array;
    private var _item as WatchUi.MenuItem;

    function initialize(flow as Array, item as WatchUi.MenuItem) {
        _flow = flow;
        _item = item;
    }

    function start() as Void {
        var id = _flow[Flows.F_ID] as String;
        if (Flows.starting.hasKey(id)) {
            return;
        }
        Flows.starting[id] = true;
        _item.setSubLabel("Starting...");
        WatchUi.requestUpdate();
        HomeyApi.startFlow(id, _flow[Flows.F_ADVANCED] == true, method(:onResponse));
    }

    function onResponse(code, data) as Void {
        Flows.starting.remove(_flow[Flows.F_ID]);
        var text = Flows.resultText(code as Number);
        Buzz.result(HomeyApi.isWriteOk(code as Number));
        _item.setSubLabel(text);
        updateShownRow(text);
        Ui.toast(text);
        WatchUi.requestUpdate();
    }

    // The list may have been rebuilt while the Flow started: update the
    // new row too.
    private function updateShownRow(text as String) as Void {
        var menu = DeviceMenu.shown;
        if (menu == null) {
            return;
        }
        for (var i = 0; i < 200; i++) {
            var row = menu.getItem(i);
            if (row == null) {
                return;
            }
            var id = row.getId();
            if (id instanceof Array && row != _item && Flows.isSame(id, _flow)) {
                row.setSubLabel(text);
            }
        }
    }
}

// A play triangle in the accent colour, inside a ring.
class FlowIcon extends WatchUi.Drawable {

    function initialize() {
        Drawable.initialize({});
    }

    function draw(dc as Graphics.Dc) as Void {
        var w = dc.getWidth();
        var h = dc.getHeight();
        var s = (w < h ? w : h) * 0.78;
        var cx = w / 2.0;
        var cy = h / 2.0;
        var pen = s >= 36 ? 3 : (s >= 20 ? 2 : 1);
        // forText: a very dark accent would vanish on black.
        dc.setColor(Accent.forText(), Graphics.COLOR_TRANSPARENT);
        dc.setPenWidth(pen);
        dc.drawCircle(cx, cy, s * 0.46);
        dc.setPenWidth(1);
        // The triangle's centre sits a little right of the ring's, so it
        // looks centred.
        var t = s * 0.22;
        var x = cx + t * 0.25;
        dc.fillPolygon([[x - t * 0.9, cy - t], [x + t, cy], [x - t * 0.9, cy + t]]);
    }
}
