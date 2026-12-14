import Toybox.Application;
import Toybox.Graphics;
import Toybox.Lang;
import Toybox.Time;
import Toybox.WatchUi;

// Homey's device list is large, so right after it arrives each controllable
// device is reduced to a small array: [id, name, kind, capability, value].
// The reduced list is cached for the glance and for when Homey can't be reached.
module Devices {

    // Positions in a device entry
    const ID = 0;
    const NAME = 1;
    const KIND = 2;
    const CAP = 3;
    const VALUE = 4;
    const CLIMATE = 5;   // thermostats only: an array, see C_* below
    const DIM = 5;       // dimmers only: brightness 0.0..1.0, or null
    const READINGS = 5;  // sensors only: an array, see R_* below
    const BATT_LOW = 6;  // not sensors: true with a low battery, else absent

    // Kinds
    const TOGGLE = 0;    // onoff, or windowcoverings_closed: true/false
    const POSITION = 1;  // windowcoverings_set: 0.0 (closed) to 1.0 (open)
    const UPDOWN = 2;    // windowcoverings_state: "up" / "idle" / "down"
    const THERMO = 3;    // target_temperature (VALUE), plus mode, fan and power
    const DIMMER = 4;    // onoff (VALUE) plus dim (DIM)
    const SENSOR = 5;    // read only: readings in READINGS, VALUE is null

    // Positions in a sensor's READINGS array; null when the device lacks it.
    const R_TEMP = 0;     // measure_temperature
    const R_HUM = 1;      // measure_humidity, 0..100
    const R_CONTACT = 2;  // alarm_contact: true = open
    const R_MOTION = 3;   // alarm_motion
    const R_BATTERY = 4;  // measure_battery, 0..100
    const R_BATT_LOW = 5; // alarm_battery

    // Below this battery percentage a sensor says "Low battery".
    const LOW_BATTERY = 15;

    // Positions in a thermostat's CLIMATE array. A mode or fan is
    // [capability id, current value, [[option id, title], ...]] or null.
    const C_MEASURED = 0;
    const C_MIN = 1;
    const C_MAX = 2;
    const C_STEP = 3;
    const C_MODE = 4;
    const C_FAN = 5;
    const C_POWER = 6;   // true/false, or null without an onoff capability

    // Positions in a mode or fan array
    const E_CAP = 0;
    const E_VALUE = 1;
    const E_OPTIONS = 2;

    // Starred devices sent by the phone app, in the phone's order (or null).
    function favourites() as Array? {
        var favs = Application.Storage.getValue("favs");
        if (favs instanceof Array && favs.size() > 0) {
            return favs;
        }
        return null;
    }

    // With favourites: just those, in that order. Without: everything
    // controllable, sorted by name.
    function fromHomey(data as Dictionary, favs as Array?) as Array<Array> {
        var list = [] as Array<Array>;
        if (favs != null) {
            for (var i = 0; i < favs.size(); i++) {
                var entry = fromDevice(data[favs[i]]);
                if (entry != null) {
                    list.add(entry);
                }
            }
            return list;
        }
        var keys = data.keys();
        for (var i = 0; i < keys.size(); i++) {
            var entry = fromDevice(data[keys[i]]);
            if (entry != null) {
                list.add(entry);
            }
        }
        sortByName(list);
        return list;
    }

