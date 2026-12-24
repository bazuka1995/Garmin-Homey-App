import Toybox.Application;
import Toybox.Communications;
import Toybox.Lang;
import Toybox.PersistedContent;

// The small part of the web code that the background service shares with
// the app: which address to try, and one request with a retry on the other
// address. (:background) so it fits the background's small memory.
(:background)
module Net {

    const NOT_CONFIGURED = -9001;

    // Requests sent and not yet answered (any kind), so the device reads in
    // Sync can keep out of the way of the user's changes.
    var open as Number = 0;
    // True once an address answered in this run: until then device reads go
    // one at a time, so they don't all wait for a dead address together.
    var confirmed as Boolean = false;
    // Called after each answer (app only, see Sync): a chance to send what
    // was waiting for a free slot.
    var idle as Method? = null;
    // Called with a change's request that got "queue full" (app only, see
    // Sync), which sends it again a moment later.
    var full as Method? = null;
    // Set while the first read is asking both addresses (app only, see
    // FirstRead): takes the user's changes, which go out as soon as it is
    // known which address answers.
    var hold as Method? = null;
    // Set along with it: sends those changes now, because the app is closing.
    var flush as Method? = null;
    // Goes up when new settings arrive: an answer to a request made with the
    // old ones says nothing about the new addresses.
    var setup as Number = 0;
    // Requests to the slower address still open after the other one answered.
    var loose as Number = 0;

    function isTooLarge(code as Number) as Boolean {
        return code == Communications.NETWORK_RESPONSE_TOO_LARGE
            || code == Communications.NETWORK_RESPONSE_OUT_OF_MEMORY;
    }

    // Worth trying the other address: the request never got an answer.
    // Not for "queue full" (-101): that is the watch's own Bluetooth queue,
    // the address is fine.
    function shouldTryOtherAddress(code as Number) as Boolean {
        return code < 0
            && code != Communications.BLE_CONNECTION_UNAVAILABLE
            && code != Communications.BLE_QUEUE_FULL
            && code != Communications.INVALID_HTTP_BODY_IN_NETWORK_RESPONSE
            && !isTooLarge(code);
    }

    // Index of the address that answered last time, so away from home the app
    // doesn't wait for the local address to time out on every request.
    function preferredIndex() as Number {
        var index = Application.Storage.getValue("baseIndex");
        if (index instanceof Number) {
            return index;
        }
        return 0;
    }

    // An address answered a request made with settings number madeWith: use
    // it first from now on. After a server error (the cloud's answer while
    // Homey is offline) the next read asks both addresses again.
    function answered(index as Number, code as Number, madeWith as Number) as Void {
        if (madeWith != setup) {
            return;
        }
        setPreferredIndex(index);
        confirmed = code < 500;
    }

    function setPreferredIndex(index as Number) as Void {
        if (index != preferredIndex()) {
            try {
                Application.Storage.setValue("baseIndex", index);
            } catch (e) {
                // Storage full or not writable here: only a slower next try.
            }
        }
    }
}

// One request, plus a retry on the other address if the first one fails.
// Garmin callbacks can't carry extra arguments, so each request is an object.
(:background)
class HomeyRequest {

    private var _path as String;
    private var _method;  // Communications.HTTP_REQUEST_METHOD_*
    private var _body as Dictionary?;
    private var _callback as Method;
    private var _urls as Array<String>;
    private var _key as String?;
    private var _index as Number = 0;
    private var _tries as Number = 0;
    private var _setup as Number;
    // True: take the answer as plain text (a String), not parsed JSON.
    var asText as Boolean = false;
    // True for the user's changes: on "queue full" (-101) sent once more.
    var retryFull as Boolean = false;
    private var _fullRetried as Boolean = false;
    // Set: only this address is asked, and the caller does the bookkeeping
    // (see FirstRead).
    var only as Number? = null;

    function initialize(path as String, httpMethod, body as Dictionary?, callback as Method) {
        _path = path;
        _method = httpMethod;
        _body = body;
        _callback = callback;
        _setup = Net.setup;
        _urls = HomeyConfig.baseUrls();
        _key = HomeyConfig.apiKey();
        if (_urls.size() > 0) {
            _index = Net.preferredIndex() % _urls.size();
        }
    }

    function start() as Void {
        if (_key == null || _urls.size() == 0) {
            _callback.invoke(Net.NOT_CONFIGURED, null);
            return;
        }
        var one = only;
        if (one != null) {
            _index = one % _urls.size();
            send();
            return;
        }
        var hold = Net.hold;
        if (retryFull && hold != null) {
            hold.invoke(self);
            return;
        }
        Net.open++;
        send();
    }

    // A change that was held: to the address that answered.
    function release() as Void {
        _index = Net.preferredIndex() % _urls.size();
        Net.open++;
        send();
    }

    // The retry after "queue full": the same address, and the same
    // fallback to the other one if it then gets no answer.
    function again() as Void {
        Net.open++;
        _tries--;
        send();
    }

    private function send() as Void {
        _tries++;
        var options = {
            :method => _method,
            :headers => {
                "Authorization" => "Bearer " + _key,
                "Content-Type" => Communications.REQUEST_CONTENT_TYPE_JSON
            },
            :responseType => asText ? Communications.HTTP_RESPONSE_CONTENT_TYPE_TEXT_PLAIN : Communications.HTTP_RESPONSE_CONTENT_TYPE_JSON
        };
        Communications.makeWebRequest(_urls[_index] + _path, _body, options, method(:onResponse));
    }

    function onResponse(code as Number, data as Null or ByteArray or Dictionary or String or PersistedContent.Iterator) as Void {
        if (only != null) {
            _callback.invoke(code, data);
            return;
        }
        if (Net.shouldTryOtherAddress(code) && _tries < _urls.size()) {
            _index = (_index + 1) % _urls.size();
            send();
            return;
        }
        if (Net.open > 0) {
            Net.open--;
        }
        // The watch's queue was full: a change is sent once more in a
        // moment (app only, see Sync), on the same address.
        var full = Net.full;
        if (code == Communications.BLE_QUEUE_FULL && retryFull && !_fullRetried && full != null) {
            _fullRetried = true;
            full.invoke(self);
            return;
        }
        if (code > 0 || code == Communications.INVALID_HTTP_BODY_IN_NETWORK_RESPONSE) {
            Net.answered(_index, code, _setup);
        }
        _callback.invoke(code, data);
        var idle = Net.idle;
        if (idle != null) {
            idle.invoke();
        }
    }
}
