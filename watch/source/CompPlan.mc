import Toybox.Application;
import Toybox.Lang;

// The app's side of the complication (see Comp): what to show, worked out
// from the device list each time it is saved. The phone sends
// "comp" => {"show" => "lights" | "device" | "temp" | "battery", "id" => "..."}.
// "battery" counts loaded devices with a low battery. It is worked out only
// when devices are saved (a fixed "text" plan): the background doesn't
// read batteries, so it stays cheap.
module CompPlan {

    // The phone's "comp" value, checked. Null when absent (lights).
    function parse(value) as Dictionary? {
        if (!(value instanceof Dictionary)) {
            return null;
        }
        var show = value["show"];
        if (!"device".equals(show) && !"temp".equals(show) && !"battery".equals(show)) {
            show = "lights";
        }
        var id = value["id"];
        return {"show" => show, "id" => id instanceof String ? id : ""};
    }

    function settings() as Dictionary {
        var c = parse(Application.Storage.getValue("comp"));
        return c != null ? c : {"show" => "lights", "id" => ""};
    }

    // The plan, [tag, [[id, capability], ...], fixed text], or null when
    // there is nothing to show. warnDevices: the warning's chosen devices,
    // which the lights count follows (whether the warning is on or not).
    function planFor(show as String, id as String, list as Array<Array>?, groups as Array<Array>,
            hiddenIds as Array, warnDevices, starred as Boolean) as Array? {
        if ("battery".equals(show)) {
            return list != null ? ["text", [], Devices.lowBatteryCount(list).toString()] : null;
        }
        if ("temp".equals(show)) {
            return id.length() > 0 ? ["temp", [[id, "measure_temperature"]], null] : null;
        }
        if ("device".equals(show)) {
            if (id.length() == 0) {
                return null;
            }
            if (Groups.isGroupId(id)) {
                return groupPlan(Groups.find(groups, id));
            }
            if (list != null) {
                for (var i = 0; i < list.size(); i++) {
                    if (id.equals(list[i][Devices.ID])) {
                        return devicePlan(list[i]);
                    }
                }
            }
            return null;
        }
        var visible = list != null ? Groups.visible(list, hiddenIds) : [] as Array<Array>;
        var ids = WarnList.idsFor(visible, warnDevices, starred);
        var q = [];
        for (var i = 0; i < ids.size(); i++) {
            q.add([ids[i], "onoff"]);
        }
        return ["lights", q, null];
    }

    function devicePlan(entry as Array) as Array {
        var id = entry[Devices.ID];
        var kind = entry[Devices.KIND];
        if (kind == Devices.TOGGLE) {
            return "onoff".equals(entry[Devices.CAP])
                ? ["onoff", [[id, "onoff"]], null]
                : ["closed", [[id, "windowcoverings_closed"]], null];
        } else if (kind == Devices.POSITION) {
            return ["pos", [[id, "windowcoverings_set"]], null];
        } else if (kind == Devices.UPDOWN) {
            return ["updown", [[id, "windowcoverings_state"]], null];
        } else if (kind == Devices.THERMO) {
            return ["target", [[id, "target_temperature"]], null];
        } else if (kind == Devices.DIMMER) {
            return ["dim", [[id, "onoff"], [id, "dim"]], null];
        }
        // A sensor: its temperature if it has one, else its label as is.
        var r = entry[Devices.READINGS] as Array;
        if (Devices.isNumber(r[Devices.R_TEMP])) {
            return ["temp", [[id, "measure_temperature"]], null];
        }
        return ["text", [], Devices.sensorLabel(entry)];
    }

    function groupPlan(group as Array?) as Array? {
        if (group == null) {
            return null;
        }
        var type = group[Groups.G_TYPE];
        var tag = "onoff";
        var cap = "onoff";
        if ("position".equals(type)) {
            tag = "pos";
            cap = "windowcoverings_set";
        } else if ("updown".equals(type)) {
            tag = "updown";
            cap = "windowcoverings_state";
        }
        var members = group[Groups.G_MEMBERS] as Array;
        var q = [];
        for (var i = 0; i < members.size(); i++) {
            q.add([members[i], cap]);
        }
        return [tag, q, null];
    }

    // A capability's value from a loaded entry; :none if it doesn't have it.
    function entryValue(entry as Array, cap as String) {
        var kind = entry[Devices.KIND];
        if ("onoff".equals(cap)) {
            if (kind == Devices.DIMMER || (kind == Devices.TOGGLE && "onoff".equals(entry[Devices.CAP]))) {
                return entry[Devices.VALUE] == true;
            } else if (kind == Devices.THERMO) {
                return (entry[Devices.CLIMATE] as Array)[Devices.C_POWER];
            }
        } else if ("dim".equals(cap)) {
            return kind == Devices.DIMMER ? entry[Devices.DIM] : :none;
        } else if ("measure_temperature".equals(cap)) {
            if (kind == Devices.SENSOR) {
                return (entry[Devices.READINGS] as Array)[Devices.R_TEMP];
            } else if (kind == Devices.THERMO) {
                return (entry[Devices.CLIMATE] as Array)[Devices.C_MEASURED];
            }
        } else if (cap.equals(entry[Devices.CAP])) {
            return entry[Devices.VALUE];
        }
        return :none;
    }

