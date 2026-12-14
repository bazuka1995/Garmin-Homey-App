import Toybox.Application;
import Toybox.Graphics;
import Toybox.Lang;
import Toybox.Time;
import Toybox.WatchUi;

// Checks that the API key has the permissions (scopes) the watch needs.
// The key's scopes come from GET /api/manager/sessions/session/me and are
// kept in Storage "keyScopes" with the time in "keyScopesAt", fetched again
// at most once an hour, or when new settings arrive.
// Scopes nest: "homey" grants everything, "homey.device" grants
// "homey.device.readonly" and "homey.device.control", and so on.
module Permissions {

    const DEVICE_READ = "homey.device.readonly";
    const DEVICE_CONTROL = "homey.device.control";
    const FLOW_START = "homey.flow.start";
    const PRESENCE_READ = "homey.presence.readonly";
    const USER_READ = "homey.user.readonly";
    const PRESENCE_SET = "homey.presence";

    const REFRESH_SECONDS = 3600;

    // True if any scope in have is the scope itself or one above it.
    function grants(have as Array, scope as String) as Boolean {
        for (var i = 0; i < have.size(); i++) {
            var h = have[i];
            if (h instanceof String
                && (h.equals(scope) || (scope.length() > h.length()
                    && (h + ".").equals(scope.substring(0, h.length() + 1))))) {
                return true;
            }
        }
        return false;
    }

    // What the watch needs: devices always; Flows if any are starred; for a
    // warning by presence ("me" or "all"), users: the watch reads "present"
    // from GET /api/manager/users/user/<id> or the user list.
    // The home/away row (presence true) reads and sets presence with
    // GET/PUT /api/manager/presence/<id>/present: homey.presence, which also
    // grants homey.presence.readonly.
    function needed(hasFlows as Boolean, warnWhen as String?, presence as Boolean) as Array<String> {
        var list = [DEVICE_READ, DEVICE_CONTROL] as Array<String>;
        if (hasFlows) {
            list.add(FLOW_START);
        }
        if ("me".equals(warnWhen) || "all".equals(warnWhen)) {
            list.add(USER_READ);
        }
        if (presence) {
            list.add(PRESENCE_SET);
        }
        return list;
    }

    function missing(have as Array, need as Array<String>) as Array<String> {
        var out = [] as Array<String>;
        for (var i = 0; i < need.size(); i++) {
            if (!grants(have, need[i])) {
                out.add(need[i]);
            }
        }
        return out;
    }

    // The name the Homey app shows for a scope.
    function plainName(scope as String) as String {
        if (DEVICE_READ.equals(scope)) {
            return "View devices";
        } else if (DEVICE_CONTROL.equals(scope)) {
            return "Control devices";
        } else if (FLOW_START.equals(scope)) {
            return "Start Flows";
        } else if ("homey.flow.readonly".equals(scope)) {
            return "View Flows";
        } else if (PRESENCE_READ.equals(scope)) {
            return "View presence";
        } else if (USER_READ.equals(scope)) {
            return "View users";
        } else if (PRESENCE_SET.equals(scope)) {
            return "Change presence";
        }
        return scope;
    }

    function joinNames(scopes as Array<String>) as String {
        var text = "";
        for (var i = 0; i < scopes.size(); i++) {
            text += (i > 0 ? ", " : "") + plainName(scopes[i]);
        }
        return text;
    }

    // The scopes of a session/me answer, or null if there are none:
    // "intersectedScopes" (what the key and its user's role both allow)
    // if it has any, else "scopes": the same rule as the phone app
    // (parseSessionScopes), so both warn about the same permissions.
    function scopesFrom(data) as Array<String>? {
        if (!(data instanceof Dictionary)) {
            return null;
        }
        var out = scopeList(data["intersectedScopes"]);
        return out != null ? out : scopeList(data["scopes"]);
    }

    // The non-empty strings of an array, or null if there are none.
    function scopeList(scopes) as Array<String>? {
        if (!(scopes instanceof Array)) {
            return null;
        }
        var out = [] as Array<String>;
        for (var i = 0; i < scopes.size(); i++) {
            var s = (scopes as Array)[i];
            if (s instanceof String && s.length() > 0) {
                out.add(s);
            }
        }
        return out.size() > 0 ? out : null;
    }