    function fromDevice(device) as Array? {
        if (!(device instanceof Dictionary)) {
            return null;
        }
        var id = device["id"];
        var name = device["name"];
        var caps = device["capabilitiesObj"];
        if (!(id instanceof String) || !(caps instanceof Dictionary)) {
            return null;
        }
        if (!(name instanceof String)) {
            name = "Device";
        }
        var entry = null;
        // Blinds first: some blinds also have an on/off capability.
        if (caps.hasKey("windowcoverings_set")) {
            entry = [id, name, POSITION, "windowcoverings_set", capValue(caps, "windowcoverings_set")];
        } else if (caps.hasKey("windowcoverings_state")) {
            entry = [id, name, UPDOWN, "windowcoverings_state", capValue(caps, "windowcoverings_state")];
        } else if (caps.hasKey("target_temperature")) {
            // Thermostats and air conditioners before on/off: many have onoff too.
            entry = [id, name, THERMO, "target_temperature", capValue(caps, "target_temperature"), climate(caps)];
        } else if (caps.hasKey("onoff")) {
            var on = capValue(caps, "onoff") == true;
            if (caps.hasKey("dim")) {
                var dim = capValue(caps, "dim");
                entry = [id, name, DIMMER, "onoff", on, isNumber(dim) ? dim : null];
            } else {
                entry = [id, name, TOGGLE, "onoff", on];
            }
        } else if (caps.hasKey("windowcoverings_closed")) {
            entry = [id, name, TOGGLE, "windowcoverings_closed", capValue(caps, "windowcoverings_closed") == true];
        }
        if (entry != null) {
            // A low battery is kept at BATT_LOW (sensors keep it in READINGS).
            if (batteryLow([null, null, null, null, capValue(caps, "measure_battery"), capValue(caps, "alarm_battery")])) {
                if (entry.size() < BATT_LOW) {
                    entry.add(null);
                }
                entry.add(true);
            }
            return entry;
        }
        var readings = sensorReadings(caps);
        if (readings != null) {
            return [id, name, SENSOR, "sensor", null, readings];
        }
        return null;
    }

    // A sensor's readings in R_* order, or null if it has none of them.
    function sensorReadings(caps as Dictionary) as Array? {
        var ids = ["measure_temperature", "measure_humidity", "alarm_contact",
            "alarm_motion", "measure_battery", "alarm_battery"];
        var readings = new [ids.size()];
        var found = false;
        for (var i = 0; i < ids.size(); i++) {
            if (caps.hasKey(ids[i])) {
                found = true;
                var v = capValue(caps, ids[i]);
                if (isNumber(v) || v instanceof Boolean) {
                    readings[i] = v;
                }
            }
        }
        return found ? readings : null;
    }

    function batteryLow(r as Array) as Boolean {
        var level = r[R_BATTERY];
        return r[R_BATT_LOW] == true || (isNumber(level) && level < LOW_BATTERY);
    }

    // How many loaded devices have a low battery (for the complication).
    function lowBatteryCount(list as Array<Array>) as Number {
        var n = 0;
        for (var i = 0; i < list.size(); i++) {
            var e = list[i];
            if (e[KIND] == SENSOR ? batteryLow(e[READINGS] as Array) : e.size() > BATT_LOW && e[BATT_LOW] == true) {
                n++;
            }
        }
        return n;
    }

    // Open contact, motion or a low battery: worth a different colour.
    function sensorAlert(entry as Array) as Boolean {
        var r = entry[READINGS] as Array;
        return r[R_CONTACT] == true || r[R_MOTION] == true || batteryLow(r);
    }

    // e.g. "21.5° · 48%", "Open · Low battery", "Battery 80%".
    function sensorLabel(entry as Array) as String {
        var r = entry[READINGS] as Array;
        var parts = [] as Array<String>;
        if (isNumber(r[R_TEMP])) {
            parts.add(temperature(r[R_TEMP], 0.1));
        }
        if (isNumber(r[R_HUM])) {
            parts.add((r[R_HUM] + 0.5).toNumber() + "%");
        }
        if (r[R_CONTACT] instanceof Boolean) {
            parts.add(r[R_CONTACT] == true ? "Open" : "Closed");
        }
        if (r[R_MOTION] instanceof Boolean) {
            parts.add(r[R_MOTION] == true ? "Motion" : "No motion");
        }
        if (batteryLow(r)) {
            parts.add("Low battery");
        } else if (parts.size() == 0 && isNumber(r[R_BATTERY])) {
            parts.add("Battery " + (r[R_BATTERY] + 0.5).toNumber() + "%");
        }
        if (parts.size() == 0) {
            return "No readings";
        }
        var text = parts[0];
        for (var i = 1; i < parts.size(); i++) {
            text += " · " + parts[i];
        }
        return text;
    }

