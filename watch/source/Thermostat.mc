import Toybox.Graphics;
import Toybox.Lang;
import Toybox.Math;
import Toybox.System;
import Toybox.Timer;
import Toybox.WatchUi;

// Thermostat / air conditioner: a menu with
//   Power        on/off toggle, if the device has onoff
//   Temperature  opens the temperature screen
//   Mode         heat, cool... (the device's own options)
//   Fan          low, medium, high... (the device's own options)
module ThermostatMenu {

    // The open thermostat menu, so a fresh read (see Sync) can update it.
    var open as ThermostatDelegate? = null;

    // A read of device id came in: update its open menu.
    function refreshOpen(id as String) as Void {
        var d = open;
        if (d != null && d.isFor(id)) {
            d.refresh();
        }
    }

    function show(list as Array<Array>, entry as Array, deviceItem as WatchUi.MenuItem) as Void {
        var c = entry[Devices.CLIMATE] as Array;
        var menu = new WatchUi.Menu2({:title => entry[Devices.NAME] as String});
        DeviceMenu.applyTheme(menu);
        if (c[Devices.C_POWER] != null) {
            menu.addItem(new WatchUi.ToggleMenuItem("Power", {:enabled => "On", :disabled => "Off"}, :power, c[Devices.C_POWER] == true, null));
        }
        menu.addItem(new WatchUi.MenuItem("Temperature", tempLabel(c, entry), :temp, null));
        if (c[Devices.C_MODE] != null) {
            menu.addItem(new WatchUi.MenuItem("Mode", Devices.enumTitle(c[Devices.C_MODE]), :mode, null));
        }
        if (c[Devices.C_FAN] != null) {
            menu.addItem(new WatchUi.MenuItem("Fan", Devices.enumTitle(c[Devices.C_FAN]), :fan, null));
        }
        var delegate = new ThermostatDelegate(list, entry, deviceItem, menu);
        open = delegate;
        WatchUi.pushView(menu, delegate, WatchUi.SLIDE_LEFT);
    }

    // "22° (now 24.5°)"
    function tempLabel(c as Array, entry as Array) as String {
        var text = Devices.temperature(entry[Devices.VALUE], c[Devices.C_STEP]);
        if (Devices.isNumber(c[Devices.C_MEASURED])) {
            text += " (now " + Devices.temperature(c[Devices.C_MEASURED], 0.1) + ")";
        }
        return text;
    }
}

class ThermostatDelegate extends WatchUi.Menu2InputDelegate {

    private var _list as Array<Array>;
    private var _entry as Array;
    private var _deviceItem as WatchUi.MenuItem;
    private var _menu as WatchUi.Menu2;

    function initialize(list as Array<Array>, entry as Array, deviceItem as WatchUi.MenuItem, menu as WatchUi.Menu2) {
        Menu2InputDelegate.initialize();
        _list = list;
        _entry = entry;
        _deviceItem = deviceItem;
        _menu = menu;
    }

    function onSelect(item as WatchUi.MenuItem) as Void {
        var id = item.getId();
        var c = _entry[Devices.CLIMATE] as Array;
        if (id == :power) {
            // The menu has already flipped the toggle; send its new state.
            var on = (item as WatchUi.ToggleMenuItem).isEnabled();
            new ClimateAction(_list, _entry, "onoff", on, method(:onChanged)).start();
        } else if (id == :temp) {
            var view = new TempView(_list, _entry, method(:onChanged));
            WatchUi.pushView(view, new TempDelegate(view), WatchUi.SLIDE_LEFT);
        } else if (id == :mode || id == :fan) {
            var e = c[id == :mode ? Devices.C_MODE : Devices.C_FAN] as Array;
            var options = e[Devices.E_OPTIONS] as Array;
            var menu = new WatchUi.Menu2({:title => id == :mode ? "Mode" : "Fan"});
            DeviceMenu.applyTheme(menu);
            for (var i = 0; i < options.size(); i++) {
                var option = options[i] as Array;
                var current = option[0].equals(e[Devices.E_VALUE]);
                menu.addItem(new WatchUi.MenuItem(option[1] as String, current ? "Current" : null, option[0], null));
            }
            WatchUi.pushView(menu, new ChoiceDelegate(_list, _entry, e[Devices.E_CAP] as String, method(:onChanged)), WatchUi.SLIDE_LEFT);
        }
    }

    function isFor(id as String) as Boolean {
        return id.equals(_entry[Devices.ID]);
    }

    function onBack() as Void {
        if (ThermostatMenu.open == self) {
            ThermostatMenu.open = null;
        }
        Menu2InputDelegate.onBack();
        DeviceMenu.backOnTop();
    }

