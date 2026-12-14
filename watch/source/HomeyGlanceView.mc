import Toybox.Application;
import Toybox.Graphics;
import Toybox.Lang;
import Toybox.WatchUi;

// The glance only reads the lines the full app saved last time it loaded
// devices (see Devices.saveGlance), plus how the watch is connected.
// Glances get very little memory and can't take button presses, so tapping
// it opens the full app.
(:glance)
class HomeyGlanceView extends WatchUi.GlanceView {

    function initialize() {
        GlanceView.initialize();
    }

    function onUpdate(dc as Graphics.Dc) as Void {
        // An empty list is fine (the user chose no lines): then only the title.
        // "Open to connect" is only for when nothing was ever saved.
        var lines = Application.Storage.getValue("glanceLines");
        if (!(lines instanceof Array)) {
            var summary = Application.Storage.getValue("summary");
            lines = summary instanceof String ? [summary] : ["Open to connect"];
        }
        var n = (lines as Array).size();
        // Lights left on (see Warn): an extra line, in place of the bottom
        // one when there are already two.
        var warn = Application.Storage.getValue("warnLine");
        if (!(warn instanceof String)) {
            warn = null;
        } else if (n >= 2) {
            n = 1;
        }
        var rows = warn != null ? n + 1 : n;

        var titleFont = Graphics.FONT_XTINY;
        var titleHeight = dc.getFontHeight(titleFont);
        var bodyFont = Graphics.FONT_TINY;
        if (titleHeight + rows * dc.getFontHeight(bodyFont) > dc.getHeight()) {
            bodyFont = Graphics.FONT_XTINY;
        }
        var bodyHeight = dc.getFontHeight(bodyFont);
        var y = (dc.getHeight() - titleHeight - rows * bodyHeight) / 2;
        var width = dc.getWidth();

        dc.setColor(Accent.forText(), Graphics.COLOR_TRANSPARENT);
        dc.drawText(0, y, titleFont, "HOMEY", Graphics.TEXT_JUSTIFY_LEFT);
        // The connection icon after the title, a little smaller than the text.
        var icon = (titleHeight * 0.7).toNumber();
        Link.drawIcon(dc, dc.getTextWidthInPixels("HOMEY", titleFont) + icon / 2, y + (titleHeight - icon) / 2, icon);
        y += titleHeight;
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        for (var i = 0; i < n; i++) {
            var line = (lines as Array)[i];
            if (line instanceof String) {
                dc.drawText(0, y, bodyFont, fit(dc, line, bodyFont, width), Graphics.TEXT_JUSTIFY_LEFT);
            }
            y += bodyHeight;
        }
        if (warn != null) {
            // A small orange triangle, then the text in the accent colour.
            var s = bodyHeight * 0.6;
            var top = y + (bodyHeight - s) / 2;
            dc.setColor(0xFF8800, Graphics.COLOR_TRANSPARENT);
            dc.fillPolygon([[s / 2, top], [s, top + s], [0, top + s]]);
            var x = (s * 1.4).toNumber();
            dc.setColor(Accent.forText(), Graphics.COLOR_TRANSPARENT);
            dc.drawText(x, y, bodyFont, fit(dc, warn as String, bodyFont, width - x), Graphics.TEXT_JUSTIFY_LEFT);
        }
    }

    // Shortens text to fit the width, ending it with "…".
    private function fit(dc as Graphics.Dc, text as String, font as Graphics.FontType, width as Number) as String {
        var w = dc.getTextWidthInPixels(text, font);
        if (w <= width) {
            return text;
        }
        // Start from a guess in proportion to the width, then step down.
        var len = text.length() * width / w;
        while (len > 0) {
            var cut = text.substring(0, len) + "…";
            if (dc.getTextWidthInPixels(cut, font) <= width) {
                return cut;
            }
            len--;
        }
        return "…";
    }
}