    // Everything a sensor knows, for the toast when its row is tapped.
    function sensorDetails(entry as Array) as String {
        var text = sensorLabel(entry);
        var level = (entry[READINGS] as Array)[R_BATTERY];
        if (isNumber(level) && text.find("Battery") == null) {
            text += " · Battery " + (level + 0.5).toNumber() + "%";
        }
        return text;
    }

    // "On · 60%", "On" (brightness unknown) or "Off".
    function dimmerLabel(entry as Array, sep as String) as String {
        if (entry[VALUE] != true) {
            return "Off";
        }
        var dim = entry[DIM];
        return isNumber(dim) ? "On" + sep + percent(dim) + "%" : "On";
    }

    // Same rules as the phone app: mode is thermostat_mode if present, else an
    // enum capability with "mode" in its id; fan is an enum with "fan" in it.
    function climate(caps as Dictionary) as Array {
        var target = caps["target_temperature"];
        var min = 5;
        var max = 35;
        var step = 0.5;
        if (target instanceof Dictionary) {
            if (isNumber(target["min"])) { min = target["min"]; }
            if (isNumber(target["max"])) { max = target["max"]; }
            if (isNumber(target["step"]) && target["step"] > 0) { step = target["step"]; }
        }
        var modeId = null;
        var fanId = null;
        var keys = caps.keys();
        for (var i = 0; i < keys.size(); i++) {
            var key = keys[i];
            var cap = caps[key];
            if (!(key instanceof String) || !(cap instanceof Dictionary) || !"enum".equals(cap["type"])) {
                continue;
            }
            if (key.find("fan") != null) {
                if (fanId == null) { fanId = key; }
            } else if ("thermostat_mode".equals(key) || (modeId == null && key.find("mode") != null)) {
                modeId = key;
            }
        }
        var power = null;
        if (caps.hasKey("onoff")) {
            power = capValue(caps, "onoff") == true;
        }
        return [capValue(caps, "measure_temperature"), min, max, step,
            enumCap(caps, modeId), enumCap(caps, fanId), power];
    }

    function enumCap(caps as Dictionary, id) as Array? {
        if (id == null) {
            return null;
        }
        var cap = caps[id] as Dictionary;
        var options = [];
        var values = cap["values"];
        if (values instanceof Array) {
            for (var i = 0; i < values.size(); i++) {
                var v = values[i];
                if (v instanceof Dictionary && v["id"] instanceof String) {
                    var title = v["title"];
                    if (title instanceof Dictionary) {
                        title = title["en"];
                    }
                    options.add([v["id"], title instanceof String ? title : v["id"]]);
                }
            }
        }
        var value = cap["value"];
        return [id, value instanceof String ? value : null, options];
    }

    // The title of a mode or fan's current option, e.g. "Cool".
    function enumTitle(e) as String? {
        if (!(e instanceof Array) || e[E_VALUE] == null) {
            return null;
        }
        var options = e[E_OPTIONS] as Array;
        for (var i = 0; i < options.size(); i++) {
            var option = options[i] as Array;
            if ((option[0] as String).equals(e[E_VALUE])) {
                return option[1] as String;
            }
        }
        return e[E_VALUE] as String;
    }

    // "22°" or "21.5°", depending on the thermostat's step.
    function temperature(value, step) as String {
        if (!isNumber(value)) {
            return "--";
        }
        if (step >= 1 || value.toFloat() == value.toNumber().toFloat()) {
            return (value + 0.5).toNumber() + "°";
        }
        return value.format("%.1f") + "°";
    }

    // Menu row text, e.g. "22° · Cool".
    function thermoLabel(entry as Array) as String {
        var c = entry[CLIMATE] as Array;
        var text = temperature(entry[VALUE], c[C_STEP]);
        if (c[C_POWER] == false) {
            return text + " · Off";
        }
        var mode = enumTitle(c[C_MODE]);
        return mode != null ? text + " · " + mode : text;
    }

    function capValue(caps as Dictionary, cap as String) {
        var c = caps[cap];
        if (c instanceof Dictionary) {
            return c["value"];
        }
        return null;
    }

