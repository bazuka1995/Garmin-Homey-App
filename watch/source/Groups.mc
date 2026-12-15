import Toybox.Application;
import Toybox.Graphics;
import Toybox.Lang;
import Toybox.WatchUi;

// Groups made in the phone app: several devices of one type shown and
// controlled as one row. The phone sends the starred ones as
// [id ("g:..."), name, type, [member ids]], type "onoff", "dim",
// "position" or "updown". Members that aren't starred themselves come in
// "extra": they are loaded but get no row of their own (hidden).
module Groups {

    // Positions in a group
    const G_ID = 0;
    const G_NAME = 1;
    const G_TYPE = 2;
    const G_MEMBERS = 3;

    function isGroupId(id) as Boolean {
        return id instanceof String && id.find("g:") == 0;
    }

    // Keeps only well-formed groups.
    function parse(raw) as Array<Array> {
        var out = [] as Array<Array>;
        if (!(raw instanceof Array)) {
            return out;
        }
        for (var i = 0; i < raw.size(); i++) {
            var g = (raw as Array)[i];
            if (!(g instanceof Array) || g.size() < 4) {
                continue;
            }
            var id = g[0];
            var name = g[1];
            var type = g[2];
            if (!isGroupId(id) || !(type instanceof String)
                || ["onoff", "dim", "position", "updown"].indexOf(type) < 0) {
                continue;
            }
            out.add([id, name instanceof String ? name : "Group", type, ids(g[3])]);
        }
        return out;
    }

    // Just the strings of an array (none if it isn't one).
    function ids(raw) as Array<String> {
        var out = [] as Array<String>;
        if (raw instanceof Array) {
            for (var i = 0; i < raw.size(); i++) {
                var id = (raw as Array)[i];
                if (id instanceof String && id.length() > 0) {
                    out.add(id);
                }
            }
        }
        return out;
    }

    function stored() as Array<Array> {
        var g = Application.Storage.getValue("groups");
        return g instanceof Array ? g as Array<Array> : [] as Array<Array>;
    }

    // Loaded only for groups, not shown as rows.
    function extraIds() as Array {
        var e = Application.Storage.getValue("extra");
        return e instanceof Array ? e : [];
    }

    function find(groups as Array<Array>, id) as Array? {
        for (var i = 0; i < groups.size(); i++) {
            if ((groups[i][G_ID] as String).equals(id)) {
                return groups[i];
            }
        }
        return null;
    }

    // What to read one device each: starred devices, then the extra members.
    function loadIds(favs as Array, extra as Array) as Array<String> {
        var out = [] as Array<String>;
        var n = favs.size();
        for (var i = 0; i < n + extra.size(); i++) {
            var id = i < n ? favs[i] : extra[i - n];
            if (id instanceof String && !isGroupId(id) && out.indexOf(id) < 0) {
                out.add(id);
            }
        }
        return out;
    }

    // The list without the hidden extras.
    function visible(list as Array<Array>, hiddenIds as Array) as Array<Array> {
        if (hiddenIds.size() == 0) {
            return list;
        }
        var out = [] as Array<Array>;
        for (var i = 0; i < list.size(); i++) {
            if (hiddenIds.indexOf(list[i][Devices.ID]) < 0) {
                out.add(list[i]);
            }
        }
        return out;
    }

    // Whether a loaded device can be driven by a group of this type.
    function fits(type as String, entry as Array) as Boolean {
        var kind = entry[Devices.KIND];
        if ("onoff".equals(type)) {
            return kind == Devices.DIMMER || (kind == Devices.TOGGLE && "onoff".equals(entry[Devices.CAP]));
        } else if ("dim".equals(type)) {
            return kind == Devices.DIMMER;
        } else if ("position".equals(type)) {
            return kind == Devices.POSITION;
        }
        return kind == Devices.UPDOWN;
    }

    // The group's loaded members, in the group's order. Others are ignored.
    function members(group as Array, list as Array<Array>) as Array<Array> {
        var out = [] as Array<Array>;
        var ids = group[G_MEMBERS] as Array;
        var type = group[G_TYPE] as String;
        for (var i = 0; i < ids.size(); i++) {
            for (var j = 0; j < list.size(); j++) {
                if ((list[j][Devices.ID] as String).equals(ids[i])) {
                    if (fits(type, list[j])) {
                        out.add(list[j]);
                    }
                    break;
                }
            }
        }
        return out;
    }

