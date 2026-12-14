import Toybox.Application;
import Toybox.Communications;
import Toybox.Complications;
import Toybox.Lang;
import Toybox.System;

// The watch-face complication (id 0 in resources/complications.xml): how
// many watched lights are on, one device's or group's state, a
// temperature, or how many batteries are low, as the phone's "comp"
// setting says.
// The app works out a plan each time devices are saved (see CompPlan):
//   Storage "compPlan" = [tag, [[device id, capability], ...], fixed text]
//   Storage "compVals" = the last value of each capability, in that order
//   Storage "compText" = the text published, e.g. "2", "40%", "21.5°"
// The background reads the capabilities again every 15 minutes (CompCheck)
// and publishes the new text. The app and glance publish the stored text
// too, in case publishing from the background didn't reach the face.
(:background :glance)
module Comp {

    const INDEX = 0;

    function plan() as Array? {
        var p = Application.Storage.getValue("compPlan");
        return p instanceof Array && p.size() >= 2 && p[0] instanceof String && p[1] instanceof Array ? p : null;
    }

    function queries() as Array {
        var p = plan();
        return p != null ? p[1] as Array : [];
    }

    // The stored values, or nulls when they don't match the plan.
    function values(n as Number) as Array {
        var v = Application.Storage.getValue("compVals");
        return v instanceof Array && v.size() == n ? v : new [n];
    }

    // The background is needed for the warning, or to keep the
    // complication fresh, and only once Homey is set up.
    function needsBackground(configured as Boolean, warnOn as Boolean, queryCount as Number) as Boolean {
        return configured && (warnOn || queryCount > 0);
    }

    // The text for a plan's tag and values.
    function format(tag as String, vals as Array) as String {
        if ("lights".equals(tag)) {
            return countTrue(vals).toString();
        } else if ("onoff".equals(tag)) {
            var known = 0;
            for (var i = 0; i < vals.size(); i++) {
                if (vals[i] instanceof Boolean) {
                    known++;
                }
            }
            if (known == 0) {
                return "--";
            }
            // Counted over the members whose state is known.
            var on = countTrue(vals);
            if (on == 0) {
                return "Off";
            }
            return on == known ? "On" : on + "/" + known + " on";
        } else if ("closed".equals(tag)) {
            var v = vals.size() > 0 ? vals[0] : null;
            return v instanceof Boolean ? (v ? "Closed" : "Open") : "--";
        } else if ("pos".equals(tag)) {
            var sum = 0.0;
            var n = 0;
            for (var i = 0; i < vals.size(); i++) {
                if (isNumber(vals[i])) {
                    sum += (vals[i] as Numeric).toFloat();
                    n++;
                }
            }
            return n > 0 ? percent(sum / n) + "%" : "--";
        } else if ("updown".equals(tag)) {
            var state = "";
            for (var i = 0; i < vals.size(); i++) {
                var v = vals[i];
                if (!("up".equals(v) || "down".equals(v)) || (state.length() > 0 && !state.equals(v))) {
                    return "--";
                }
                state = v as String;
            }
            return state.length() == 0 ? "--" : ("up".equals(state) ? "Open" : "Closed");
        } else if ("dim".equals(tag) && vals.size() >= 2) {
            if (vals[0] == false) {
                return "Off";
            }
            if (vals[0] != true) {
                return "--";
            }
            return isNumber(vals[1]) ? percent(vals[1]) + "%" : "On";
        } else if ("temp".equals(tag) || "target".equals(tag)) {
            return temperature(vals.size() > 0 ? vals[0] : null);
        }
        return "--";
    }

    function countTrue(vals as Array) as Number {
        var n = 0;
        for (var i = 0; i < vals.size(); i++) {
            if (vals[i] == true) {
                n++;
            }
        }
        return n;
    }

    function isNumber(v) as Boolean {
        return v instanceof Number || v instanceof Float || v instanceof Double || v instanceof Long;
    }

    function percent(v) as Number {
        var p = ((v as Numeric).toFloat() * 100 + 0.5).toNumber();
        return p < 0 ? 0 : (p > 100 ? 100 : p);
    }

    // "21°" or "21.5°".
    function temperature(v) as String {
        if (!isNumber(v)) {
            return "--";
        }
        var f = (v as Numeric).toFloat();
        if (f == f.toNumber().toFloat()) {
            return f.toNumber() + "°";
        }
        return f.format("%.1f") + "°";
    }

