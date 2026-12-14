import Toybox.Application;
import Toybox.Attention;
import Toybox.Lang;

// A short buzz after Homey answers a change: one pulse when it worked, two
// when it didn't. Off when the phone sent "buzz" false. App only: never in
// the background or the glance.
module Buzz {

    const PULSE = 80;   // ms on
    const GAP = 120;    // ms off between the two pulses

    function enabled() as Boolean {
        return Application.Storage.getValue("buzz") != false;
    }

    function ok() as Void {
        result(true);
    }

    function fail() as Void {
        result(false);
    }

    function result(ok as Boolean) as Void {
        if (!enabled() || !(Attention has :vibrate)) {
            return;
        }
        var times = pattern(ok);
        var profiles = [] as Array<Attention.VibeProfile>;
        for (var i = 0; i < times.size(); i++) {
            // Even places are on, odd places are the gaps.
            profiles.add(new Attention.VibeProfile(i % 2 == 0 ? 50 : 0, times[i]));
        }
        try {
            Attention.vibrate(profiles);
        } catch (e) {
            // Vibration turned off or busy: no buzz.
        }
    }

    // On / off times in ms: [on] for success, [on, off, on] for failure.
    function pattern(ok as Boolean) as Array<Number> {
        return ok ? [PULSE] : [PULSE, GAP, PULSE];
    }

    // A group's buzz once every member has answered: true (all worked),
    // false (any failed) or null (nothing was sent, so no buzz).
    function forGroup(answered as Number, failed as Number) as Boolean? {
        if (answered <= 0) {
            return null;
        }
        return failed == 0;
    }
}
