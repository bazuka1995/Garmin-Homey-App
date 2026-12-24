import Toybox.Application;
import Toybox.Communications;
import Toybox.Lang;
import Toybox.System;
import Toybox.Timer;
import Toybox.WatchUi;

// Keeps the devices on screen up to date with small reads,
// GET /api/manager/devices/device/<id>:
//   - the list load: at launch the saved list shows at once and every
//     starred device is read again in the background, the rows on screen
//     first, two at a time once an address has answered (one at a time
//     until then, and again after a "queue full", -101);
//   - after a change: about 2 seconds after Homey accepts a change, the
//     device is read again, so values the change moved too (a thermostat's
//     mode and fan after power, say) show. Group members are read one by one.
// A read never overwrites a newer change: a reply is ignored if the user
// changed that device after the read was sent, or while a change is still
// on its way. A new change before the refresh is due pushes it back.
// Reads only start while few requests are open (Net.open), so a tap's own
// request never waits behind a queue of reads.
module Sync {

    const REFRESH_DELAY = 1800;  // ms after a change before reading the device again
    const SECOND_DELAY = 4000;   // ms after that read before a thermostat is read once more
    const RETRY_DELAY = 1000;    // ms to wait after "queue full" (-101)
    const PARALLEL = 2;          // reads at once during the list load
    const MAX_RETRIES = 2;       // "queue full" retries for one read
    const WRITE_RETRY_DELAY = 700;  // ms before a change is sent again after "queue full"

    var engine as SyncEngine? = null;

    // Whether a read may start: below the limit of open requests, no change
    // of the user's on its way (it keeps a slot free), not waiting after
    // a "queue full".
    function canRead(open as Number, limit as Number, writes as Number, waiting as Boolean) as Boolean {
        return !waiting && writes == 0 && open < limit;
    }

    // After a change's answer: read the device again if Homey accepted it,
    // or if a refresh was waiting when the change began (so a failed change
    // doesn't lose it).
    function refreshAfter(ok as Boolean, waited as Boolean) as Boolean {
        return ok || waited;
    }

    // The earlier of two System.getTimer() times (either may be null).
    function earlier(a, b) as Number? {
        if (!(a instanceof Number)) {
            return b instanceof Number ? b : null;
        }
        if (!(b instanceof Number)) {
            return a;
        }
        return b - a < 0 ? b : a;
    }

    function get() as SyncEngine {
        var e = engine;
        if (e == null) {
            e = new SyncEngine();
            engine = e;
        }
        return e;
    }

    // A change started at touchedAt (System.getTimer(), or null for none),
    // busy changes are on their way, pending: a toggle shown but not yet
    // answered. A read sent at startedAt is out of date if any of that is
    // newer than it.
    function isStale(startedAt as Number, touchedAt, busy, pending as Boolean) as Boolean {
        return pending || (busy instanceof Number && busy > 0)
            || (touchedAt instanceof Number && touchedAt - startedAt >= 0);
    }

    // The ids of all, those also in first coming first (in first's order),
    // then the rest in their own order. No duplicates.
    function loadOrder(first as Array, all as Array) as Array<String> {
        var out = [] as Array<String>;
        for (var i = 0; i < first.size(); i++) {
            var id = first[i];
            if (id instanceof String && all.indexOf(id) >= 0 && out.indexOf(id) < 0) {
                out.add(id);
            }
        }
        for (var i = 0; i < all.size(); i++) {
            var id = all[i];
            if (id instanceof String && out.indexOf(id) < 0) {
                out.add(id);
            }
        }
        return out;
    }

    // Takes the ids whose time (id -> System.getTimer() value) has come out
    // of due and returns them.
    function takeDue(due as Dictionary, now as Number) as Array {
        var out = [];
        var keys = due.keys();
        for (var i = 0; i < keys.size(); i++) {
            if (now - (due[keys[i]] as Number) >= 0) {
                out.add(keys[i]);
                due.remove(keys[i]);
            }
        }
        return out;
    }

    // The ids just taken that are to be read twice: due once more, later.
    function dueAgain(due as Dictionary, twice as Dictionary, taken as Array, now as Number) as Void {
        for (var i = 0; i < taken.size(); i++) {
            if (twice.hasKey(taken[i])) {
                twice.remove(taken[i]);
                due[taken[i]] = now + SECOND_DELAY;
            }
        }
    }

