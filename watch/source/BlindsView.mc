import Toybox.Graphics;
import Toybox.Lang;
import Toybox.System;
import Toybox.Timer;
import Toybox.WatchUi;

// Blind position screen: a window with the blind drawn at the chosen height.
//   drag up / down                -> the blind follows the finger (5% steps)
//   UP / tap top half             -> 10% more open
//   DOWN / tap bottom half        -> 10% more closed
//   START                         -> send now
//   BACK / swipe right            -> back to the list
// The position is sent a second after the last press or the end of a drag,
// so stepping from 0% to 60% sends one command, not six. The buttons matter
// too: the watch turns touch off during activities.
class BlindsView extends WatchUi.View {

    private var _list as Array<Array>;
    private var _entry as Array;
    private var _item as WatchUi.MenuItem;
    private var _group as Array?;  // a group: sent to all its members
    private var _target as Number;
    private var _pending as Boolean = false;
    private var _status as String = "Drag or UP / DOWN";
    private var _timer as Timer.Timer;
    // Window height on screen (set when drawn), and where a drag began.
    private var _frameHeight as Float = 100.0;
    private var _dragStartTarget as Number = 0;

    // For a group, entry is the group as one device (Groups.asEntry).
    function initialize(list as Array<Array>, entry as Array, item as WatchUi.MenuItem, group as Array?) {
        View.initialize();
        _list = list;
        _entry = entry;
        _item = item;
        _group = group;
        _target = Devices.percent(entry[Devices.VALUE]);
        _timer = new Timer.Timer();
    }

    function step(delta as Number) as Void {
        // Move to the next multiple of 10, so 45% goes to 50% or 40%.
        var target = Dimmer.stepPosition(_target, delta > 0);
        if (target == _target) {
            // Already at the end: a waiting change still needs its timer
            // (a touch stopped it, see startDrag).
            endDrag();
            return;
        }
        _target = target;
        _pending = true;
        _status = "";
        _timer.stop();
        _timer.start(method(:onTimer), 1000, false);
        WatchUi.requestUpdate();
    }

    function startDrag() as Void {
        _dragStartTarget = _target;
        _timer.stop();
    }

    // up = pixels moved up since the drag began. Moving the finger the
    // window's height moves the blind all the way.
    function dragBy(up as Number) as Void {
        var p = _dragStartTarget + (up * 100 / _frameHeight).toNumber();
        p = ((p + 2) / 5) * 5;
        if (p > 100) {
            p = 100;
        } else if (p < 0) {
            p = 0;
        }
        if (p != _target) {
            _target = p;
            _pending = true;
            _status = "";
            WatchUi.requestUpdate();
        }
    }

    function endDrag() as Void {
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
                send.set(members[i], _target / 100.0, false);
            }
            if (send.count() == 0) {
                _status = "Not loaded";
            }
            send.go();
        } else {
            new CapabilityAction(_list, _entry, _item, _target / 100.0, method(:onSent)).start();
        }
        WatchUi.requestUpdate();
    }

    function onSent(ok as Boolean, code as Number) as Void {
        Buzz.result(ok);
        _status = ok ? "Done" : HomeyApi.errorText(code);
        WatchUi.requestUpdate();
    }

    // Leaving the screen sends a change that is still waiting.
    function onHide() as Void {
        send();
    }

    function onUpdate(dc as Graphics.Dc) as Void {
        var w = dc.getWidth();
        var h = dc.getHeight();
        dc.setColor(Graphics.COLOR_BLACK, Graphics.COLOR_BLACK);
        dc.clear();

        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        Ui.drawName(dc, h * 0.10, _entry[Devices.NAME] as String);

        // Window: sky behind, blind coming down from the top.
        var fw = w * 0.36;
        var fh = h * 0.38;
        var fx = (w - fw) / 2;
        var fy = h * 0.21;
        _frameHeight = fh.toFloat();
        var closedHeight = fh * (100 - _target) / 100;

        dc.setColor(Graphics.COLOR_DK_BLUE, Graphics.COLOR_TRANSPARENT);
        dc.fillRectangle(fx, fy, fw, fh);
        if (closedHeight > 0) {
            dc.setColor(Graphics.COLOR_LT_GRAY, Graphics.COLOR_TRANSPARENT);
            dc.fillRectangle(fx, fy, fw, closedHeight);
            dc.setColor(Graphics.COLOR_DK_GRAY, Graphics.COLOR_TRANSPARENT);
            for (var y = fy + 6; y < fy + closedHeight - 3; y += 6) {
                dc.drawLine(fx, y, fx + fw, y);
            }
            dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
            dc.fillRectangle(fx, fy + closedHeight - 3, fw, 3);
        }
        // Frame and the percentage in the accent colour.
        dc.setColor(Accent.colour(), Graphics.COLOR_TRANSPARENT);
        dc.setPenWidth(3);
        dc.drawRectangle(fx, fy, fw, fh);
        dc.setPenWidth(1);

        dc.setColor(Accent.forText(), Graphics.COLOR_TRANSPARENT);
        dc.drawText(w / 2, h * 0.62, Graphics.FONT_MEDIUM, _target + "% open", Graphics.TEXT_JUSTIFY_CENTER);
        dc.setColor(Graphics.COLOR_LT_GRAY, Graphics.COLOR_TRANSPARENT);
        dc.drawText(w / 2, h * 0.79, Graphics.FONT_XTINY, _status, Graphics.TEXT_JUSTIFY_CENTER);
    }
}

// A plain InputDelegate (not BehaviorDelegate) so a swipe up opens the blind
// instead of being read as "next page".
class BlindsDelegate extends WatchUi.InputDelegate {

    private var _view as BlindsView;
    private var _drag as DragGesture = new DragGesture();

    function initialize(view as BlindsView) {
        InputDelegate.initialize();
        _view = view;
    }

    function onKey(evt as WatchUi.KeyEvent) as Boolean {
        var key = evt.getKey();
        if (key == WatchUi.KEY_UP) {
            _view.step(10);
        } else if (key == WatchUi.KEY_DOWN) {
            _view.step(-10);
        } else if (key == WatchUi.KEY_ENTER) {
            _view.send();
        } else if (key == WatchUi.KEY_ESC) {
            WatchUi.popView(WatchUi.SLIDE_RIGHT);
        } else {
            return false;
        }
        return true;
    }

    // Up and down are handled by dragging, so a swipe only means "back"
    // (handling both would move the blind twice).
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
            _view.endDrag();
        }
        return true;
    }

    function onTap(evt as WatchUi.ClickEvent) as Boolean {
        if (!_drag.tapAllowed()) {
            return true;
        }
        var y = evt.getCoordinates()[1];
        _view.step(y < System.getDeviceSettings().screenHeight / 2 ? 10 : -10);
        return true;
    }
}
