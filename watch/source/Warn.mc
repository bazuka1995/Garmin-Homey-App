import Toybox.Application;
import Toybox.Background;
import Toybox.Communications;
import Toybox.Lang;
import Toybox.System;
import Toybox.Time;

// The lights-on warning: "2 lights on" while lights, plugs or switches are
// on, either always or only while you (or everyone) are away.
// Settings come from the phone (Storage "warn", see Permissions.parseWarn).
// What is known is kept in Storage:
//   "warnIds"    the devices to watch (worked out by WarnList when devices load)
//   "warnOn"     device id -> true/false, from the app and the background
//   "warnAway"   true/false from the last presence check, "warnAwayAt" its time
//   "warnLine"   e.g. "2 lights on" while the warning shows, "warnWhy" the reason
// The background service updates these every 15 minutes while the warning is on.
// Used by the app, the glance (via onBackgroundData) and the background.
(:background :glance)
module Warn {

    const INTERVAL = 900;   // seconds between background checks
    const FRESH = 900;      // presence younger than this needs no new check

    // The warning settings, or null while the warning is off.
    function settings() as Dictionary? {
        var warn = Application.Storage.getValue("warn");
        if (warn instanceof Dictionary && warn["on"] == true) {
            return warn;
        }
        return null;
    }

    function when(warn as Dictionary) as String {
        var w = warn["when"];
        return w instanceof String ? w : "always";
    }

    // How many of the ids are on.
    function count(ids as Array, on as Dictionary) as Number {
        var n = 0;
        for (var i = 0; i < ids.size(); i++) {
            if (on[ids[i]] == true) {
                n++;
            }
        }
        return n;
    }

    // "always": anything on. "me" / "all": anything on while away is true
    // (unknown presence shows no warning).
    function shouldWarn(n as Number, when as String, away) as Boolean {
        if (n <= 0) {
            return false;
        }
        if ("me".equals(when) || "all".equals(when)) {
            return away == true;
        }
        return true;
    }

    function line(n as Number) as String {
        return n == 1 ? "1 light on" : n + " lights on";
    }

    function reason(when as String) as String {
        if ("me".equals(when)) {
            return "You're away";
        } else if ("all".equals(when)) {
            return "Everyone's away";
        }
        return "";
    }

    // One user (GET /api/manager/users/user/<id>): away if "present" is false.
    function userAway(user) as Boolean? {
        if (!(user instanceof Dictionary)) {
            return null;
        }
        var p = user["present"];
        return p instanceof Boolean ? !p : null;
    }

    // All users (an object keyed by id): away if nobody is present and at
    // least one user is known to be out. Disabled users ("enabled" false)
    // don't count, as in the phone app's user list.
    function allAway(users) as Boolean? {
        if (!(users instanceof Dictionary)) {
            return null;
        }
        var values = users.values();
        var out = false;
        for (var i = 0; i < values.size(); i++) {
            var user = values[i];
            if (user instanceof Dictionary && user["enabled"] == false) {
                continue;
            }
            var away = userAway(user);
            if (away == false) {
                return false;
            } else if (away == true) {
                out = true;
            }
        }
        return out ? true : null;
    }

    // A capability or presence answer read as text. The docs don't say its
    // form, so besides a bare value ("true", "21.5") this also takes an
    // object with "value" or "present" ({"value":true}) and returns the
    // text of that value. Null for an object without either, or for long
    // text.
    function valueText(data as String) as String? {
        if (data.length() > 200) {
            return null;
        }
        if (data.find("{") == null) {
            return data;
        }
        var k = data.find("\"value\"");
        var skip = 7;
        if (k == null) {
            k = data.find("\"present\"");
            skip = 9;
        }
        if (k == null) {
            return null;
        }
        var rest = data.substring(k + skip, data.length()) as String;
        var colon = rest.find(":");
        if (colon == null) {
            return null;
        }
        rest = rest.substring(colon + 1, rest.length()) as String;
        var end = rest.find(",");
        var brace = rest.find("}");
        if (end == null || (brace != null && brace < end)) {
            end = brace;
        }
        return end != null ? rest.substring(0, end) : rest;
    }