    // Milliseconds until the first due time or retryAt (null: nothing to wait for).
    function nextDelay(due as Dictionary, retryAt, now as Number) as Number? {
        var best = retryAt instanceof Number ? retryAt - now : null;
        var times = due.values();
        for (var i = 0; i < times.size(); i++) {
            var d = (times[i] as Number) - now;
            if (best == null || d < best) {
                best = d;
            }
        }
        if (best == null) {
            return null;
        }
        return best < 50 ? 50 : best;
    }

    // The loaded list in the phone's order (ids): a device on screen keeps
    // its entry (already brought up to date, or kept for a newer change),
    // a new one gets its fresh entry; ids without a fresh entry (gone, too
    // big, nothing to control) are left out.
    function compose(ids as Array, fresh as Dictionary, shown as Array<Array>) as Array<Array> {
        var out = [] as Array<Array>;
        for (var i = 0; i < ids.size(); i++) {
            var id = ids[i];
            if (!fresh.hasKey(id)) {
                continue;
            }
            var entry = find(shown, id);
            out.add(entry != null ? entry : fresh[id] as Array);
        }
        return out;
    }

    function find(list as Array<Array>, id) as Array? {
        for (var i = 0; i < list.size(); i++) {
            if ((list[i][Devices.ID] as String).equals(id)) {
                return list[i];
            }
        }
        return null;
    }

    // Same devices in the same order: the rows on screen still fit.
    function sameIds(a as Array<Array>, b as Array<Array>) as Boolean {
        if (a.size() != b.size()) {
            return false;
        }
        for (var i = 0; i < a.size(); i++) {
            if (!(a[i][Devices.ID] as String).equals(b[i][Devices.ID])) {
                return false;
            }
        }
        return true;
    }

    // The load's result: the first error that stopped it; or, if nothing
    // loaded and every device was missing or too big (lastSkip), that
    // (probably a wrong address; the saved list stays); else 200.
    function loadCode(fail, loaded as Number, missing as Number, total as Number, lastSkip as Number) as Number {
        if (fail instanceof Number) {
            return fail;
        }
        if (loaded == 0 && missing > 0 && missing == total) {
            return lastSkip;
        }
        return 200;
    }
}

// The reads and their bookkeeping (see Sync). One for the whole app.
class SyncEngine {

    private var _queue as Array<String> = [] as Array<String>;
    private var _parallel as Number = Sync.PARALLEL;
    private var _retries as Dictionary = {};
    private var _retryAt as Number? = null;
    private var _due as Dictionary = {};      // id -> when its refresh is due
    private var _busy as Dictionary = {};     // id -> changes on their way
    private var _touched as Dictionary = {};  // id -> last change start or answer
    private var _waited as Dictionary = {};   // id -> a refresh was due when a change began
    private var _twice as Dictionary = {};    // id -> read once more after its refresh
    private var _writes as Number = 0;        // changes on their way, all devices
    private var _later as Array<HomeyRequest> = [] as Array<HomeyRequest>;
    private var _laterAt as Number? = null;   // when to send _later again
    private var _timer as Timer.Timer;
    private var _rebuildTimer as Timer.Timer;
    var load as ListLoad? = null;

    function initialize() {
        _timer = new Timer.Timer();
        _rebuildTimer = new Timer.Timer();
        Net.idle = method(:pump);
        Net.full = method(:later);
    }

    // ---- Changes (CapabilityAction, DimAction, ClimateAction) ----

    // A change to the device is being sent: replies to reads sent before
    // now are out of date, and a refresh not yet due waits for this one
    // (and still happens if this change fails). No new reads start until
    // it is answered, so the change has a free slot.
    function begin(id as String) as Void {
        var n = _busy[id];
        _busy[id] = n instanceof Number ? n + 1 : 1;
        _writes++;
        _touched[id] = System.getTimer();
        if (_due.hasKey(id)) {
            _due.remove(id);
            _waited[id] = true;
            wake();
        }
    }

    // Its answer. Accepted (or a refresh was waiting): read the device
    // again in a moment.
    function end(id as String, ok as Boolean) as Void {
        var n = _busy[id];
        if (n instanceof Number && n > 1) {
            _busy[id] = n - 1;
        } else {
            _busy.remove(id);
        }
        if (_writes > 0) {
            _writes--;
        }
        _touched[id] = System.getTimer();
        var waited = _waited.hasKey(id);
        _waited.remove(id);
        if (Sync.refreshAfter(ok, waited)) {
            _due[id] = System.getTimer() + Sync.REFRESH_DELAY;
            wake();
        }
    }