    // The phone's "warn" value, checked. Null when absent (warning off).
    function parseWarn(value) as Dictionary? {
        if (!(value instanceof Dictionary)) {
            return null;
        }
        var devices = [] as Array<String>;
        var ids = value["devices"];
        if (ids instanceof Array) {
            for (var i = 0; i < ids.size(); i++) {
                var id = (ids as Array)[i];
                if (id instanceof String && id.length() > 0) {
                    devices.add(id);
                }
            }
        }
        var when = value["when"];
        if (!"me".equals(when) && !"all".equals(when)) {
            when = "always";
        }
        var user = value["user"];
        return {
            "on" => value["on"] == true,
            "devices" => devices,
            "when" => when,
            "user" => user instanceof String ? user : ""
        };
    }

    // The warning's "when", or null while the warning is off.
    function warnWhen() as String? {
        var warn = Application.Storage.getValue("warn");
        if (warn instanceof Dictionary && warn["on"] == true && warn["when"] instanceof String) {
            return warn["when"] as String;
        }
        return null;
    }

    function isFresh() as Boolean {
        var at = Application.Storage.getValue("keyScopesAt");
        if (!(at instanceof Number)) {
            return false;
        }
        var age = Time.now().value() - at;
        return age >= 0 && age < REFRESH_SECONDS;
    }

    // Forget the cached scopes, e.g. when a new key arrives.
    function clear() as Void {
        Application.Storage.deleteValue("keyScopes");
        Application.Storage.deleteValue("keyScopesAt");
    }

    // Saves the scopes, or null when the check failed (then nothing shows).
    function store(scopes as Array<String>?) as Void {
        try {
            if (scopes != null) {
                Application.Storage.setValue("keyScopes", scopes);
            } else {
                Application.Storage.deleteValue("keyScopes");
            }
            Application.Storage.setValue("keyScopesAt", Time.now().value());
        } catch (e) {
            // Storage full: checked again next time.
        }
    }

    // Missing scopes by the cached check; empty if there is no check.
    function storedMissing() as Array<String> {
        var have = Application.Storage.getValue("keyScopes");
        if (!(have instanceof Array)) {
            return [] as Array<String>;
        }
        return missing(have, needed(Flows.load().size() > 0, warnWhen(), Presence.userId() != null));
    }
}

// Fetches the key's scopes unless the cached ones are fresh, then calls
// done(). A failed request counts as "nothing to show".
class PermissionsCheck {

    private var _done as Method;

    function initialize(done as Method) {
        _done = done;
    }

    function start() as Void {
        if (Permissions.isFresh()) {
            _done.invoke();
            return;
        }
        HomeyApi.getSessionMe(method(:onResponse));
    }

    function onResponse(code as Number, data) as Void {
        Permissions.store(HomeyApi.isSuccess(code) ? Permissions.scopesFrom(data) : null);
        _done.invoke();
    }
}

// The list of missing permissions, one per row, and how to fix it.
module PermissionsMenu {

    function show(missing as Array<String>) as Void {
        var menu = new WatchUi.Menu2({:title => "Key needs"});
        DeviceMenu.applyTheme(menu);
        for (var i = 0; i < missing.size(); i++) {
            menu.addItem(new WatchUi.MenuItem(Permissions.plainName(missing[i]), missing[i], i, null));
        }
        menu.addItem(new WatchUi.MenuItem("To fix", "Edit the key in my.homey.app", :fix, null));
        WatchUi.pushView(menu, new PermissionsMenuDelegate(), WatchUi.SLIDE_LEFT);
    }
}

class PermissionsMenuDelegate extends WatchUi.Menu2InputDelegate {

    function initialize() {
        Menu2InputDelegate.initialize();
    }

    function onSelect(item as WatchUi.MenuItem) as Void {
        if (item.getId() == :fix) {
            Ui.toast("Edit the key in my.homey.app");
        }
    }
}

// An orange warning triangle with a "!" in it.
class WarningIcon extends WatchUi.Drawable {

    const ORANGE = 0xFF8800;

    function initialize() {
        Drawable.initialize({});
    }

    function draw(dc as Graphics.Dc) as Void {
        var w = dc.getWidth();
        var h = dc.getHeight();
        var s = (w < h ? w : h) * 0.78;
        var cx = w / 2.0;
        var cy = h / 2.0;
        var top = cy - s * 0.42;
        var bottom = cy + s * 0.40;
        dc.setColor(ORANGE, Graphics.COLOR_TRANSPARENT);
        dc.fillPolygon([[cx, top], [cx + s * 0.48, bottom], [cx - s * 0.48, bottom]]);
        // The "!": a bar and a dot.
        var bw = s * 0.10 + 1;
        dc.setColor(Graphics.COLOR_BLACK, Graphics.COLOR_TRANSPARENT);
        dc.fillRectangle(cx - bw / 2, cy - s * 0.16, bw, s * 0.30);
        dc.fillCircle(cx, bottom - s * 0.12, bw * 0.6);
    }
}