    // Insertion sort by lower-case name (Monkey C has no built-in sort).
    function sortByName(list as Array<Array>) as Void {
        var keys = new [list.size()];
        for (var i = 0; i < list.size(); i++) {
            keys[i] = (list[i][NAME] as String).toLower().toUtf8Array();
        }
        for (var i = 1; i < list.size(); i++) {
            var entry = list[i];
            var key = keys[i];
            var j = i - 1;
            while (j >= 0 && isBefore(key, keys[j])) {
                list[j + 1] = list[j];
                keys[j + 1] = keys[j];
                j--;
            }
            list[j + 1] = entry;
            keys[j + 1] = key;
        }
    }

    function isBefore(a as Array<Number>, b as Array<Number>) as Boolean {
        var n = a.size() < b.size() ? a.size() : b.size();
        for (var i = 0; i < n; i++) {
            if (a[i] != b[i]) {
                return a[i] < b[i];
            }
        }
        return a.size() < b.size();
    }

    // ---- Cache, also read by the glance ----

    // Toggles sent but not yet answered: device id -> the value before the tap.
    var pendingValues as Dictionary = {} as Dictionary;

    function isPending(id) as Boolean {
        return pendingValues.hasKey(id);
    }

    function markPending(id as String, before) as Void {
        pendingValues[id] = before;
    }

    function clearPending(id as String) as Void {
        pendingValues.remove(id);
    }

    // The list as Homey last confirmed it: entries with a toggle still on
    // its way are copied with their value from before the tap.
    function storable(list as Array<Array>) as Array<Array> {
        if (pendingValues.size() == 0) {
            return list;
        }
        var out = [] as Array<Array>;
        for (var i = 0; i < list.size(); i++) {
            var entry = list[i];
            var id = entry[ID];
            if (pendingValues.hasKey(id)) {
                entry = entry.slice(0, null);
                entry[VALUE] = pendingValues[id];
            }
            out.add(entry);
        }
        return out;
    }

    function save(list as Array<Array>) as Void {
        list = storable(list);
        try {
            Application.Storage.setValue("devices", list);
            Application.Storage.setValue("summary", summary(Groups.visible(list, Groups.extraIds())));
            Application.Storage.setValue("updated", Time.now().value());
        } catch (e) {
            // Storage full: the app still works, only the cache is stale.
        }
        saveGlance(list);
        WarnList.update(list);
        CompPlan.update(list);
        DeviceMenu.refreshWarning();
    }

    // The glance's lines, worked out here so the glance only reads strings.
    function saveGlance(list as Array<Array>?) as Void {
        try {
            Application.Storage.setValue("glanceLines",
                glanceLines(list, Application.Storage.getValue("glance")));
        } catch (e) {
            // Storage full: the glance keeps its old lines.
        }
    }

    // choices: up to 2 of "summary", "" (nothing), a device id or a group id,
    // sent by the phone. Without choices: just the summary. Returns 0 to 2 lines.
    function glanceLines(list as Array<Array>?, choices) as Array<String> {
        return glanceLinesWith(list, choices, Groups.stored(), Groups.extraIds());
    }

    // The same with the groups and hidden ids given (for tests). The summary
    // counts only devices with their own row.
    function glanceLinesWith(list as Array<Array>?, choices, groups as Array<Array>, hiddenIds as Array) as Array<String> {
        if (!(choices instanceof Array)) {
            choices = ["summary", ""];
        }
        var lines = [] as Array<String>;
        var n = (choices as Array).size();
        for (var i = 0; i < n && lines.size() < 2; i++) {
            var choice = (choices as Array)[i];
            if (!(choice instanceof String) || choice.length() == 0 || list == null) {
                continue;
            }
            if ("summary".equals(choice)) {
                lines.add(summary(Groups.visible(list, hiddenIds)));
                continue;
            }
            if (Groups.isGroupId(choice)) {
                var group = Groups.find(groups, choice);
                if (group != null) {
                    lines.add(Groups.glanceText(group, list));
                }
                continue;
            }
            for (var j = 0; j < list.size(); j++) {
                var entry = list[j] as Array;
                if (choice.equals(entry[ID])) {
                    lines.add(glanceText(entry));
                    break;
                }
            }
        }
        return lines;
    }

