import Toybox.Graphics;
import Toybox.Lang;
import Toybox.System;
import Toybox.Timer;
import Toybox.WatchUi;

// Brightness rules, kept apart so they can be tested.
module Dimmer {

    // Lowest brightness the screen sets; off is a tap, not 0%.
    const MIN = 5;

    // Rounds to 5% and keeps it in MIN..100.
    function clampLevel(p as Number) as Number {
        p = ((p + 2) / 5) * 5;
        if (p > 100) {
            return 100;
        }
        return p < MIN ? MIN : p;
    }

    // UP / DOWN: to the next multiple of 10, so 43% goes to 50% or 40%.
    function stepLevel(p as Number, up as Boolean) as Number {
        var next = stepPosition(p, up);
        return next < MIN ? MIN : next;
    }

    // The same step kept in 0..100, for blinds: 45% goes to 50% or 40%.
    function stepPosition(p as Number, up as Boolean) as Number {
        var next = up ? (p / 10 + 1) * 10 : ((p + 9) / 10 - 1) * 10;
        if (next > 100) {
            return 100;
        }
        return next < 0 ? 0 : next;
    }
}

// Brightness screen for a dimmable light: the brightness in big numbers
// inside a ring that fills with it.
//   drag up / down       -> brighter / dimmer, 5% steps
//   UP / DOWN            -> 10% brighter / dimmer
//   tap the middle       -> on / off
//   START                -> send now
//   BACK / swipe right   -> back
// Brightness is sent a second after the last change, like the blind screen.
// Setting it while the light is off turns the light on too.
class DimmerView extends WatchUi.View {

    private var _list as Array<Array>;
    private var _entry as Array;
    private var _item as WatchUi.MenuItem;
    private var _group as Array?;  // a group: drives all its members
    private var _target as Number;
    private var _pending as Boolean = false;
    private var _status as String = "Drag or UP / DOWN";
    private var _timer as Timer.Timer;
    private var _dragRange as Float = 200.0;
    private var _dragStartTarget as Number = 0;

    // For a group, entry is the group as one device (Groups.asEntry).
    function initialize(list as Array<Array>, entry as Array, item as WatchUi.MenuItem, group as Array?) {
        View.initialize();
        _list = list;
        _entry = entry;
        _item = item;
        _group = group;
        _target = savedLevel();
        _timer = new Timer.Timer();
    }

    // The device, or the group worked out again from its members.
    private function current() as Array {
        var group = _group;
        if (group != null) {
            _entry = Groups.asEntry(group, Groups.members(group, _list));
        }
        return _entry;
    }

    private function savedLevel() as Number {
        var dim = current()[Devices.DIM];
        return Devices.isNumber(dim) ? Dimmer.clampLevel(Devices.percent(dim)) : 100;
    }

    private function setTarget(p as Number) as Void {
        if (p != _target) {
            _target = p;
            _pending = true;
            _status = "";
            WatchUi.requestUpdate();
        }
    }

    function step(up as Boolean) as Void {
        setTarget(Dimmer.stepLevel(_target, up));
        restartTimer();
    }

    function startDrag() as Void {
        _dragStartTarget = _target;
        _timer.stop();
    }

    // up = pixels moved up since the drag began; half the screen is 100%.
    function dragBy(up as Number) as Void {
        setTarget(Dimmer.clampLevel(_dragStartTarget + (up * 100 / _dragRange).toNumber()));
    }

    function restartTimer() as Void {
        if (_pending) {
            _timer.stop();
            _timer.start(method(:onTimer), 1000, false);
        }
    }

    function onTimer() as Void {
        send();
    }

    function send() as Void {
        _timer.stop();
        if (!_pending) {
            return;
        }
        _pending = false;
        _status = "Sending...";
        var group = _group;
        if (group != null) {
            var send = new GroupSend(_list, method(:onSent));
            var members = Groups.members(group, _list);
            for (var i = 0; i < members.size(); i++) {
                send.dim(members[i], _target / 100.0);
            }
            if (send.count() == 0) {
                _status = "Not loaded";
            }
            send.go();
        } else {
            new DimAction(_list, _entry, _item, _target / 100.0, method(:onSent)).start();
        }
        WatchUi.requestUpdate();
    }

