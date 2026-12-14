import Toybox.Graphics;
import Toybox.Lang;
import Toybox.Math;
import Toybox.WatchUi;

// The coloured icon beside each device in the list, drawn with shapes:
//   lights, plugs, switches  a bulb: warm yellow when on, grey outline when off
//   dimmers                  the same bulb, lit up to its brightness
//   blinds                   a window: closed, half down or open
//   sensors                  a door, thermometer or dot with waves: orange on
//                            open, motion or low battery, otherwise light grey
//   thermostats              a thermometer: orange heat, blue cool, grey off,
//                            otherwise the accent colour
// It keeps the device's entry and draws from it each time, so a change to the
// entry shows on the next redraw.
class DeviceIcon extends WatchUi.Drawable {

    private var _entry as Array;

    function initialize(entry as Array) {
        Drawable.initialize({});
        _entry = entry;
    }

    function setEntry(entry as Array) as Void {
        _entry = entry;
    }

    function draw(dc as Graphics.Dc) as Void {
        var w = dc.getWidth();
        var h = dc.getHeight();
        // The icon fits a square a little smaller than the area it's given.
        var s = (w < h ? w : h) * 0.78;
        var cx = w / 2.0;
        var cy = h / 2.0;
        var pen = s >= 36 ? 3 : (s >= 20 ? 2 : 1);
        dc.setPenWidth(pen);
        var kind = _entry[Devices.KIND];
        if (kind == Devices.THERMO) {
            drawThermometer(dc, cx, cy, s, pen, DeviceIcons.thermoColour(_entry, Accent.colour()));
        } else if (kind == Devices.DIMMER) {
            drawBulb(dc, cx, cy, s, pen, _entry[Devices.VALUE] == true, DeviceIcons.bulbLevel(_entry));
        } else if (kind == Devices.TOGGLE && "onoff".equals(_entry[Devices.CAP])) {
            drawBulb(dc, cx, cy, s, pen, _entry[Devices.VALUE] == true, 100);
        } else if (kind == Devices.SENSOR) {
            drawSensor(dc, cx, cy, s, pen);
        } else {
            var look = DeviceIcons.blindLook(_entry);
            drawBlind(dc, cx, cy, s, pen,
                look == DeviceIcons.BLIND_CLOSED ? 100 : (look == DeviceIcons.BLIND_HALF ? 50 : 0));
        }
        dc.setPenWidth(1);
    }

    // level: how much of the glass is lit, 0..100, filled from the bottom.
    private function drawBulb(dc as Graphics.Dc, cx as Float, cy as Float, s as Float, pen as Number, on as Boolean, level as Number) as Void {
        var r = s * 0.30;
        var gy = cy - s * 0.12;            // centre of the glass
        var bw = s * 0.30;                 // base width
        var by = gy + r * 0.80;            // base top, tucked under the glass
        var bh = s * 0.24;
        if (on) {
            dc.setColor(DeviceIcons.BULB_ON, Graphics.COLOR_TRANSPARENT);
            if (level >= 100) {
                dc.fillCircle(cx, gy, r);
            } else {
                dc.drawCircle(cx, gy, r);
                // Fill the glass row by row up to the level.
                var top = gy + r - 2 * r * level / 100.0;
                for (var y = top.toNumber(); y <= gy + r; y++) {
                    var dy = y - gy;
                    var half = r * r - dy * dy;
                    if (half > 0) {
                        half = Math.sqrt(half);
                        dc.fillRectangle(cx - half, y, half * 2, 1);
                    }
                }
            }
            dc.fillRectangle(cx - bw / 2, gy + r * 0.6, bw, by - gy - r * 0.6 + bh * 0.2);
            dc.setColor(Graphics.COLOR_LT_GRAY, Graphics.COLOR_TRANSPARENT);
            dc.fillRectangle(cx - bw / 2, by + bh * 0.2, bw, bh * 0.8);
        } else {
            dc.setColor(DeviceIcons.OFF_GREY, Graphics.COLOR_TRANSPARENT);
            dc.drawCircle(cx, gy, r);
            dc.fillRectangle(cx - bw / 2, by + bh * 0.2, bw, bh * 0.8);
        }
        // Thread lines across the base.
        dc.setColor(Graphics.COLOR_BLACK, Graphics.COLOR_TRANSPARENT);
        dc.setPenWidth(1);
        dc.drawLine(cx - bw / 2, by + bh * 0.6, cx + bw / 2, by + bh * 0.6);
        dc.setPenWidth(pen);
    }