    // Values for the plan's queries: from the list, else the value the old
    // plan had for the same query, else the warning's known on/off state.
    function valuesFor(p as Array, list as Array<Array>?, oldQ as Array, oldVals as Array, known as Dictionary) as Array {
        var q = p[1] as Array;
        var vals = new [q.size()];
        for (var i = 0; i < q.size(); i++) {
            var query = q[i] as Array;
            var id = query[0];
            var cap = query[1] as String;
            var v = :none;
            if (list != null) {
                for (var j = 0; j < list.size() && v == :none; j++) {
                    if ((list[j][Devices.ID] as String).equals(id)) {
                        v = entryValue(list[j], cap);
                    }
                }
            }
            if (v == :none) {
                v = null;
                for (var j = 0; j < oldQ.size() && j < oldVals.size(); j++) {
                    var o = oldQ[j];
                    if (o instanceof Array && (o[0] as String).equals(id) && cap.equals(o[1])) {
                        v = oldVals[j];
                        break;
                    }
                }
                if (v == null && "onoff".equals(cap) && known[id] instanceof Boolean) {
                    v = known[id];
                }
            }
            vals[i] = v;
        }
        return vals;
    }

    // True if the plan was stored for this device: storeDevice puts the id
    // after the fixed text (so a "text" plan, which reads nothing, counts
    // too), and older plans that read only this device.
    function ownedBy(p as Array?, id as String) as Boolean {
        if (p != null && p.size() > 3 && id.equals(p[3])) {
            return true;
        }
        return onlyReads(p, id);
    }

    // True if the plan reads only this device (and reads something).
    function onlyReads(p as Array?, id as String) as Boolean {
        if (p == null || (p[1] as Array).size() == 0) {
            return false;
        }
        var q = p[1] as Array;
        for (var i = 0; i < q.size(); i++) {
            if (!(q[i] instanceof Array) || !id.equals((q[i] as Array)[0])) {
                return false;
            }
        }
        return true;
    }

    // Called with the confirmed list (or the cached one, or null).
    function update(list as Array<Array>?) as Void {
        var c = settings();
        var show = c["show"] as String;
        var id = c["id"] as String;
        var warn = Application.Storage.getValue("warn");
        var p = planFor(show, id, list, Groups.stored(), Groups.extraIds(),
            warn instanceof Dictionary ? warn["devices"] : null, Devices.favourites() != null);
        if (p == null && "device".equals(show) && id.length() > 0 && !Groups.isGroupId(id)) {
            // A device not in the list: keep its plan, or fetch it once per
            // load of the list (see newLoad), not on every save after a
            // change, which would run alongside the change's requests.
            var old = Comp.plan();
            if (ownedBy(old, id)) {
                p = old;
            } else if (list != null && !id.equals(Application.Storage.getValue("compTried"))) {
                try {
                    Application.Storage.setValue("compTried", id);
                } catch (e) {
                    // Storage full: may be fetched again on the next save.
                }
                new CompFetch(id).start();
            }
        }
        if (p == null) {
            try {
                Application.Storage.deleteValue("compPlan");
                Application.Storage.deleteValue("compVals");
                Application.Storage.setValue("compText", "--");
            } catch (e) {
                // Storage full: the old text stays.
            }
            Comp.publish("--");
        } else {
            var oldQ = Comp.queries();
            var vals = valuesFor(p, list, oldQ, Comp.values(oldQ.size()), Warn.onStates());
            try {
                Application.Storage.setValue("compPlan", p as Array<Application.PropertyValueType>);
            } catch (e) {
                // Storage full: the background keeps the old plan.
            }
            Comp.store(p, vals);
        }
        // The plan may now need the background, or no longer need it.
        WarnList.schedule();
    }

    // A new load of the device list (or new settings): a device that isn't
    // in it may be fetched again.
    function newLoad() as Void {
        Application.Storage.deleteValue("compTried");
    }

    // Stores the plan for one fetched device, marked with its id.
    function storeDevice(entry as Array) as Void {
        var p = devicePlan(entry);
        p.add(entry[Devices.ID]);
        var vals = valuesFor(p, [entry] as Array<Array>, [], [], {});
        try {
            Application.Storage.setValue("compPlan", p as Array<Application.PropertyValueType>);
        } catch (e) {
            // Storage full: fetched again next time.
        }
        Comp.store(p, vals);
        WarnList.schedule();
    }
}

// The complication's device when it isn't in the device list (for example
// not starred on a big Homey): GET /api/manager/devices/device/<id> once.
class CompFetch {

    private var _id as String;

    function initialize(id as String) {
        _id = id;
    }

    function start() as Void {
        HomeyApi.getDevice(_id, method(:onResponse));
    }

    function onResponse(code as Number, data) as Void {
        if (!HomeyApi.isSuccess(code)) {
            return;  // "--" stays; tried again when the list next loads
        }
        var entry = Devices.fromDevice(data);
        var c = CompPlan.settings();
        if (entry != null && _id.equals(entry[Devices.ID]) && "device".equals(c["show"]) && _id.equals(c["id"])) {
            CompPlan.storeDevice(entry);
        }
    }
}