    // A capability's value read as text: true/false, a number, a quoted
    // string, or null. An object like {"value":21.5} gives its value.
    function parseText(data) {
        if (data instanceof Boolean || isNumber(data)) {
            return data;
        }
        if (data instanceof String) {
            data = Warn.valueText(data);
        }
        if (!(data instanceof String) || data.length() > 40) {
            return null;
        }
        var q = data.find("\"");
        if (q != null) {
            var rest = data.substring(q + 1, data.length()) as String;
            var end = rest.find("\"");
            return end != null ? rest.substring(0, end) : null;
        }
        if (data.find("true") != null) {
            return true;
        } else if (data.find("false") != null) {
            return false;
        }
        return data.toFloat();
    }

    // Saves the values, works out the text and publishes it.
    function store(p as Array, vals as Array) as Void {
        var text = "--";
        if ("text".equals(p[0])) {
            text = p.size() > 2 && p[2] instanceof String ? p[2] as String : "--";
        } else {
            text = format(p[0] as String, vals);
        }
        try {
            Application.Storage.setValue("compVals", vals as Array<Application.PropertyValueType>);
            Application.Storage.setValue("compText", text);
        } catch (e) {
            // Storage full: published anyway.
        }
        publish(text);
    }

    function publish(text as String) as Void {
        if (!(Toybox has :Complications) || !(Complications has :updateComplication)) {
            return;
        }
        try {
            Complications.updateComplication(INDEX, {:value => text});
        } catch (e) {
            // Not allowed here, or the face isn't listening: try next time.
        }
    }

    function publishStored() as Void {
        var text = Application.Storage.getValue("compText");
        if (text instanceof String) {
            publish(text);
        }
    }
}

// Background: reads each capability of the plan as text (a few bytes each),
// then stores and publishes the new text. Onoff values already read by the
// warning check this run are reused. Missing devices keep their last value;
// no connection ends the check with what it has. Stops starting requests
// at the deadline (System.getTimer() value). Each value is saved as it
// arrives; the text is worked out and published at the end.
(:background)
class CompCheck {

    private var _plan as Array?;
    private var _q as Array = [];
    private var _vals as Array = [];
    private var _on as Dictionary;
    private var _deadline as Number;
    private var _done as Method;
    private var _next as Number = 0;

    function initialize(on, deadline as Number, done as Method) {
        _on = on instanceof Dictionary ? on : {};
        _deadline = deadline;
        _done = done;
    }

    function start() as Void {
        var p = Comp.plan();
        _plan = p;
        if (p == null || "text".equals(p[0])) {
            _done.invoke();
            return;
        }
        _q = p[1] as Array;
        _vals = Comp.values(_q.size());
        nextQuery();
    }

    private function nextQuery() as Void {
        while (_next < _q.size()) {
            var q = _q[_next];
            if (q instanceof Array && q.size() >= 2 && q[0] instanceof String && q[1] instanceof String) {
                if ("onoff".equals(q[1]) && _on[q[0]] instanceof Boolean) {
                    _vals[_next] = _on[q[0]];
                } else if (System.getTimer() < _deadline) {
                    var request = new HomeyRequest("/api/manager/devices/device/" + q[0] + "/capability/" + q[1],
                        Communications.HTTP_REQUEST_METHOD_GET, null, method(:onValue));
                    request.asText = true;
                    request.start();
                    return;
                }
            }
            _next++;
        }
        finish();
    }

    function onValue(code as Number, data) as Void {
        if (code >= 200 && code < 300) {
            var v = Comp.parseText(data);
            if (v != null) {
                _vals[_next] = v;
                // Kept at once, in case the run is stopped before the end.
                try {
                    Application.Storage.setValue("compVals", _vals as Array<Application.PropertyValueType>);
                } catch (e) {
                    // Storage full: stored at the end instead.
                }
            }
        } else if (code != 404 && !Net.isTooLarge(code)) {
            finish();
            return;
        }
        _next++;
        nextQuery();
    }

    private function finish() as Void {
        var p = _plan;
        if (p != null) {
            Comp.store(p, _vals);
        }
        _done.invoke();
    }
}
