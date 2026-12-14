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

    function isTooLarge(code as Number) as Boolean {
        return code == Communications.NETWORK_RESPONSE_TOO_LARGE
            || code == Communications.NETWORK_RESPONSE_OUT_OF_MEMORY;
    }

    // Worth trying the other address: the request never got an answer.
    function shouldTryOtherAddress(code as Number) as Boolean {
        return code < 0
            && code != Communications.BLE_CONNECTION_UNAVAILABLE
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
    // True: take the answer as plain text (a String), not parsed JSON.
    var asText as Boolean = false;

    function initialize(path as String, httpMethod, body as Dictionary?, callback as Method) {
        _path = path;
        _method = httpMethod;
        _body = body;
        _callback = callback;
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
        if (Net.shouldTryOtherAddress(code) && _tries < _urls.size()) {
            _index = (_index + 1) % _urls.size();
            send();
            return;
        }
        if (code > 0 || code == Communications.INVALID_HTTP_BODY_IN_NETWORK_RESPONSE) {
            Net.setPreferredIndex(_index);
        }
        _callback.invoke(code, data);
    }
}