    // After any change (or a failed one): refresh this menu and the device row.
    function onChanged(ok as Boolean, code as Number) as Void {
        refresh();
        DeviceMenu.refreshRow(_deviceItem, _entry);
        Buzz.result(ok);
        if (!ok) {
            Ui.toast(HomeyApi.errorText(code));
        }
    }

    // The menu's lines from the entry as it is now.
    function refresh() as Void {
        var c = _entry[Devices.CLIMATE] as Array;
        var i = _menu.findItemById(:power);
        if (i >= 0) {
            (_menu.getItem(i) as WatchUi.ToggleMenuItem).setEnabled(c[Devices.C_POWER] == true);
        }
        i = _menu.findItemById(:temp);
        if (i >= 0) {
            _menu.getItem(i).setSubLabel(ThermostatMenu.tempLabel(c, _entry));
        }
        i = _menu.findItemById(:mode);
        if (i >= 0) {
            _menu.getItem(i).setSubLabel(Devices.enumTitle(c[Devices.C_MODE]));
        }
        i = _menu.findItemById(:fan);
        if (i >= 0) {
            _menu.getItem(i).setSubLabel(Devices.enumTitle(c[Devices.C_FAN]));
        }
        WatchUi.requestUpdate();
    }
}

// Picks one mode or fan option, then goes back to the thermostat menu.
class ChoiceDelegate extends WatchUi.Menu2InputDelegate {

    private var _list as Array<Array>;
    private var _entry as Array;
    private var _cap as String;
    private var _listener as Method;

    function initialize(list as Array<Array>, entry as Array, cap as String, listener as Method) {
        Menu2InputDelegate.initialize();
        _list = list;
        _entry = entry;
        _cap = cap;
        _listener = listener;
    }

    function onSelect(item as WatchUi.MenuItem) as Void {
        new ClimateAction(_list, _entry, _cap, item.getId(), _listener).start();
        WatchUi.popView(WatchUi.SLIDE_RIGHT);
    }
}

// Sends one thermostat change; when Homey accepts it, updates the entry and
// the cache. The listener hears the result either way.
class ClimateAction {

    private var _entry as Array;
    private var _cap as String;
    private var _value;
    private var _listener as Method;

    function initialize(list as Array<Array>, entry as Array, cap as String, value, listener as Method) {
        _entry = entry;
        _cap = cap;
        _value = value;
        _listener = listener;
    }

    function start() as Void {
        Sync.get().begin(_entry[Devices.ID] as String);
        HomeyApi.setCapability(_entry[Devices.ID] as String, _cap, _value, method(:onResponse));
    }

    // Accepted: the thermostat is read again in a moment (see Sync), so the
    // mode, fan and power it changed along with this show too.
    function onResponse(code, data) as Void {
        var ok = HomeyApi.isWriteOk(code);
        Sync.get().end(_entry[Devices.ID] as String, ok);
        if (ok) {
            Sync.get().readTwice(_entry[Devices.ID] as String);
            var c = _entry[Devices.CLIMATE] as Array;
            if ("target_temperature".equals(_cap)) {
                _entry[Devices.VALUE] = _value;
            } else if ("onoff".equals(_cap)) {
                c[Devices.C_POWER] = _value;
            } else {
                var keys = [Devices.C_MODE, Devices.C_FAN];
                for (var i = 0; i < keys.size(); i++) {
                    var e = c[keys[i]];
                    if (e instanceof Array && _cap.equals(e[Devices.E_CAP])) {
                        e[Devices.E_VALUE] = _value;
                    }
                }
            }
            Devices.saveCurrent();
        }
        _listener.invoke(ok, code);
    }
}

// Temperature screen: the target in big numbers, the room temperature below.
//   UP / tap top half / drag up       -> warmer, one step
//   DOWN / tap bottom half / drag down -> cooler, one step
//   START                             -> send now
//   BACK / swipe right                -> back
// Sent a second after the last change, like the blind screen.
class TempView extends WatchUi.View {

    private var _list as Array<Array>;
    private var _entry as Array;
    private var _listener as Method;
    private var _target as Float;
    private var _pending as Boolean = false;
    private var _status as String = "Drag or UP / DOWN";
    private var _timer as Timer.Timer;
    private var _dragStartTarget as Float = 0.0;

    function initialize(list as Array<Array>, entry as Array, listener as Method) {
        View.initialize();
        _list = list;
        _entry = entry;
        _listener = listener;
        var c = entry[Devices.CLIMATE] as Array;
        var start = entry[Devices.VALUE];
        if (!Devices.isNumber(start)) {
            start = Devices.isNumber(c[Devices.C_MEASURED]) ? c[Devices.C_MEASURED] : (c[Devices.C_MIN] + c[Devices.C_MAX]) / 2;
        }
        _target = start.toFloat();
        _timer = new Timer.Timer();
    }