    // The device's next refresh is followed by one more read: a thermostat's
    // mode and fan can follow its power later than the first read.
    function readTwice(id as String) as Void {
        _twice[id] = true;
    }

    function writes() as Number {
        return _writes;
    }

    // A change's request got "queue full" (-101): send it again shortly.
    function later(request as HomeyRequest) as Void {
        _later.add(request);
        _laterAt = System.getTimer() + Sync.WRITE_RETRY_DELAY;
        wake();
    }

    // The list was not on top when it had to be rebuilt: try again in a
    // moment (it just came back on screen).
    function rebuildSoon() as Void {
        _rebuildTimer.stop();
        _rebuildTimer.start(method(:onRebuild), 100, false);
    }

    function onRebuild() as Void {
        DeviceMenu.rebuildIfPending();
    }

    function isDue(id as String) as Boolean {
        return _due.hasKey(id);
    }

    // Forgets waiting refreshes and stops the timer (tests).
    function stop() as Void {
        _due = {};
        _twice = {};
        _retryAt = null;
        _laterAt = null;
        _later = [] as Array<HomeyRequest>;
        _timer.stop();
        _rebuildTimer.stop();
    }

    // ---- The list load ----

    // Starts reading ids (the phone's order), first those in first. False
    // while another load runs.
    function startLoad(ids as Array<String>, first as Array, done as Method, progress as Method?) as Boolean {
        if (load != null) {
            return false;
        }
        var l = new ListLoad(ids, done, progress, self);
        load = l;
        if (ids.size() == 0) {
            l.finish();
            return true;
        }
        var order = Sync.loadOrder(first, ids);
        for (var i = 0; i < _queue.size(); i++) {
            if (order.indexOf(_queue[i]) < 0) {
                order.add(_queue[i]);
            }
        }
        _queue = order;
        pump();
        return true;
    }

    // The load stopped on an error: drop its reads that haven't started.
    // Returns the ids dropped.
    function dropQueued(waiting as Dictionary) as Array<String> {
        var kept = [] as Array<String>;
        var dropped = [] as Array<String>;
        for (var i = 0; i < _queue.size(); i++) {
            if (waiting.hasKey(_queue[i])) {
                dropped.add(_queue[i]);
            } else {
                kept.add(_queue[i]);
            }
        }
        _queue = kept;
        return dropped;
    }

    // ---- Reads ----

    // At most _parallel reads at once during the load (one until an address
    // answered, or while the slower address of that first read is still
    // open: the watch's queue is short), one at a time otherwise, and only while nothing else fills
    // the slots: the user's changes go first.
    private function limit() as Number {
        return load != null && Net.confirmed && Net.loose == 0 ? _parallel : 1;
    }

    function pump() as Void {
        while (_queue.size() > 0 && Sync.canRead(Net.open, limit(), _writes, _retryAt != null)) {
            var id = _queue[0];
            _queue = _queue.slice(1, null);
            new DeviceRead(id, self).start();
        }
    }

    function onRead(id as String, startedAt as Number, code as Number, data) as Void {
        if (code == Communications.BLE_QUEUE_FULL) {
            var n = _retries[id];
            n = n instanceof Number ? n + 1 : 1;
            if (n <= Sync.MAX_RETRIES) {
                // Too many requests for the watch's queue: one at a time
                // from now on, after a short wait.
                _retries[id] = n;
                _parallel = 1;
                var q = [id] as Array<String>;
                q.addAll(_queue);
                _queue = q;
                _retryAt = System.getTimer() + Sync.RETRY_DELAY;
                wake();
                return;
            }
        }
        _retries.remove(id);
        var entry = null;
        var applied = false;
        if (HomeyApi.isSuccess(code)) {
            entry = Devices.fromDevice(data);
            if (entry != null && id.equals(entry[Devices.ID])) {
                applied = apply(entry, startedAt);
            } else {
                entry = null;
            }
        }
        var l = load;
        if (l != null && l.waits(id)) {
            l.onResult(id, code, entry);
        } else if (applied) {
            Devices.saveCurrent();
        }
        pump();
    }