    private function drawBlind(dc as Graphics.Dc, cx as Float, cy as Float, s as Float, pen as Number, closed as Number) as Void {
        var fw = s * 0.80;
        var fh = s * 0.90;
        var fx = cx - fw / 2;
        var fy = cy - fh / 2;
        var drop = (fh - pen) * closed / 100.0;
        if (drop > 0) {
            dc.setColor(DeviceIcons.SLAT_GREY, Graphics.COLOR_TRANSPARENT);
            dc.fillRectangle(fx, fy, fw, drop);
            // Dark gaps between the slats.
            dc.setColor(Graphics.COLOR_BLACK, Graphics.COLOR_TRANSPARENT);
            dc.setPenWidth(1);
            var gap = fh / 6;
            for (var y = fy + gap; y < fy + drop - 1; y += gap) {
                dc.drawLine(fx, y, fx + fw, y);
            }
            dc.setPenWidth(pen);
        }
        dc.setColor(DeviceIcons.BLIND_FRAME, Graphics.COLOR_TRANSPARENT);
        dc.drawRectangle(fx, fy, fw, fh);
    }

    // A door for contacts, a thermometer for temperature, otherwise a dot
    // with waves. Orange on an open door, motion or a low battery.
    private function drawSensor(dc as Graphics.Dc, cx as Float, cy as Float, s as Float, pen as Number) as Void {
        var colour = Devices.sensorAlert(_entry) ? DeviceIcons.ALERT : DeviceIcons.SENSOR_GREY;
        var shape = DeviceIcons.sensorShape(_entry);
        if (shape == DeviceIcons.SHAPE_THERMO) {
            drawThermometer(dc, cx, cy, s, pen, colour);
            return;
        }
        dc.setColor(colour, Graphics.COLOR_TRANSPARENT);
        if (shape == DeviceIcons.SHAPE_DOOR) {
            var fw = s * 0.50;
            var fh = s * 0.84;
            var fx = cx - fw / 2;
            var fy = cy - fh / 2;
            var open = ((_entry[Devices.READINGS] as Array)[Devices.R_CONTACT]) == true;
            if (open) {
                // An empty doorway, the door swung out to the left (its
                // near edge taller).
                fx += s * 0.14;
                var dw = s * 0.30;
                var dy = s * 0.07;
                dc.drawRectangle(fx, fy, fw, fh);
                dc.fillPolygon([[fx, fy], [fx - dw, fy - dy], [fx - dw, fy + fh + dy], [fx, fy + fh]]);
            } else {
                dc.drawRectangle(fx, fy, fw, fh);
                var inset = pen + 1;
                dc.fillRectangle(fx + inset, fy + inset, fw - inset * 2, fh - inset * 2);
                dc.setColor(Graphics.COLOR_BLACK, Graphics.COLOR_TRANSPARENT);
                dc.fillCircle(fx + fw * 0.72, cy, s * 0.05 + 1);
            }
            return;
        }
        dc.fillCircle(cx, cy, s * 0.10);
        var radii = [s * 0.26, s * 0.42];
        for (var i = 0; i < radii.size(); i++) {
            dc.drawArc(cx, cy, radii[i], Graphics.ARC_COUNTER_CLOCKWISE, 320, 40);
            dc.drawArc(cx, cy, radii[i], Graphics.ARC_COUNTER_CLOCKWISE, 140, 220);
        }
    }