    function countOn(members as Array<Array>) as Number {
        var n = 0;
        for (var i = 0; i < members.size(); i++) {
            if (members[i][Devices.VALUE] == true) {
                n++;
            }
        }
        return n;
    }

    // Average of a number at pos, over members that are on (if onOnly).
    // Null when none has one.
    function average(members as Array<Array>, pos as Number, onOnly as Boolean) as Float? {
        var sum = 0.0;
        var n = 0;
        for (var i = 0; i < members.size(); i++) {
            var v = members[i][pos];
            if (Devices.isNumber(v) && (!onOnly || members[i][Devices.VALUE] == true)) {
                sum += (v as Numeric).toFloat();
                n++;
            }
        }
        return n > 0 ? sum / n : null;
    }

    // "up" or "down" if every member says so, else null.
    function commonState(members as Array<Array>) {
        var state = null;
        for (var i = 0; i < members.size(); i++) {
            var v = members[i][Devices.VALUE];
            if (!("up".equals(v) || "down".equals(v)) || (state != null && !(state as String).equals(v))) {
                return null;
            }
            state = v;
        }
        return state;
    }

    // The group as if it were one device, so icons and labels work as usual.
    function asEntry(group as Array, members as Array<Array>) as Array {
        var type = group[G_TYPE];
        var e = [group[G_ID], group[G_NAME], Devices.TOGGLE, "onoff", countOn(members) > 0, null];
        if ("dim".equals(type)) {
            e[Devices.KIND] = Devices.DIMMER;
            e[Devices.DIM] = average(members, Devices.DIM, true);
        } else if ("position".equals(type)) {
            e[Devices.KIND] = Devices.POSITION;
            e[Devices.CAP] = "windowcoverings_set";
            e[Devices.VALUE] = average(members, Devices.VALUE, false);
        } else if ("updown".equals(type)) {
            e[Devices.KIND] = Devices.UPDOWN;
            e[Devices.CAP] = "windowcoverings_state";
            e[Devices.VALUE] = commonState(members);
        }
        return e;
    }

    // Row text: "2 lights · 1 on", "On · 60%", "40% open", "Open".
    function label(group as Array, list as Array<Array>) as String {
        var m = members(group, list);
        if (m.size() == 0) {
            return "Not loaded";
        }
        var type = group[G_TYPE];
        var e = asEntry(group, m);
        if ("onoff".equals(type)) {
            return m.size() + (m.size() == 1 ? " light · " : " lights · ") + countOn(m) + " on";
        } else if ("dim".equals(type)) {
            return Devices.dimmerLabel(e, " · ");
        } else if ("position".equals(type)) {
            return Devices.positionLabel(e[Devices.VALUE]);
        }
        return Devices.stateLabel(e[Devices.VALUE]);
    }

    // The group screen's first row: "All lights" or "All blinds".
    function allName(group as Array) as String {
        var type = group[G_TYPE];
        return "onoff".equals(type) || "dim".equals(type) ? "All lights" : "All blinds";
    }

    // Its second line: "On", "Off" or "1 of 2 on" for on/off groups, else
    // the row text.
    function allLabel(group as Array, list as Array<Array>) as String {
        if (!"onoff".equals(group[G_TYPE])) {
            return label(group, list);
        }
        var m = members(group, list);
        if (m.size() == 0) {
            return "Not loaded";
        }
        var on = countOn(m);
        return on == 0 ? "Off" : (on == m.size() ? "On" : on + " of " + m.size() + " on");
    }

    // Glance line:"Lights On", "Lights 1/2 on", "Blinds 40%", "Blinds Open".
    function glanceText(group as Array, list as Array<Array>) as String {
        var name = group[G_NAME] as String;
        var m = members(group, list);
        if (m.size() == 0) {
            return name;
        }
        var type = group[G_TYPE];
        var e = asEntry(group, m);
        var status = "";
        if ("onoff".equals(type)) {
            var on = countOn(m);
            status = on == 0 ? "Off" : (on == m.size() ? "On" : on + "/" + m.size() + " on");
        } else if ("position".equals(type)) {
            status = e[Devices.VALUE] == null ? "" : Devices.percent(e[Devices.VALUE]) + "%";
        } else {
            status = Devices.shortStatus(e);
        }
        return status.length() > 0 ? name + " " + status : name;
    }
}

