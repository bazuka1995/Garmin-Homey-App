import Toybox.Lang;
import Toybox.System;

// Tells a real up/down drag apart from a tap or a sideways swipe.
// The watch sends drag events for every touch, so without this a tap, or a
// swipe right to go back, would also move the blind or the temperature.
//   - A drag counts only once the finger has moved 12 px, mostly up or down.
//   - Events without a START first are ignored.
//   - A tap that arrives just after a drag is ignored.
class DragGesture {

    private const THRESHOLD = 12;
    private const TAP_QUIET_MS = 300;

    private var _active as Boolean = false;
    private var _moved as Boolean = false;
    private var _sideways as Boolean = false;
    private var _startX as Number = 0;
    private var _startY as Number = 0;
    private var _endedAt as Number = -100000;

    function initialize() {
    }

    function start(x as Number, y as Number) as Void {
        _active = true;
        _moved = false;
        _sideways = false;
        _startX = x;
        _startY = y;
    }

    // Pixels moved up since the start (negative = down), or null while this
    // is not (yet) a vertical drag.
    function move(x as Number, y as Number) as Number? {
        if (!_active || _sideways) {
            return null;
        }
        var dx = (x - _startX).abs();
        var dy = (y - _startY).abs();
        if (!_moved) {
            if (dx < THRESHOLD && dy < THRESHOLD) {
                return null;
            }
            if (dx > dy) {
                _sideways = true;
                return null;
            }
            _moved = true;
        }
        return _startY - y;
    }

    // Ends the gesture; true if it was a real vertical drag.
    function end() as Boolean {
        var was = _active && _moved;
        _active = false;
        if (was) {
            _endedAt = System.getTimer();
        }
        return was;
    }

    function tapAllowed() as Boolean {
        return !_moved || System.getTimer() - _endedAt > TAP_QUIET_MS;
    }
}