    private function climate() as Array {
        return _entry[Devices.CLIMATE] as Array;
    }

    // Sets the target, rounded to the thermostat's step and kept in range.
    function setTarget(value as Float) as Void {
        var c = climate();
        var step = c[Devices.C_STEP].toFloat();
        value = Math.round(value / step) * step;
        if (value > c[Devices.C_MAX]) {
            value = c[Devices.C_MAX].toFloat();
        } else if (value < c[Devices.C_MIN]) {
            value = c[Devices.C_MIN].toFloat();
        }
        if (value != _target) {
            _target = value;
            _pending = true;
            _status = "";
            WatchUi.requestUpdate();
        }
    }

    function step(steps as Number) as Void {
        setTarget(_target + steps * climate()[Devices.C_STEP].toFloat());
        restartTimer();
    }

    function startDrag() as Void {
        _dragStartTarget = _target;
        _timer.stop();
    }

    // up = pixels moved up since the drag began; 20 pixels is one step.
    function dragBy(up as Number) as Void {
        var steps = up / 20;
        setTarget(_dragStartTarget + steps * climate()[Devices.C_STEP].toFloat());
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
        new ClimateAction(_list, _entry, "target_temperature", _target, method(:onSent)).start();
        WatchUi.requestUpdate();
    }

    function onSent(ok as Boolean, code as Number) as Void {
        _status = ok ? "Done" : HomeyApi.errorText(code);
        _listener.invoke(ok, code);
        WatchUi.requestUpdate();
    }

    // Leaving the screen sends a change that is still waiting.
    function onHide() as Void {
        send();
    }

    function onUpdate(dc as Graphics.Dc) as Void {
        var w = dc.getWidth();
        var h = dc.getHeight();
        var c = climate();
        dc.setColor(Graphics.COLOR_BLACK, Graphics.COLOR_BLACK);
        dc.clear();

        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        Ui.drawName(dc, h * 0.12, _entry[Devices.NAME] as String);

        // Ring in the same colour as the list icon (heat, cool, off, accent).
        var mode = c[Devices.C_MODE];
        dc.setColor(DeviceIcons.thermoColour(_entry, Accent.colour()), Graphics.COLOR_TRANSPARENT);
        dc.setPenWidth(6);
        dc.drawCircle(w / 2, h / 2, w * 0.40);
        dc.setPenWidth(1);

        // The number font has digits only, so the ° goes in a normal font.
        var number = Devices.temperature(_target, c[Devices.C_STEP]);
        if (number.find("°") != null) {
            number = number.substring(0, number.length() - 1);
        }
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        dc.drawText(w / 2, h * 0.46, Graphics.FONT_NUMBER_HOT, number,
            Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
        var half = dc.getTextWidthInPixels(number, Graphics.FONT_NUMBER_HOT) / 2;
        dc.drawText(w / 2 + half + 2, h * 0.46 - dc.getFontHeight(Graphics.FONT_NUMBER_HOT) / 3,
            Graphics.FONT_MEDIUM, "°", Graphics.TEXT_JUSTIFY_LEFT | Graphics.TEXT_JUSTIFY_VCENTER);

        dc.setColor(Graphics.COLOR_LT_GRAY, Graphics.COLOR_TRANSPARENT);
        var below = Devices.isNumber(c[Devices.C_MEASURED]) ? "Now " + Devices.temperature(c[Devices.C_MEASURED], 0.1) : "";
        var title = Devices.enumTitle(mode);
        if (title != null) {
            below = below.length() > 0 ? below + " · " + title : title;
        }
        dc.drawText(w / 2, h * 0.64, Graphics.FONT_XTINY, below, Graphics.TEXT_JUSTIFY_CENTER);
        dc.drawText(w / 2, h * 0.76, Graphics.FONT_XTINY, _status, Graphics.TEXT_JUSTIFY_CENTER);
    }
}

class TempDelegate extends WatchUi.InputDelegate {

    private var _view as TempView;
    private var _drag as DragGesture = new DragGesture();

    function initialize(view as TempView) {
        InputDelegate.initialize();
        _view = view;
    }

    function onKey(evt as WatchUi.KeyEvent) as Boolean {
        var key = evt.getKey();
        if (key == WatchUi.KEY_UP) {
            _view.step(1);
        } else if (key == WatchUi.KEY_DOWN) {
            _view.step(-1);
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

    function onTap(evt as WatchUi.ClickEvent) as Boolean {
        if (!_drag.tapAllowed()) {
            return true;
        }
        var y = evt.getCoordinates()[1];
        _view.step(y < System.getDeviceSettings().screenHeight / 2 ? 1 : -1);
        return true;
    }
}