    function onSent(ok as Boolean, code as Number) as Void {
        Buzz.result(ok);
        if (ok) {
            _status = "Done";
        } else {
            _status = HomeyApi.errorText(code);
            if (!_pending) {
                _target = savedLevel();
            }
        }
        WatchUi.requestUpdate();
    }

    // On / off, shown at once and put back if Homey refuses.
    // Turning off drops a waiting brightness, or sending it would turn the
    // light back on. A touch stops the timer (see startDrag), so restart it.
    // A group: any member on -> all off, else all on; members still waiting
    // for an answer are left alone.
    function toggle() as Void {
        var group = _group;
        if (group == null && Devices.isPending(_entry[Devices.ID])) {
            restartTimer();
            return;
        }
        var turnOn = current()[Devices.VALUE] != true;
        if (!turnOn) {
            _timer.stop();
            _pending = false;
            _target = savedLevel();
        }
        _status = "Sending...";
        if (group != null) {
            var send = new GroupSend(_list, method(:onSent));
            var members = Groups.members(group, _list);
            for (var i = 0; i < members.size(); i++) {
                if (!Devices.isPending(members[i][Devices.ID])) {
                    send.set(members[i], turnOn, true);
                }
            }
            if (send.count() == 0) {
                _status = "";
            }
            send.go();
        } else {
            new CapabilityAction(_list, _entry, _item, turnOn, method(:onSent)).startShown();
        }
        restartTimer();
        WatchUi.requestUpdate();
    }

    // Leaving the screen sends a change that is still waiting.
    function onHide() as Void {
        send();
    }

    function onUpdate(dc as Graphics.Dc) as Void {
        var w = dc.getWidth();
        var h = dc.getHeight();
        var cx = w / 2;
        var cy = h / 2;
        var on = current()[Devices.VALUE] == true;
        _dragRange = h * 0.5;
        dc.setColor(Graphics.COLOR_BLACK, Graphics.COLOR_BLACK);
        dc.clear();

        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        Ui.drawName(dc, h * 0.12, _entry[Devices.NAME] as String);

        // Ring: dark track, filled clockwise from the top up to the level.
        var r = w * 0.40;
        dc.setPenWidth(6);
        dc.setColor(Graphics.COLOR_DK_GRAY, Graphics.COLOR_TRANSPARENT);
        dc.drawCircle(cx, cy, r);
        dc.setColor(on ? Accent.colour() : DeviceIcons.OFF_GREY, Graphics.COLOR_TRANSPARENT);
        if (_target >= 100) {
            dc.drawCircle(cx, cy, r);
        } else {
            var end = 90 - _target * 360 / 100;
            dc.drawArc(cx, cy, r, Graphics.ARC_CLOCKWISE, 90, end < 0 ? end + 360 : end);
        }
        dc.setPenWidth(1);

        // The number font has digits only, so the % goes in a normal font.
        var number = _target.toString();
        dc.setColor(on ? Graphics.COLOR_WHITE : Graphics.COLOR_LT_GRAY, Graphics.COLOR_TRANSPARENT);
        dc.drawText(cx, h * 0.46, Graphics.FONT_NUMBER_HOT, number,
            Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
        var half = dc.getTextWidthInPixels(number, Graphics.FONT_NUMBER_HOT) / 2;
        dc.drawText(cx + half + 2, h * 0.46 - dc.getFontHeight(Graphics.FONT_NUMBER_HOT) / 4,
            Graphics.FONT_SMALL, "%", Graphics.TEXT_JUSTIFY_LEFT | Graphics.TEXT_JUSTIFY_VCENTER);

        dc.setColor(on ? Accent.forText() : Graphics.COLOR_LT_GRAY, Graphics.COLOR_TRANSPARENT);
        dc.drawText(cx, h * 0.62, Graphics.FONT_XTINY, on ? "On" : "Off", Graphics.TEXT_JUSTIFY_CENTER);
        dc.setColor(Graphics.COLOR_LT_GRAY, Graphics.COLOR_TRANSPARENT);
        dc.drawText(cx, h * 0.74, Graphics.FONT_XTINY, _status, Graphics.TEXT_JUSTIFY_CENTER);
    }
}

class DimmerDelegate extends WatchUi.InputDelegate {