    private function drawThermometer(dc as Graphics.Dc, cx as Float, cy as Float, s as Float, pen as Number, colour as Number) as Void {
        var r = s * 0.19;                  // bulb
        var tw = s * 0.22;                 // tube width
        var top = cy - s * 0.46;
        var by = cy + s * 0.46 - r;        // bulb centre
        dc.setColor(colour, Graphics.COLOR_TRANSPARENT);
        dc.drawRoundedRectangle(cx - tw / 2, top, tw, by - top, tw / 2);
        dc.fillCircle(cx, by, r);
        // The column inside the tube.
        var cw = tw - pen * 2 - 2;
        if (cw < 2) {
            cw = 2;
        }
        dc.fillRectangle(cx - cw / 2, cy - s * 0.12, cw, by - (cy - s * 0.12));
    }
}

// The icon's colour and level rules, kept apart so they can be tested.
module DeviceIcons {

    const BULB_ON = 0xFFCC33;
    const OFF_GREY = 0x777777;
    const BLIND_FRAME = 0x55AAFF;
    const SLAT_GREY = 0x999999;
    const HEAT = 0xFF8800;
    const COOL = 0x3399FF;

    const ALERT = 0xFF8800;
    const SENSOR_GREY = 0xBBBBBB;

    // The three blind looks.
    const BLIND_CLOSED = 0;
    const BLIND_HALF = 1;
    const BLIND_OPEN = 2;
    // Within this many percent of an end, a blind counts as at that end.
    const BLIND_EDGE = 15;

    // Sensor shapes.
    const SHAPE_WAVES = 0;
    const SHAPE_DOOR = 1;
    const SHAPE_THERMO = 2;

    // Unknown positions, and an up/down blind that hasn't moved, show half.
    function blindLook(entry as Array) as Number {
        var kind = entry[Devices.KIND];
        var value = entry[Devices.VALUE];
        if (kind == Devices.TOGGLE) {
            return value == true ? BLIND_CLOSED : BLIND_OPEN;
        } else if (kind == Devices.POSITION) {
            if (!Devices.isNumber(value)) {
                return BLIND_HALF;
            }
            var p = Devices.percent(value);
            if (p <= BLIND_EDGE) {
                return BLIND_CLOSED;
            }
            return p >= 100 - BLIND_EDGE ? BLIND_OPEN : BLIND_HALF;
        } else if ("down".equals(value)) {
            return BLIND_CLOSED;
        } else if ("up".equals(value)) {
            return BLIND_OPEN;
        }
        return BLIND_HALF;
    }

    // How much of a dimmer's bulb is lit: its brightness, at least a fifth
    // so a dim light still looks on. Unknown brightness: full.
    function bulbLevel(entry as Array) as Number {
        var dim = entry[Devices.DIM];
        if (!Devices.isNumber(dim)) {
            return 100;
        }
        var p = Devices.percent(dim);
        return p < 20 ? 20 : p;
    }

    function sensorShape(entry as Array) as Number {
        var r = entry[Devices.READINGS] as Array;
        if (r[Devices.R_CONTACT] != null) {
            return SHAPE_DOOR;
        } else if (r[Devices.R_MOTION] == null && r[Devices.R_TEMP] != null) {
            return SHAPE_THERMO;
        }
        return SHAPE_WAVES;
    }

    // Orange for heat, blue for cool, grey when off, otherwise the accent.
    function thermoColour(entry as Array, accent as Number) as Number {
        var c = entry[Devices.CLIMATE];
        if (!(c instanceof Array)) {
            return accent;
        }
        if ((c as Array)[Devices.C_POWER] == false) {
            return OFF_GREY;
        }
        var mode = (c as Array)[Devices.C_MODE];
        var id = (mode instanceof Array && (mode as Array)[Devices.E_VALUE] instanceof String)
            ? (mode as Array)[Devices.E_VALUE] as String : "";
        if ("off".equals(id)) {
            return OFF_GREY;
        } else if (id.find("heat") != null) {
            return HEAT;
        } else if (id.find("cool") != null) {
            return COOL;
        }
        return accent;
    }
}