// Sends one value to several devices, one at a time (the watch only queues
// a few requests over Bluetooth), and tells done(ok, code) once all have
// answered (ok only if all did). Add the members with set/dim, then go().
// A member that fails rolls back only itself and gets a "Couldn't change
// <name>" toast.
class GroupSend {

    private var _list as Array<Array>;
    private var _done as Method?;
    private var _actions as Array<CapabilityAction or DimAction> = [] as Array<CapabilityAction or DimAction>;
    private var _next as Number = 0;
    private var _failed as Boolean = false;
    private var _code as Number = 200;
    private var _answered as Number = 0;
    private var _failures as Number = 0;

    function initialize(list as Array<Array>, done as Method?) {
        _list = list;
        _done = done;
    }

    // A capability change; shown = show it at once (toggles), sent in turn.
    function set(member as Array, value, shown as Boolean) as Void {
        // No row given: DeviceMenu.refreshRow finds the member's rows.
        var action = new CapabilityAction(_list, member, null, value,
            new MemberResult(self, member[Devices.NAME] as String).method(:onDone));
        if (shown) {
            action.show();
        }
        _actions.add(action);
    }

    function dim(member as Array, value as Float) as Void {
        _actions.add(new DimAction(_list, member, null, value,
            new MemberResult(self, member[Devices.NAME] as String).method(:onDone)));
    }

    function count() as Number {
        return _actions.size();
    }

    // Starts sending. Nothing added: nothing happens.
    function go() as Void {
        if (_next == 0 && _actions.size() > 0) {
            sendNext();
        }
    }

    private function sendNext() as Void {
        var action = _actions[_next];
        _next++;
        if (action instanceof DimAction) {
            (action as DimAction).start();
        } else {
            (action as CapabilityAction).start();
        }
    }

    function memberDone(name as String, ok as Boolean, code as Number) as Void {
        _answered++;
        if (!ok) {
            _failed = true;
            _failures++;
            _code = code;
            Ui.toast("Couldn't change " + name);
        }
        if (_next < _actions.size()) {
            sendNext();
            return;
        }
        var done = _done;
        _done = null;
        if (done != null) {
            // The listener buzzes.
            done.invoke(!_failed, _code);
        } else {
            // One buzz for the whole group.
            var buzz = Buzz.forGroup(_answered, _failures);
            if (buzz != null) {
                Buzz.result(buzz);
            }
        }
    }
}

// One member's answer, passed on to its GroupSend with the member's name.
class MemberResult {

    private var _send as GroupSend;
    private var _name as String;

    function initialize(send as GroupSend, name as String) {
        _send = send;
        _name = name;
    }

    function onDone(ok as Boolean, code as Number) as Void {
        _send.memberDone(_name, ok, code);
    }
}

// A group row's icon: the type's icon from the members, with a small stack
// mark (two squares) in the corner.
class GroupIcon extends WatchUi.Drawable {

    private var _group as Array;
    private var _list as Array<Array>;
    private var _icon as DeviceIcon;

    function initialize(group as Array, list as Array<Array>) {
        Drawable.initialize({});
        _group = group;
        _list = list;
        _icon = new DeviceIcon(Groups.asEntry(group, Groups.members(group, list)));
    }

    function draw(dc as Graphics.Dc) as Void {
        _icon.setEntry(Groups.asEntry(_group, Groups.members(_group, _list)));
        _icon.draw(dc);
        var w = dc.getWidth();
        var h = dc.getHeight();
        var b = (w < h ? w : h) * 0.30;
        var q = b * 0.7;
        dc.setPenWidth(1);
        dc.setColor(Graphics.COLOR_LT_GRAY, Graphics.COLOR_TRANSPARENT);
        dc.drawRectangle(w - 1 - q, h - 1 - b, q, q);
        dc.setColor(Graphics.COLOR_BLACK, Graphics.COLOR_TRANSPARENT);
        dc.fillRectangle(w - 1 - b, h - 1 - q, q, q);
        dc.setColor(Graphics.COLOR_LT_GRAY, Graphics.COLOR_TRANSPARENT);
        dc.drawRectangle(w - 1 - b, h - 1 - q, q, q);
    }
}
