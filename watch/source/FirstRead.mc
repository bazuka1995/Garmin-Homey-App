import Toybox.Communications;
import Toybox.Lang;

// Which answers end the first read (see FirstRead).
module Race {

    // This address reached Homey, so the other one needn't be waited for.
    // A refused key (401, 403) is refused at both. Not an error such as 404 or 502: the cloud says that while Homey has
    // no internet, and the local address may still work.
    function won(code as Number) as Boolean {
        return HomeyApi.isSuccess(code) || Net.isTooLarge(code) || code == 401 || code == 403;
    }

    // Whether code says more than best (null: nothing yet), when neither
    // address reached Homey: an answer beats none, then "queue full", which
    // is worth trying again.
    function saysMore(code as Number, best as Number?) as Boolean {
        if (best == null) {
            return true;
        }
        if (code > 0 || best > 0) {
            return code > 0 && best <= 0;
        }
        return code == Communications.BLE_QUEUE_FULL;
    }
}

// A device read. Until an address has answered in this run, it asks the
// local and the cloud address at the same time and takes the first good
// answer: a local address that isn't there takes very long to fail, and
// requests can't be given a shorter time limit. Only for reads: a change or
// a Flow sent twice could happen twice. The user's changes wait for the
// result (Net.hold), so they go straight to the address that works.
// Once an address has answered, this is an ordinary HomeyRequest.
class FirstRead {

    private var _path as String;
    private var _callback as Method;
    private var _left as Number = 0;
    private var _finished as Boolean = false;
    private var _code as Number? = null;
    private var _data = null;
    private var _index as Number = 0;
    private var _setup as Number = 0;
    private var _held as Array<HomeyRequest> = [] as Array<HomeyRequest>;

    function initialize(path as String, callback as Method) {
        _path = path;
        _callback = callback;
    }

    function start() as Void {
        var count = HomeyConfig.baseUrls().size();
        if (Net.confirmed || Net.hold != null || count < 2 || HomeyConfig.apiKey() == null) {
            new HomeyRequest(_path, Communications.HTTP_REQUEST_METHOD_GET, null, _callback).start();
            return;
        }
        begin(count);
        for (var i = 0; i < count; i++) {
            new FirstReadLeg(_path, i, self).start();
        }
    }

    // Counts as one open request, however many addresses it asks.
    function begin(count as Number) as Void {
        _left = count;
        Net.open++;
        _setup = Net.setup;
        Net.hold = method(:hold);
        Net.flush = method(:flush);
    }

    function hold(request as HomeyRequest) as Void {
        _held.add(request);
    }

    // Sends the held changes to the address remembered as working.
    function flush() as Void {
        var held = _held;
        _held = [] as Array<HomeyRequest>;
        for (var i = 0; i < held.size(); i++) {
            held[i].release();
        }
    }

    function onLeg(index as Number, code as Number, data) as Void {
        _left--;
        if (_finished) {
            // The slower address: only its place in the queue is free now.
            if (Net.loose > 0) {
                Net.loose--;
            }
            wakeReads();
            return;
        }
        if (Race.won(code) || Race.saysMore(code, _code)) {
            _index = index;
            _code = code;
            _data = data;
        }
        if (Race.won(code) || _left == 0) {
            finish();
        }
    }

    private function finish() as Void {
        var code = _code as Number;
        _finished = true;
        Net.hold = null;
        Net.flush = null;
        Net.loose += _left;
        if (code > 0 || Race.won(code)) {
            Net.answered(_index, code, _setup);
        }
        flush();
        if (Net.open > 0) {
            Net.open--;
        }
        var data = _data;
        _data = null;
        _callback.invoke(code, data);
        wakeReads();
    }

    private function wakeReads() as Void {
        var idle = Net.idle;
        if (idle != null) {
            idle.invoke();
        }
    }
}

// The first read's request to one address; remembers which.
class FirstReadLeg {

    private var _path as String;
    private var _index as Number;
    private var _read as FirstRead;

    function initialize(path as String, index as Number, read as FirstRead) {
        _path = path;
        _index = index;
        _read = read;
    }

    function start() as Void {
        var request = new HomeyRequest(_path, Communications.HTTP_REQUEST_METHOD_GET, null, method(:onResponse));
        request.only = _index;
        request.start();
    }

    function onResponse(code as Number, data) as Void {
        _read.onLeg(_index, code, data);
    }
}
