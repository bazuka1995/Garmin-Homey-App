import Toybox.Graphics;
import Toybox.Lang;
import Toybox.System;

// How the watch can reach Homey right now: phone, Wi-Fi or neither.
// The watch turns Wi-Fi on only when it needs it, so "No phone" means
// controls may still work over Wi-Fi, just more slowly.
// Used by the glance too, so it stays small and (:glance).
(:glance)
module Link {

    const PHONE = 0;
    const WIFI = 1;
    const NONE = 2;

    function state() as Number {
        var settings = System.getDeviceSettings();
        if (settings.phoneConnected) {
            return PHONE;
        }
        var info = settings has :connectionInfo ? settings.connectionInfo : null;
        if (info != null) {
            var wifi = info[:wifi];
            if (wifi != null && wifi.state == System.CONNECTION_STATE_CONNECTED) {
                return WIFI;
            }
        }
        return NONE;
    }

    function label() as String {
        var s = state();
        return s == PHONE ? "Phone" : (s == WIFI ? "Wi-Fi" : "No phone");
    }

    // Draws the connection icon in a square of side `size`, top-left at x, y:
    //   phone     white phone
    //   Wi-Fi     blue Wi-Fi waves
    //   no phone  grey phone with a red line through it
    // Drawn with shapes, not a bitmap, so the glance needs no extra memory.
    function drawIcon(dc as Graphics.Dc, x as Number, y as Number, size as Number) as Void {
        var s = state();
        var pen = size >= 20 ? 2 : 1;
        dc.setPenWidth(pen);
        if (s == WIFI) {
            dc.setColor(0x55AAFF, Graphics.COLOR_TRANSPARENT);
            var cx = x + size / 2;
            var cy = y + size * 0.85;
            dc.fillCircle(cx, cy, pen + 1);
            dc.drawArc(cx, cy, size * 0.42, Graphics.ARC_COUNTER_CLOCKWISE, 45, 135);
            dc.drawArc(cx, cy, size * 0.75, Graphics.ARC_COUNTER_CLOCKWISE, 45, 135);
        } else {
            var w = size * 0.55;
            var px = x + (size - w) / 2;
            dc.setColor(s == PHONE ? Graphics.COLOR_WHITE : Graphics.COLOR_DK_GRAY, Graphics.COLOR_TRANSPARENT);
            dc.drawRoundedRectangle(px, y, w, size, size * 0.12);
            dc.drawLine(px + w * 0.35, y + size * 0.82, px + w * 0.65, y + size * 0.82);
            if (s == NONE) {
                dc.setColor(Graphics.COLOR_RED, Graphics.COLOR_TRANSPARENT);
                dc.drawLine(x + size * 0.1, y + size * 0.9, x + size * 0.9, y + size * 0.1);
            }
        }
        dc.setPenWidth(1);
    }
}
