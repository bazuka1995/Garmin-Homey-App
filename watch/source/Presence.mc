import Toybox.Application;
import Toybox.Communications;
import Toybox.Graphics;
import Toybox.Lang;
import Toybox.Time;
import Toybox.WatchUi;

// The home/away row at the top of the device list. The phone sends
// "presence" => {"on", "user"}; the row shows while it's on and a user is
// chosen. The user's state is read with GET /api/manager/presence/<id>/present
// (or, failing that, GET /api/manager/users/user/<id> "present") when the
// list loads and kept in Storage "presHome" (with the time in "presHomeAt":
// not read again within 5 minutes).
// A tap sets it with PUT /api/manager/presence/<id>/present.
module Presence {

    // While a change is on its way: the state it asks for.
    var pendingHome as Boolean? = null;

    // The phone's "presence" value, checked. Null when absent (off).
    function parse(value) as Dictionary? {
        if (!(value instanceof Dictionary)) {
            return null;
        }
        var user = value["user"];
        return {"on" => value["on"] == true, "user" => user instanceof String ? user : ""};
    }

    // The chosen user's id while the row is on, else null.
    function userId() as String? {
        var p = Application.Storage.getValue("presence");
        if (p instanceof Dictionary && p["on"] == true) {
            var user = p["user"];
            if (user instanceof String && user.length() > 0) {
                return user;
            }
        }
        return null;
    }

    // True home, false away, null unknown.
    function home() as Boolean? {
        var h = Application.Storage.getValue("presHome");
        return h instanceof Boolean ? h : null;
    }

    // What the row shows: a change on its way, else the last known state.
    function shownHome() as Boolean? {
        var p = pendingHome;
        return p != null ? p : home();
    }

    // Seconds a read state counts as fresh: opening the app again within
    // this time doesn't read it again.
    const FRESH = 300;

    function isFresh() as Boolean {
        return home() != null && ageFresh(Application.Storage.getValue("presHomeAt"), Time.now().value());
    }

    // at: when it was stored (seconds), or anything else for never.
    function ageFresh(at, now as Number) as Boolean {
        if (!(at instanceof Number)) {
            return false;
        }
        var age = now - at;
        return age >= 0 && age < FRESH;
    }

    function storeHome(h as Boolean?) as Void {
        try {
            if (h != null) {
                Application.Storage.setValue("presHome", h);
                Application.Storage.setValue("presHomeAt", Time.now().value());
            } else {
                Application.Storage.deleteValue("presHome");
                Application.Storage.deleteValue("presHomeAt");
            }
        } catch (e) {
            // Storage full: read again next time.
        }
    }

    function label(h as Boolean?) as String {
        if (h == null) {
            return "You: Unknown";
        }
        return h ? "You: Home" : "You: Away";
    }

    function subLabel() as String {
        return pendingHome != null ? "Changing..." : "Tap to change";
    }

    // How the lights-on warning's cached presence changes after this user
    // was set home or away: {"away" => Boolean} to store, {} for no change,
    // or null to forget it (so it's checked again).
    function warnUpdate(when as String, warnUser, user as String, h as Boolean) as Dictionary? {
        if ("me".equals(when)) {
            return user.equals(warnUser) ? {"away" => !h} : {};
        } else if ("all".equals(when)) {
            // Someone home means not everyone is away; away says nothing
            // about the others.
            return h ? {"away" => false} : null;
        }
        return {};
    }

    // Applies warnUpdate to the stored warning and refreshes its row.
    function updateWarning(user as String, h as Boolean) as Void {
        var warn = Warn.settings();
        if (warn == null) {
            return;
        }
        var change = warnUpdate(Warn.when(warn), warn["user"], user, h);
        if (change == null) {
            Application.Storage.deleteValue("warnAwayAt");
        } else if (change.size() > 0) {
            Warn.save(change);
        }
        DeviceMenu.refreshWarning();
    }
}

// Reads the user's presence from the presence manager, or, if that gives
// no true/false, from the user ("present"); then calls done().
class PresenceRead {

    private var _done as Method;
    private var _user as String = "";

    function initialize(done as Method) {
        _done = done;
    }

    function start() as Void {
        var user = Presence.userId();
        if (user == null || Presence.isFresh()) {
            _done.invoke();
            return;
        }
        _user = user;
        HomeyApi.getPresent(user, method(:onPresent));
    }

    function onPresent(code as Number, data) as Void {
        var h = HomeyApi.isSuccess(code) ? Warn.onoffText(data) : null;
        if (h != null) {
            Presence.storeHome(h);
            _done.invoke();
        } else if (code == Communications.BLE_CONNECTION_UNAVAILABLE) {
            _done.invoke();  // no connection: the last known state stays
        } else {
            HomeyApi.getUser(_user, method(:onResponse));
        }
    }

    function onResponse(code as Number, data) as Void {
        if (HomeyApi.isSuccess(code)) {
            var away = Warn.userAway(data);
            Presence.storeHome(away == null ? null : !away);
        }
        // Otherwise the last known state stays.
        _done.invoke();
    }
}

// The row's tap: shows the new state at once, puts the old one back if
// Homey refuses.
class PresenceAction {

    private var _user as String;
    private var _target as Boolean;

    function initialize(user as String) {
        _user = user;
        _target = Presence.home() != true;
    }

    function start() as Void {
        if (Presence.pendingHome != null) {
            return;  // the last tap is still on its way
        }
        Presence.pendingHome = _target;
        DeviceMenu.refreshPresence();
        HomeyApi.setPresent(_user, _target, method(:onResponse));
    }

    function onResponse(code as Number, data) as Void {
        Presence.pendingHome = null;
        var ok = HomeyApi.isWriteOk(code);
        if (ok) {
            Presence.storeHome(_target);
            Presence.updateWarning(_user, _target);
        } else {
            Ui.toast(HomeyApi.errorText(code));
        }
        Buzz.result(ok);
        DeviceMenu.refreshPresence();
    }
}

// A small house: roof and walls in the accent colour while home, grey while
// away or unknown, with a dark door.
class HouseIcon extends WatchUi.Drawable {

    function initialize() {
        Drawable.initialize({});
    }

    function draw(dc as Graphics.Dc) as Void {
        var w = dc.getWidth();
        var h = dc.getHeight();
        var s = (w < h ? w : h) * 0.78;
        var cx = w / 2.0;
        var cy = h / 2.0;
        var left = cx - s * 0.36;
        var right = cx + s * 0.36;
        var eave = cy - s * 0.06;
        var bottom = cy + s * 0.40;
        dc.setColor(Presence.shownHome() == true ? Accent.forText() : DeviceIcons.OFF_GREY, Graphics.COLOR_TRANSPARENT);
        dc.fillPolygon([[cx, cy - s * 0.44], [cx + s * 0.48, eave], [cx - s * 0.48, eave]]);
        dc.fillRectangle(left, eave, right - left, bottom - eave);
        var dw = s * 0.20;
        dc.setColor(Graphics.COLOR_BLACK, Graphics.COLOR_TRANSPARENT);
        dc.fillRectangle(cx - dw / 2, bottom - s * 0.28, dw, s * 0.28);
    }
}
