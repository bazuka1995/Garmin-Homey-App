import Toybox.Application;
import Toybox.Communications;
import Toybox.Lang;
import Toybox.PersistedContent;

// Talks to the Homey Web API with an API key.
//   GET /api/manager/devices/device/                         all devices
//   PUT /api/manager/devices/device/<id>/capability/<cap>    {"value": ...}
//   POST /api/manager/flow/flow/<id>/trigger (or advancedflow) {}
//   GET /api/manager/sessions/session/me                     the key's scopes
//   GET /api/manager/users/user/<id>                         a user, with "present"
//   GET /api/manager/presence/<id>/present                   true/false
//   PUT /api/manager/presence/<id>/present                   {"value": true/false}
// Requests go through the phone over Bluetooth, or over the watch's own Wi-Fi
// when the phone isn't connected. HomeyRequest itself is in Net.mc.
module HomeyApi {

    const NOT_CONFIGURED = Net.NOT_CONFIGURED;

    function getDevices(callback as Method) as Void {
        var request = new HomeyRequest("/api/manager/devices/device/", Communications.HTTP_REQUEST_METHOD_GET, null, callback);
        request.start();
    }

    // One device. Much smaller than the full list, which a big Homey makes
    // too large for the watch.
    function getDevice(deviceId as String, callback as Method) as Void {
        var request = new HomeyRequest("/api/manager/devices/device/" + deviceId, Communications.HTTP_REQUEST_METHOD_GET, null, callback);
        request.start();
    }

    function isTooLarge(code as Number) as Boolean {
        return Net.isTooLarge(code);
    }

    function setCapability(deviceId as String, capabilityId as String, value, callback as Method) as Void {
        var path = "/api/manager/devices/device/" + deviceId + "/capability/" + capabilityId;
        var request = new HomeyRequest(path, Communications.HTTP_REQUEST_METHOD_PUT, {"value" => value}, callback);
        request.retryFull = true;  // a change: sent again once on "queue full"
        request.start();
    }

    // Starts a Flow (scope homey.flow.start). Advanced Flows have their own path.
    function startFlow(flowId as String, advanced as Boolean, callback as Method) as Void {
        var path = "/api/manager/flow/" + (advanced ? "advancedflow/" : "flow/") + flowId + "/trigger";
        var request = new HomeyRequest(path, Communications.HTTP_REQUEST_METHOD_POST, {}, callback);
        request.retryFull = true;  // a change: sent again once on "queue full"
        request.start();
    }

    // The API key's own session, with its "scopes". Needs no scope itself.
    function getSessionMe(callback as Method) as Void {
        var request = new HomeyRequest("/api/manager/sessions/session/me", Communications.HTTP_REQUEST_METHOD_GET, null, callback);
        request.start();
    }

    // One user, with "present" (scope homey.user.readonly).
    function getUser(userId as String, callback as Method) as Void {
        var request = new HomeyRequest("/api/manager/users/user/" + userId, Communications.HTTP_REQUEST_METHOD_GET, null, callback);
        request.start();
    }

    // Whether a user is home (ManagerPresence.getPresent, scope
    // homey.presence.readonly), read as text: the answer format isn't
    // documented, a bare true/false is expected.
    function getPresent(userId as String, callback as Method) as Void {
        var request = new HomeyRequest("/api/manager/presence/" + userId + "/present", Communications.HTTP_REQUEST_METHOD_GET, null, callback);
        request.asText = true;
        request.start();
    }

    // Sets a user home or away (ManagerPresence.setPresent, scope homey.presence).
    function setPresent(userId as String, home as Boolean, callback as Method) as Void {
        var path = "/api/manager/presence/" + userId + "/present";
        var request = new HomeyRequest(path, Communications.HTTP_REQUEST_METHOD_PUT, {"value" => home}, callback);
        request.retryFull = true;  // a change: sent again once on "queue full"
        request.start();
    }

    function isSuccess(code as Number) as Boolean {
        return code >= 200 && code < 300;
    }

    // A change counts as done on any 2xx. Homey may answer it with an empty
    // body, which Garmin reports as "invalid body" (-400), so that counts too.
    function isWriteOk(code as Number) as Boolean {
        return isSuccess(code) || code == Communications.INVALID_HTTP_BODY_IN_NETWORK_RESPONSE;
    }

    function errorText(code as Number) as String {
        if (code == NOT_CONFIGURED) {
            return "Not set up";
        } else if (code == 401) {
            return "API key rejected";
        } else if (code == 403) {
            return "Key lacks permission";
        } else if (code == 404) {
            return "Not found";
        } else if (code == Communications.BLE_CONNECTION_UNAVAILABLE) {
            return "No phone or Wi-Fi";
        } else if (code == Communications.NETWORK_REQUEST_TIMED_OUT) {
            return "Homey timed out";
        } else if (isTooLarge(code)) {
            return "Too many devices";
        } else if (code >= 500) {
            // The cloud address answers this way while Homey is off or offline.
            return "Homey offline";
        } else if (code < 0) {
            // Bluetooth or network trouble on the watch's side.
            return "Connection problem";
        }
        return "Homey error " + code;
    }
}