    // The answer to GET /api/manager/devices/device/<id>/capability/onoff
    // (or presence), read as text: "true" / "false", or that in an object.
    function onoffText(data) as Boolean? {
        if (data instanceof Boolean) {
            return data;
        }
        if (data instanceof String) {
            data = valueText(data);
        }
        if (!(data instanceof String) || data.length() > 12) {
            return null;
        }
        var hasTrue = data.find("true") != null;
        var hasFalse = data.find("false") != null;
        if (hasTrue != hasFalse) {
            return hasTrue;
        }
        return null;
    }

    // The devices to watch.
    function ids(warn as Dictionary) as Array {
        var stored = Application.Storage.getValue("warnIds");
        if (stored instanceof Array) {
            return stored;
        }
        var devices = warn["devices"];
        return devices instanceof Array ? devices : [];
    }

    function onStates() as Dictionary {
        var on = Application.Storage.getValue("warnOn");
        return on instanceof Dictionary ? on : {};
    }

    function needsPresence(warn as Dictionary) as Boolean {
        var w = when(warn);
        return "me".equals(w) || "all".equals(w);
    }

    function presenceFresh() as Boolean {
        var at = Application.Storage.getValue("warnAwayAt");
        if (!(at instanceof Number)) {
            return false;
        }
        var age = Time.now().value() - at;
        return age >= 0 && age < FRESH;
    }

    // Works out "warnLine" and "warnWhy" from what is stored.
    function refresh() as Void {
        var warn = settings();
        try {
            if (warn != null) {
                var w = when(warn);
                var n = count(ids(warn), onStates());
                if (shouldWarn(n, w, Application.Storage.getValue("warnAway"))) {
                    Application.Storage.setValue("warnLine", line(n));
                    Application.Storage.setValue("warnWhy", reason(w));
                    return;
                }
            }
            Application.Storage.deleteValue("warnLine");
            Application.Storage.deleteValue("warnWhy");
        } catch (e) {
            // Storage full: the old line stays.
        }
    }

    // Stores a check's result: {"on" => {id => Boolean}} and/or
    // {"away" => Boolean or null} (present only when that part was checked).
    function save(result as Dictionary) as Boolean {
        try {
            var on = result["on"];
            if (on instanceof Dictionary) {
                Application.Storage.setValue("warnOn", on);
            }
            if (result.hasKey("away")) {
                var away = result["away"];
                if (away instanceof Boolean) {
                    Application.Storage.setValue("warnAway", away);
                } else {
                    Application.Storage.deleteValue("warnAway");
                }
                Application.Storage.setValue("warnAwayAt", Time.now().value());
            }
        } catch (e) {
            return false;
        }
        refresh();
        return true;
    }

    const EXIT_MAX_ON = 60;  // device states that safely fit the exit data

    // What the background hands back: {"saved" => true} once stored, else
    // the result, without device states when there are too many.
    function exitData(result as Dictionary) as Dictionary {
        if (result["saved"] != false) {
            return {"saved" => true};
        }
        var on = result["on"];
        if (on instanceof Dictionary && on.size() > EXIT_MAX_ON) {
            result.remove("on");
        }
        return result;
    }

}

// The app's side of the warning: which devices to watch and their states,
// from the device list each time it is saved.
module WarnList {

    // The warning's own device ids, or else every starred light, plug,
    // switch and dimmer (the list is the starred devices when starred is
    // true). No stars and none chosen: nothing is watched.
    function idsFor(list as Array<Array>, chosen, starred as Boolean) as Array<String> {
        var ids = [] as Array<String>;
        if (chosen instanceof Array && chosen.size() > 0) {
            for (var i = 0; i < chosen.size(); i++) {
                var id = (chosen as Array)[i];
                if (id instanceof String) {
                    ids.add(id);
                }
            }
            return ids;
        }
        if (!starred) {
            return ids;
        }
        for (var i = 0; i < list.size(); i++) {
            var entry = list[i];
            var kind = entry[Devices.KIND];
            if (kind == Devices.DIMMER || (kind == Devices.TOGGLE && "onoff".equals(entry[Devices.CAP]))) {
                ids.add(entry[Devices.ID] as String);
            }
        }
        return ids;
    }

