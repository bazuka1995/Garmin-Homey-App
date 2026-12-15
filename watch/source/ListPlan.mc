import Toybox.Application;
import Toybox.Lang;

// The order of the list's rows, from the phone's "order" and "layout"
// (see PhoneLink). "order" mixes device ids, group ids ("g:...") and flow
// refs ("f:" + flow id). "layout" is {"mode", "rooms"}:
//   "list"     every item in "order" order
//   "headings" flows and groups first, then each room as a heading and
//              its devices
//   "folders"  ("By room" on the phone) groups and one "Flows" row (which
//              opens the flows) first, then one row per room that opens
//              the room's own screen
// Starred devices in no room go into a last room, "Other".
// A row is [kind, value]; the kinds are below.
module ListPlan {

    const DEVICE = 0;  // value: index in the device list
    const GROUP = 1;   // value: the group
    const FLOW = 2;    // value: the flow
    const HEAD = 3;    // value: room name
    const ROOM = 4;    // value: [room name, [device list indexes]]
    const FLOWS = 5;   // value: the flows, in order (folders only)

    const OTHER = "Other";

    // The phone's "order", checked. Null when absent or empty.
    function parseOrder(value) as Array<String>? {
        var ids = Groups.ids(value);
        return ids.size() > 0 ? ids : null;
    }

    // The phone's "layout", checked. Null when absent.
    function parseLayout(value) as Dictionary? {
        if (!(value instanceof Dictionary)) {
            return null;
        }
        var mode = value["mode"];
        if (!"headings".equals(mode) && !"folders".equals(mode)) {
            mode = "list";
        }
        var rooms = [];
        var raw = value["rooms"];
        if (raw instanceof Array) {
            for (var i = 0; i < raw.size(); i++) {
                var r = (raw as Array)[i];
                if (r instanceof Array && r.size() >= 2) {
                    var name = r[0];
                    rooms.add([name instanceof String && name.length() > 0 ? name : "Room", Groups.ids(r[1])]);
                }
            }
        }
        return {"mode" => mode, "rooms" => rooms};
    }

    function mode() as String {
        var l = Application.Storage.getValue("layout");
        var m = l instanceof Dictionary ? l["mode"] : null;
        return m instanceof String ? m : "list";
    }

    function rooms() as Array {
        var l = Application.Storage.getValue("layout");
        var r = l instanceof Dictionary ? l["rooms"] : null;
        return r instanceof Array ? r : [];
    }

    // The phone's order, or the old one: flows, then the starred devices
    // and groups.
    function orderOr(order, flows as Array<Array>, favs as Array?) as Array {
        if (order instanceof Array) {
            return order;
        }
        var out = [];
        for (var i = 0; i < flows.size(); i++) {
            out.add("f:" + flows[i][Flows.F_ID]);
        }
        if (favs != null) {
            out.addAll(favs);
        }
        return out;
    }