    private var _view as DimmerView;
    private var _drag as DragGesture = new DragGesture();

    function initialize(view as DimmerView) {
        InputDelegate.initialize();
        _view = view;
    }

    function onKey(evt as WatchUi.KeyEvent) as Boolean {
        var key = evt.getKey();
        if (key == WatchUi.KEY_UP) {
            _view.step(true);
        } else if (key == WatchUi.KEY_DOWN) {
            _view.step(false);
        } else if (key == WatchUi.KEY_ENTER) {
            _view.send();
        } else if (key == WatchUi.KEY_ESC) {
            WatchUi.popView(WatchUi.SLIDE_RIGHT);
        } else {
            return false;
        }
        return true;
    }

    // Up and down are handled by dragging, so a swipe only means "back".
    function onSwipe(evt as WatchUi.SwipeEvent) as Boolean {
        if (evt.getDirection() == WatchUi.SWIPE_RIGHT) {
            WatchUi.popView(WatchUi.SLIDE_RIGHT);
            return true;
        }
        return false;
    }

    function onDrag(evt as WatchUi.DragEvent) as Boolean {
        var xy = evt.getCoordinates();
        var type = evt.getType();
        if (type == WatchUi.DRAG_TYPE_START) {
            _drag.start(xy[0], xy[1]);
            _view.startDrag();
            return true;
        }
        var up = _drag.move(xy[0], xy[1]);
        if (up != null) {
            _view.dragBy(up);
        }
        // Any end of a touch restarts the timer (startDrag stopped it), even
        // a tap or a sideways swipe: a waiting change must still be sent.
        if (type != WatchUi.DRAG_TYPE_CONTINUE) {
            _drag.end();
            _view.restartTimer();
        }
        return true;
    }

    // The middle toggles on / off; above or below it steps 10%.
    function onTap(evt as WatchUi.ClickEvent) as Boolean {
        if (!_drag.tapAllowed()) {
            return true;
        }
        var xy = evt.getCoordinates();
        var settings = System.getDeviceSettings();
        var dx = xy[0] - settings.screenWidth / 2;
        var dy = xy[1] - settings.screenHeight / 2;
        var r = settings.screenWidth * 0.28;
        if (dx * dx + dy * dy <= r * r) {
            _view.toggle();
        } else {
            _view.step(dy < 0);
        }
        return true;
    }
}

// Sends a brightness. When Homey accepts it, stores it and, if the light
// was off, also turns it on (drivers should do that themselves, but the
// Web API doesn't promise it; sending onoff when already on is skipped).
class DimAction {

    private var _list as Array<Array>;
    private var _entry as Array;
    private var _item as WatchUi.MenuItem?;
    private var _value as Float;
    private var _listener as Method;

    function initialize(list as Array<Array>, entry as Array, item as WatchUi.MenuItem?, value as Float, listener as Method) {
        _list = list;
        _entry = entry;
        _item = item;
        _value = value;
        _listener = listener;
    }

    function start() as Void {
        Sync.get().begin(_entry[Devices.ID] as String);
        HomeyApi.setCapability(_entry[Devices.ID] as String, "dim", _value, method(:onResponse));
    }

    function onResponse(code, data) as Void {
        var ok = HomeyApi.isWriteOk(code);
        Sync.get().end(_entry[Devices.ID] as String, ok);
        if (ok) {
            _entry[Devices.DIM] = _value;
            if (_value > 0 && _entry[Devices.VALUE] != true && !Devices.isPending(_entry[Devices.ID])) {
                var on = new CapabilityAction(_list, _entry, _item, true, null);
                on.quiet = true;  // the brightness change buzzes
                on.startShown();
            }
            Devices.saveCurrent();
        }
        DeviceMenu.refreshRow(_item, _entry);
        _listener.invoke(ok, code);
    }
}