    // e.g. "Lounge lamp On" or "Aircon 22° · Cool"
    function glanceText(entry as Array) as String {
        var status = shortStatus(entry);
        var name = entry[NAME] as String;
        return status.length() > 0 ? name + " " + status : name;
    }

    // A device's state in a word or two, e.g. "On", "40%", "Closed".
    function shortStatus(entry as Array) as String {
        var kind = entry[KIND];
        var value = entry[VALUE];
        if (kind == TOGGLE) {
            if ("onoff".equals(entry[CAP])) {
                return value == true ? "On" : "Off";
            }
            return value == true ? "Closed" : "Open";
        } else if (kind == POSITION) {
            return percent(value) + "%";
        } else if (kind == UPDOWN) {
            return "up".equals(value) || "down".equals(value) ? stateLabel(value) : "";
        } else if (kind == THERMO) {
            return thermoLabel(entry);
        } else if (kind == DIMMER) {
            return dimmerLabel(entry, " ");
        } else if (kind == SENSOR) {
            return sensorLabel(entry);
        }
        return "";
    }

    function load() as Array<Array>? {
        var list = Application.Storage.getValue("devices");
        if (list instanceof Array) {
            return list as Array<Array>;
        }
        return null;
    }

    // e.g. "3 on, blind 40%" or "3 on, 2/4 blinds open"
    function summary(list as Array<Array>) as String {
        var on = 0;
        var blinds = 0;
        var open = 0;
        var lastPosition = null;
        for (var i = 0; i < list.size(); i++) {
            var entry = list[i];
            var kind = entry[KIND];
            if ((kind == DIMMER || (kind == TOGGLE && "onoff".equals(entry[CAP]))) && entry[VALUE] == true) {
                on++;
            } else if (entry[KIND] == POSITION && isNumber(entry[VALUE])) {
                blinds++;
                lastPosition = entry[VALUE];
                if (percent(lastPosition) > 5) {
                    open++;
                }
            }
        }
        var text = on + " on";
        if (blinds == 1) {
            text += ", blind " + percent(lastPosition) + "%";
        } else if (blinds > 1) {
            text += ", " + open + "/" + blinds + " blinds open";
        }
        return text;
    }

    // ---- Labels ----

    function isNumber(value) as Boolean {
        return value instanceof Number || value instanceof Float || value instanceof Double;
    }

    // 0.0..1.0 -> 0..100
    function percent(value) as Number {
        if (!isNumber(value)) {
            return 0;
        }
        var p = (value * 100 + 0.5).toNumber();
        if (p < 0) {
            return 0;
        }
        return p > 100 ? 100 : p;
    }

    function positionLabel(value) as String {
        if (!isNumber(value)) {
            return "Position unknown";
        }
        return percent(value) + "% open";
    }

    function stateLabel(value) as String {
        if ("up".equals(value)) {
            // Homey keeps the last command, so say where the blind went.
            return "Open";
        } else if ("down".equals(value)) {
            return "Closed";
        }
        return "Open or close";
    }
}

// Loads the starred devices one at a time, in the phone's order. Homey's full
// device list can be too big for the watch, but one device always fits.
// A device that no longer exists (404), or one too big for the watch, is
// skipped; any other error stops the load. If nothing loaded and every device
// was 404, the address is probably wrong, so that counts as a failure (the
// offline cache stays). Calls done(code, list), with list null on failure,
// and progress(index, total) before each device.
class FavouritesLoader {

    private var _ids as Array;
    private var _done as Method;
    private var _progress as Method;
    private var _list as Array<Array> = [] as Array<Array>;
    private var _next as Number = 0;
    private var _missing as Number = 0;
    private var _lastSkip as Number = 404;

    function initialize(ids as Array, done as Method, progress as Method) {
        _ids = ids;
        _done = done;
        _progress = progress;
    }

    function start() as Void {
        fetchNext();
    }