    // Brings the device's entry on screen up to date, unless the user
    // changed it since the read was sent. True if it did.
    function apply(fresh as Array, startedAt as Number) as Boolean {
        var id = fresh[Devices.ID] as String;
        var entry = Sync.find(DeviceMenu.shownList, id);
        if (entry == null || Sync.isStale(startedAt, _touched[id], _busy[id], Devices.isPending(id))) {
            return false;
        }
        Devices.copyInto(entry, fresh);
        DeviceMenu.refreshRow(null, entry);
        ThermostatMenu.refreshOpen(id);
        return true;
    }

    // ---- Timer: due refreshes and the wait after "queue full" ----

    private function wake() as Void {
        _timer.stop();
        var delay = Sync.nextDelay(_due, Sync.earlier(_retryAt, _laterAt), System.getTimer());
        if (delay != null) {
            _timer.start(method(:onTimer), delay, false);
        }
    }

    function onTimer() as Void {
        var now = System.getTimer();
        var retryAt = _retryAt;
        if (retryAt != null && now - retryAt >= 0) {
            _retryAt = null;
        }
        var laterAt = _laterAt;
        if (laterAt != null && now - laterAt >= 0) {
            // Only while there is room: each is sent again just once.
            _laterAt = null;
            while (_later.size() > 0 && Net.open < Sync.PARALLEL) {
                var request = _later[0];
                _later = _later.slice(1, null);
                request.again();
            }
            if (_later.size() > 0) {
                _laterAt = now + Sync.WRITE_RETRY_DELAY;
            }
        }
        var ids = Sync.takeDue(_due, now);
        for (var i = 0; i < ids.size(); i++) {
            if (_queue.indexOf(ids[i]) < 0) {
                _queue.add(ids[i] as String);
            }
        }
        Sync.dueAgain(_due, _twice, ids, now);
        pump();
        wake();
    }
}

// One device read; remembers which device and when it was sent.
class DeviceRead {

    private var _id as String;
    private var _engine as SyncEngine;
    private var _startedAt as Number = 0;

    function initialize(id as String, engine as SyncEngine) {
        _id = id;
        _engine = engine;
    }

    function start() as Void {
        _startedAt = System.getTimer();
        HomeyApi.getDevice(_id, method(:onResponse));
    }

    function onResponse(code as Number, data) as Void {
        _engine.onRead(_id, _startedAt, code, data);
    }
}

// The list load's results. A device that no longer exists (404), or one
// too big for the watch, is skipped; any other error stops the load (reads
// already sent still land). Calls done(code, list), list null on failure,
// and progress(answered, total) after each device.
class ListLoad {

    private var _ids as Array<String>;
    private var _done as Method;
    private var _progress as Method?;
    private var _engine as SyncEngine;
    private var _waiting as Dictionary = {};
    private var _fresh as Dictionary = {};
    private var _missing as Number = 0;
    private var _lastSkip as Number = 404;
    private var _fail as Number? = null;
    private var _answered as Number = 0;

    function initialize(ids as Array<String>, done as Method, progress as Method?, engine as SyncEngine) {
        _ids = ids;
        _done = done;
        _progress = progress;
        _engine = engine;
        for (var i = 0; i < ids.size(); i++) {
            _waiting[ids[i]] = true;
        }
    }

    function waits(id as String) as Boolean {
        return _waiting.hasKey(id);
    }

    function onResult(id as String, code as Number, entry as Array?) as Void {
        _waiting.remove(id);
        _answered++;
        if (HomeyApi.isSuccess(code)) {
            if (entry != null) {
                _fresh[id] = entry;
            }
        } else if (code == 404 || HomeyApi.isTooLarge(code)) {
            _missing++;
            _lastSkip = code;
        } else if (_fail == null) {
            _fail = code;
            var dropped = _engine.dropQueued(_waiting);
            for (var i = 0; i < dropped.size(); i++) {
                _waiting.remove(dropped[i]);
            }
        }
        var progress = _progress;
        if (progress != null) {
            progress.invoke(_answered, _ids.size());
        }
        if (_waiting.size() == 0) {
            finish();
        }
    }