    // The rows for a mode. Refs to flows, groups or devices that aren't
    // there are skipped; starred flows and groups missing from the order
    // come after it, and loaded devices without a row (except hidden group
    // members) last.
    function plan(mode as String, order as Array, rooms as Array, flows as Array<Array>,
            groups as Array<Array>, list as Array<Array>, hiddenIds as Array) as Array<Array> {
        var flat = !"headings".equals(mode) && !"folders".equals(mode);
        var out = [] as Array<Array>;
        var used = new [list.size()];
        var flowUsed = new [flows.size()];
        var groupUsed = new [groups.size()];
        var devOrder = [];
        // Folders: every flow goes into one "Flows" row, placed where the first one is.
        var folders = "folders".equals(mode);
        var flowRow = [] as Array<Array>;
        for (var i = 0; i < order.size(); i++) {
            var ref = order[i];
            if (!(ref instanceof String)) {
                continue;
            }
            if (ref.find("f:") == 0) {
                var id = ref.substring(2, ref.length());
                for (var j = 0; j < flows.size(); j++) {
                    if (flowUsed[j] == null && (flows[j][Flows.F_ID] as String).equals(id)) {
                        flowUsed[j] = true;
                        addFlow(out, folders, flowRow, flows[j]);
                        break;
                    }
                }
            } else if (Groups.isGroupId(ref)) {
                for (var j = 0; j < groups.size(); j++) {
                    if (groupUsed[j] == null && (groups[j][Groups.G_ID] as String).equals(ref)) {
                        groupUsed[j] = true;
                        out.add([GROUP, groups[j]]);
                        break;
                    }
                }
            } else if (flat) {
                var j = take(list, ref, used);
                if (j >= 0) {
                    out.add([DEVICE, j]);
                }
            } else {
                devOrder.add(ref);
            }
        }
        for (var j = 0; j < flows.size(); j++) {
            if (flowUsed[j] == null) {
                addFlow(out, folders, flowRow, flows[j]);
            }
        }
        for (var j = 0; j < groups.size(); j++) {
            if (groupUsed[j] == null) {
                out.add([GROUP, groups[j]]);
            }
        }
        if (flat) {
            var rest = unused(list, used, hiddenIds);
            for (var j = 0; j < rest.size(); j++) {
                out.add([DEVICE, rest[j]]);
            }
            return out;
        }
        for (var i = 0; i < rooms.size(); i++) {
            var room = rooms[i];
            if (!(room instanceof Array) || room.size() < 2 || !(room[1] instanceof Array)) {
                continue;
            }
            var refs = room[1] as Array;
            var idxs = [] as Array<Number>;
            for (var k = 0; k < refs.size(); k++) {
                // Group members that aren't starred have no row of their own.
                if (hiddenIds.indexOf(refs[k]) >= 0) {
                    continue;
                }
                var j = take(list, refs[k], used);
                if (j >= 0) {
                    idxs.add(j);
                }
            }
            addRoom(out, mode, room[0] instanceof String ? room[0] as String : "Room", idxs);
        }
        var other = [] as Array<Number>;
        for (var k = 0; k < devOrder.size(); k++) {
            var j = take(list, devOrder[k], used);
            if (j >= 0) {
                other.add(j);
            }
        }
        other.addAll(unused(list, used, hiddenIds));
        addRoom(out, mode, OTHER, other);
        return out;
    }

    // A flow row, or in folders the flow added to the one "Flows" row (which
    // goes in with the first flow; the array is shared, so later ones show).
    function addFlow(out as Array<Array>, folders as Boolean, flowRow as Array<Array>, flow as Array) as Void {
        if (!folders) {
            out.add([FLOW, flow]);
            return;
        }
        if (flowRow.size() == 0) {
            out.add([FLOWS, flowRow]);
        }
        flowRow.add(flow);
    }

    // A room with devices: a heading and its devices, or one folder row.
    function addRoom(out as Array<Array>, mode as String, name as String, idxs as Array<Number>) as Void {
        if (idxs.size() == 0) {
            return;
        }
        if ("folders".equals(mode)) {
            out.add([ROOM, [name, idxs]]);
            return;
        }
        out.add([HEAD, name]);
        for (var i = 0; i < idxs.size(); i++) {
            out.add([DEVICE, idxs[i]]);
        }
    }

    // The index of the first unused device with this id (now used), or -1.
    function take(list as Array<Array>, id, used as Array) as Number {
        if (!(id instanceof String)) {
            return -1;
        }
        for (var j = 0; j < list.size(); j++) {
            if (used[j] == null && id.equals(list[j][Devices.ID])) {
                used[j] = true;
                return j;
            }
        }
        return -1;
    }

    function unused(list as Array<Array>, used as Array, hiddenIds as Array) as Array<Number> {
        var out = [] as Array<Number>;
        for (var j = 0; j < list.size(); j++) {
            if (used[j] == null && hiddenIds.indexOf(list[j][Devices.ID]) < 0) {
                used[j] = true;
                out.add(j);
            }
        }
        return out;
    }

    function isLight(entry as Array) as Boolean {
        var kind = entry[Devices.KIND];
        return kind == Devices.DIMMER || (kind == Devices.TOGGLE && "onoff".equals(entry[Devices.CAP]));
    }

    // A folder row's second line: "1 of 3 on", or "3 devices" with no lights.
    function roomLabel(list as Array<Array>, idxs as Array) as String {
        var lights = 0;
        var on = 0;
        for (var i = 0; i < idxs.size(); i++) {
            var entry = list[idxs[i] as Number];
            if (isLight(entry)) {
                lights++;
                if (entry[Devices.VALUE] == true) {
                    on++;
                }
            }
        }
        if (lights > 0) {
            return on + " of " + lights + " on";
        }
        return idxs.size() + (idxs.size() == 1 ? " device" : " devices");
    }

    function anyOn(list as Array<Array>, idxs as Array) as Boolean {
        for (var i = 0; i < idxs.size(); i++) {
            var entry = list[idxs[i] as Number];
            if (isLight(entry) && entry[Devices.VALUE] == true) {
                return true;
            }
        }
        return false;
    }
}