    private function fetchNext() as Void {
        while (_next < _ids.size() && !(_ids[_next] instanceof String)) {
            _next++;
        }
        if (_next >= _ids.size()) {
            // Every starred device was missing or too big: that is an
            // error, not an empty list (which would wipe the saved list).
            if (_list.size() == 0 && _missing > 0 && _missing == _ids.size()) {
                _done.invoke(_lastSkip, null);
            } else {
                _done.invoke(200, _list);
            }
            return;
        }
        _progress.invoke(_next, _ids.size());
        HomeyApi.getDevice(_ids[_next] as String, method(:onDevice));
    }

    function onDevice(code as Number, data) as Void {
        if (HomeyApi.isSuccess(code)) {
            var entry = Devices.fromDevice(data);
            if (entry != null) {
                _list.add(entry);
            }
        } else if (code == 404 || HomeyApi.isTooLarge(code)) {
            _missing++;
            _lastSkip = code;
        } else {
            _done.invoke(code, null);
            return;
        }
        _next++;
        fetchNext();
    }
}

// Sends one change (toggle, blind position, up/stop/down) and updates the menu
// row (text and icon) and the cache when Homey accepts it. An optional
// listener hears the result.
class CapabilityAction {

    private var _list as Array<Array>;
    private var _entry as Array;
    private var _item as WatchUi.MenuItem?;  // null: no row of its own
    private var _value;
    private var _listener as Method?;
    private var _shown as Boolean = false;
    private var _before = null;
    // True: no buzz of its own (part of a bigger change that buzzes once).
    var quiet as Boolean = false;

    function initialize(list as Array<Array>, entry as Array, item as WatchUi.MenuItem?, value, listener as Method?) {
        _list = list;
        _entry = entry;
        _item = item;
        _value = value;
        _listener = listener;
    }

    function start() as Void {
        HomeyApi.setCapability(_entry[Devices.ID] as String, _entry[Devices.CAP] as String, _value, method(:onResponse));
    }

    // For toggles: shows the new value straight away and sends it. Until
    // Homey answers, the cache keeps the old value; if Homey refuses, the old
    // value comes back (unless something else changed the entry meanwhile).
    function startShown() as Void {
        show();
        start();
    }

    // The showing part of startShown, for a change sent a bit later.
    function show() as Void {
        _shown = true;
        _before = _entry[Devices.VALUE];
        Devices.markPending(_entry[Devices.ID] as String, _before);
        _entry[Devices.VALUE] = _value;
        DeviceMenu.refreshRow(_item, _entry);
    }

    function onResponse(code, data) as Void {
        var listener = _listener;
        var ok = HomeyApi.isWriteOk(code);
        if (_shown) {
            Devices.clearPending(_entry[Devices.ID] as String);
        }
        if (ok) {
            _entry[Devices.VALUE] = _value;
            Devices.save(_list);
        } else {
            if (_shown && _entry[Devices.VALUE] == _value) {
                _entry[Devices.VALUE] = _before;
            }
            if (listener == null) {
                Ui.toast(HomeyApi.errorText(code));
            }
        }
        // Row text and icon from the entry, so they match what Homey has.
        DeviceMenu.refreshRow(_item, _entry);
        if (listener != null) {
            // The listener buzzes (or its group does, once).
            listener.invoke(ok, code);
        } else if (!quiet) {
            Buzz.result(ok);
        }
        WatchUi.requestUpdate();
    }
}

module Ui {
    function toast(text as String) as Void {
        if (WatchUi has :showToast) {
            WatchUi.showToast(text, null);
        }
    }

    // A device name at the top of a round screen, cut to fit inside the edge.
    function drawName(dc as Graphics.Dc, y as Numeric, name as String) as Void {
        var font = Graphics.FONT_XTINY;
        var fitted = Graphics.fitTextToArea(name, font, dc.getWidth() * 0.6, dc.getFontHeight(font) + 2, true);
        dc.drawText(dc.getWidth() / 2, y, font, fitted, Graphics.TEXT_JUSTIFY_CENTER);
    }
}