    // States for the ids: from the list where it has the device (with onoff),
    // otherwise as known before.
    function statesFor(list as Array<Array>, ids as Array<String>, old as Dictionary) as Dictionary {
        var on = {} as Dictionary;
        for (var i = 0; i < ids.size(); i++) {
            if (old.hasKey(ids[i])) {
                on[ids[i]] = old[ids[i]];
            }
        }
        for (var i = 0; i < list.size(); i++) {
            var entry = list[i];
            var id = entry[Devices.ID];
            var kind = entry[Devices.KIND];
            if (on.hasKey(id) || ids.indexOf(id) >= 0) {
                if (kind == Devices.DIMMER || (kind == Devices.TOGGLE && "onoff".equals(entry[Devices.CAP]))) {
                    on[id] = entry[Devices.VALUE] == true;
                }
            }
        }
        return on;
    }

    // Called by Devices.save with the confirmed list.
    function update(list as Array<Array>) as Void {
        var warn = Warn.settings();
        if (warn == null) {
            Warn.refresh();
            return;
        }
        // Group members without a star of their own aren't watched by default.
        var ids = idsFor(Groups.visible(list, Groups.extraIds()), warn["devices"], Devices.favourites() != null);
        try {
            Application.Storage.setValue("warnIds", ids);
            Application.Storage.setValue("warnOn", statesFor(list, ids, Warn.onStates()));
        } catch (e) {
            // Storage full: the warning keeps its last state.
        }
        Warn.refresh();
    }

    // Forget presence, e.g. when new settings arrive (the user may differ).
    function clearPresence() as Void {
        Application.Storage.deleteValue("warnAway");
        Application.Storage.deleteValue("warnAwayAt");
        Application.Storage.deleteValue("warnIds");
    }

    // The background check runs every 15 minutes while the warning is on or
    // the complication has something to read (see Comp), once set up.
    function schedule() as Void {
        if (!(Toybox has :Background)) {
            return;
        }
        try {
            if (Comp.needsBackground(HomeyConfig.isConfigured(), Warn.settings() != null, Comp.queries().size())) {
                var t = Background.getTemporalEventRegisteredTime();
                if (!(t instanceof Time.Duration) || t.value() != Warn.INTERVAL) {
                    Background.registerForTemporalEvent(new Time.Duration(Warn.INTERVAL));
                }
            } else if (Background.getTemporalEventRegisteredTime() != null) {
                Background.deleteTemporalEvent();
            }
        } catch (e) {
            // Too soon after the last event: tried again next start.
        }
    }

    // The row's tap: the names of the lights that are on.
    function onNames(list as Array<Array>) as String {
        var warn = Warn.settings();
        if (warn == null) {
            return "";
        }
        return namesFor(list, Warn.ids(warn), Warn.onStates());
    }

    // Names of the watched devices that are on. Ones not in the list have
    // no name here, so they are counted: "Lamp, 2 more", or
    // "2 lights on (not in your list)".
    function namesFor(list as Array<Array>, ids as Array, on as Dictionary) as String {
        var text = "";
        var found = 0;
        for (var i = 0; i < list.size(); i++) {
            var id = list[i][Devices.ID];
            if (ids.indexOf(id) >= 0 && on[id] == true) {
                text += (text.length() > 0 ? ", " : "") + list[i][Devices.NAME];
                found++;
            }
        }
        var rest = Warn.count(ids, on) - found;
        if (rest > 0) {
            text = found > 0 ? text + ", " + rest + " more" : Warn.line(rest) + " (not in your list)";
        }
        return text;
    }
}

// Checks presence (if the warning needs it), then, with devices, each warning
// device one at a time with small requests. A device that is missing or too
// big for the memory is skipped (its last state is kept); no connection or a
// refused key ends the check. Calls done(result) with what it found, already
// saved. Stops starting requests after 20 s: background runs get 30 s.
(:background)
class WarnCheck {

    private var _done as Method;
    private var _withDevices as Boolean;
    private var _ids as Array = [];
    private var _next as Number = 0;
    private var _on as Dictionary = {};
    private var _result as Dictionary = {};
    private var _started as Number = 0;

