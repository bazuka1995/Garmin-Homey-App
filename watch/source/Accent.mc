import Toybox.Application;
import Toybox.Lang;

// The user's app colour, sent by the phone app (Storage "accent", 0xRRGGBB).
// Shapes use it as it is; text uses forText(), which lightens a colour too
// dark to read on the black screen. Used by the glance too, so (:glance).
(:glance)
module Accent {

    // The app's cyan, for when the phone hasn't sent a colour.
    const DEFAULT = 0x00D8F5;

    // Below this brightness (0..255) text is hard to read on black.
    const MIN_TEXT_LUMA = 0x50;
    // A too-dark colour is lightened to this brightness.
    const TEXT_LUMA = 0x80;

    function colour() as Number {
        var value = Application.Storage.getValue("accent");
        return value instanceof Number ? value & 0xFFFFFF : DEFAULT;
    }

    function forText() as Number {
        return readable(colour());
    }

    // Weighted brightness, 0..255 (Rec. 601 weights).
    function luma(rgb as Number) as Number {
        return (((rgb >> 16) & 0xFF) * 299 + ((rgb >> 8) & 0xFF) * 587 + (rgb & 0xFF) * 114) / 1000;
    }

    // The colour itself if it's bright enough for text, otherwise mixed
    // toward white until it is.
    function readable(rgb as Number) as Number {
        rgb = rgb & 0xFFFFFF;
        var l = luma(rgb);
        if (l >= MIN_TEXT_LUMA) {
            return rgb;
        }
        var num = TEXT_LUMA - l;
        var den = 255 - l;
        var out = 0;
        for (var shift = 16; shift >= 0; shift -= 8) {
            var c = (rgb >> shift) & 0xFF;
            c += ((255 - c) * num + den / 2) / den;
            out |= (c > 255 ? 255 : c) << shift;
        }
        return out;
    }
}