    function finish() as Void {
        _engine.load = null;
        var code = Sync.loadCode(_fail, _fresh.size(), _missing, _ids.size(), _lastSkip);
        _done.invoke(code, code == 200 ? Sync.compose(_ids, _fresh, DeviceMenu.shownList) : null);
    }
}

// The launch refresh of the saved list on screen (and the Refresh row, and
// new settings while the list is open).
module Launch {

    var running as Boolean = false;
    var again as Boolean = false;
    // Rebuild the rows even if the devices didn't change (new settings:
    // the order, layout or colour may have).
    var rebuild as Boolean = false;

    function refresh(newSettings as Boolean) as Void {
        if (newSettings) {
            rebuild = true;
        }
        if (running) {
            // New settings: again with them when this one ends. A Refresh
            // tap: the running load is already that.
            if (newSettings) {
                again = true;
            }
            return;
        }
        running = true;
        new ListRefresh().start();
    }
}

class ListRefresh {

    private var _startedAt as Number = 0;

    function initialize() {
    }

    function start() as Void {
        DeviceMenu.setTitle("Updating");
        var favs = Devices.favourites();
        if (favs != null) {
            var ids = Groups.loadIds(favs, Groups.extraIds());
            if (!Sync.get().startLoad(ids, DeviceMenu.shownOrder, method(:onList), null)) {
                // Another load is running (it brings the list up to date).
                Launch.running = false;
                DeviceMenu.setTitle("Homey");
            }
        } else {
            // A small Homey without stars: the full list in one request.
            _startedAt = System.getTimer();
            HomeyApi.getDevices(method(:onDevices));
        }
    }

    function onDevices(code as Number, data) as Void {
        if (!HomeyApi.isSuccess(code) || !(data instanceof Dictionary)) {
            onList(code, null);
            return;
        }
        var list = Devices.fromHomey(data, null);
        var ids = [] as Array<String>;
        var fresh = {};
        var engine = Sync.get();
        for (var i = 0; i < list.size(); i++) {
            var id = list[i][Devices.ID] as String;
            ids.add(id);
            fresh[id] = list[i];
            engine.apply(list[i], _startedAt);
        }
        onList(code, Sync.compose(ids, fresh, DeviceMenu.shownList));
    }

    function onList(code as Number, list as Array<Array>?) as Void {
        Launch.running = false;
        if (Launch.again) {
            Launch.again = false;
            Launch.refresh(false);
            return;
        }
        if (list == null) {
            DeviceMenu.setTitle("Saved");
            Ui.toast(HomeyApi.errorText(code));
            return;
        }
        CompPlan.newLoad();
        // This list replaces any that was waiting to be shown.
        DeviceMenu.pendingList = null;
        Devices.save(list);
        DeviceMenu.setTitle("Homey");
        if (Launch.rebuild || !Sync.sameIds(list, DeviceMenu.shownList)) {
            // Now if the list is on top, else when it is back on screen
            // (until then saves keep this list, see Devices.saveCurrent).
            Launch.rebuild = false;
            DeviceMenu.rebuildWith(list);
        }
        // The rest waits until the devices are in.
        new AfterLoad().start();
    }
}

// What the list needs besides the devices, once they are in, one request
// at a time and only when the saved answer is old: the key's permissions
// (hourly), presence for the lights-on warning (every 15 minutes) and the
// home/away row (every 5 minutes). Then the rows that show them follow.
class AfterLoad {

    function initialize() {
    }

    function start() as Void {
        new PermissionsCheck(method(:onChecked)).start();
    }

    function onChecked() as Void {
        var warn = Warn.settings();
        if (warn != null && Warn.needsPresence(warn) && !Warn.presenceFresh()) {
            new WarnCheck(false, method(:onPresence)).start();
            return;
        }
        onPresence({});
    }

    // The home/away row's user, unless the warning just read the same one.
    function onPresence(result as Dictionary) as Void {
        var user = Presence.userId();
        var warn = Warn.settings();
        if (user != null) {
            if (warn != null && "me".equals(Warn.when(warn)) && user.equals(warn["user"]) && result.hasKey("away")) {
                var away = result["away"];
                Presence.storeHome(away instanceof Boolean ? !away : null);
            } else {
                new PresenceRead(method(:onReady)).start();
                return;
            }
        }
        onReady();
    }

    function onReady() as Void {
        DeviceMenu.refreshPresence();
        DeviceMenu.refreshPerms();
    }
}