    function initialize(withDevices as Boolean, done as Method) {
        _withDevices = withDevices;
        _done = done;
    }

    function start() as Void {
        _started = System.getTimer();
        var warn = Warn.settings();
        if (warn == null) {
            finish();
            return;
        }
        if (_withDevices) {
            _ids = Warn.ids(warn);
            // Keep known states for the watched ids only.
            var old = Warn.onStates();
            for (var i = 0; i < _ids.size(); i++) {
                if (old.hasKey(_ids[i])) {
                    _on[_ids[i]] = old[_ids[i]];
                }
            }
        }
        var w = Warn.when(warn);
        var user = warn["user"];
        if ("me".equals(w) && user instanceof String && user.length() > 0) {
            get("/api/manager/users/user/" + user, method(:onUser));
        } else if ("all".equals(w)) {
            get("/api/manager/users/user/", method(:onUsers));
        } else {
            nextDevice();
        }
    }

    function onUser(code as Number, data) as Void {
        onPresence(code, Warn.userAway(data));
    }

    function onUsers(code as Number, data) as Void {
        onPresence(code, Warn.allAway(data));
    }

    private function onPresence(code as Number, away as Boolean?) as Void {
        if (code >= 200 && code < 300) {
            _result["away"] = away;
        } else if (code == 401 || code == 403 || code == 404) {
            // Answered, but not allowed or no such user: presence unknown.
            _result["away"] = null;
        } else {
            finish();
            return;
        }
        nextDevice();
    }

    private function nextDevice() as Void {
        if (!_withDevices || _next >= _ids.size() || System.getTimer() - _started > 20000) {
            if (_withDevices) {
                _result["on"] = _on;
            }
            finish();
            return;
        }
        var id = _ids[_next];
        if (!(id instanceof String)) {
            _next++;
            nextDevice();
            return;
        }
        // Just the onoff value (a few bytes), not the whole device, which
        // can be too big for the background's memory.
        var request = new HomeyRequest("/api/manager/devices/device/" + id + "/capability/onoff",
            Communications.HTTP_REQUEST_METHOD_GET, null, method(:onDevice));
        request.asText = true;
        request.start();
    }

    function onDevice(code as Number, data) as Void {
        if (code >= 200 && code < 300) {
            var on = Warn.onoffText(data);
            if (on != null) {
                _on[_ids[_next]] = on;
            }
        } else if (code != 404 && !Net.isTooLarge(code)) {
            // No connection or the key was refused: keep what we have.
            if (_next > 0) {
                _result["on"] = _on;
            }
            finish();
            return;
        }
        _next++;
        nextDevice();
    }

    private function get(path as String, callback as Method) as Void {
        new HomeyRequest(path, Communications.HTTP_REQUEST_METHOD_GET, null, callback).start();
    }

    private function finish() as Void {
        // "saved" false tells the app to store the result itself.
        _result["saved"] = _result.size() > 0 ? Warn.save(_result) : true;
        _done.invoke(_result);
    }
}

// Every 15 minutes while the app is closed: the warning check, then the
// complication's values (see Comp).
(:background)
class HomeyService extends System.ServiceDelegate {

    private var _started as Number = 0;
    private var _result as Dictionary = {};

    function initialize() {
        ServiceDelegate.initialize();
    }

    function onTemporalEvent() as Void {
        if (!Comp.needsBackground(true, Warn.settings() != null, Comp.queries().size())) {
            Background.deleteTemporalEvent();
            Background.exit(null);
            return;
        }
        _started = System.getTimer();
        new WarnCheck(true, method(:onWarnDone)).start();
    }

    // Onoff states the warning just read are reused. No new requests after
    // 18 s: background runs get 30 s, and a request may retry the other
    // address.
    function onWarnDone(result as Dictionary) as Void {
        _result = result;
        new CompCheck(result["on"], _started + 18000, method(:onDone)).start();
    }

    // Exit data is limited to about 8 KB. The result is normally already
    // stored, so only a small note goes back.
    function onDone() as Void {
        Background.exit(Warn.exitData(_result) as Dictionary<String, Application.PropertyValueType>);
    }
}
