import Toybox.Application;
import Toybox.Lang;
import Toybox.StringUtil;

// Reads the app settings and turns what the user typed into full addresses.
//   Local:  "192.168.1.20" -> https://192-168-1-20.homey.homeylocal.com
//           (Homey's own HTTPS address for the local network; Garmin only
//           allows HTTPS, so the plain http://<ip> address won't work)
//   Cloud:  "<homey id>"   -> https://<homey id>.connect.athom.com
// A full https:// address is used as typed.
// (:background): the background service uses the same addresses and key.
(:background)
module HomeyConfig {

    // A value sent by the phone app wins over the app setting.
    function setting(storageKey as String, propertyKey as String) {
        var value = Application.Storage.getValue(storageKey);
        if (value instanceof String && trim(value).length() > 0) {
            return value;
        }
        return Application.Properties.getValue(propertyKey);
    }

    function apiKey() as String? {
        var key = setting("cfgKey", "apiKey");
        if (key instanceof String) {
            key = trim(key);
            if (key.length() > 0) {
                return key;
            }
        }
        return null;
    }

    // Addresses to try, local first.
    function baseUrls() as Array<String> {
        var urls = [] as Array<String>;
        var local = normalize(setting("cfgUrl", "homeyUrl"), ".homey.homeylocal.com", true);
        var cloud = normalize(setting("cfgCloud", "cloudUrl"), ".connect.athom.com", false);
        if (local != null) {
            urls.add(local);
        }
        if (cloud != null) {
            urls.add(cloud);
        }
        return urls;
    }

    function isConfigured() as Boolean {
        return apiKey() != null && baseUrls().size() > 0;
    }

    function normalize(value, suffix as String, isLocal as Boolean) as String? {
        if (!(value instanceof String)) {
            return null;
        }
        var text = trim(value);
        if (text.length() == 0) {
            return null;
        }
        if (text.find("://") != null) {
            return text;
        }
        if (isLocal && isIpAddress(text)) {
            return "https://" + dotsToDashes(text) + suffix;
        }
        if (!isLocal && text.find(".") == null) {
            return "https://" + text + suffix;
        }
        return "https://" + text;
    }

    // Removes spaces at both ends and any trailing "/".
    function trim(text as String) as String {
        var chars = text.toCharArray();
        var start = 0;
        var end = chars.size();
        while (start < end && chars[start] == ' ') {
            start++;
        }
        while (end > start && (chars[end - 1] == ' ' || chars[end - 1] == '/')) {
            end--;
        }
        return text.substring(start, end) as String;
    }

    function isIpAddress(text as String) as Boolean {
        var chars = text.toCharArray();
        var dots = 0;
        for (var i = 0; i < chars.size(); i++) {
            var c = chars[i].toNumber();
            if (c == 46) {          // "."
                dots++;
            } else if (c < 48 || c > 57) {  // not "0".."9"
                return false;
            }
        }
        return dots == 3;
    }

    function dotsToDashes(text as String) as String {
        var chars = text.toCharArray();
        for (var i = 0; i < chars.size(); i++) {
            if (chars[i] == '.') {
                chars[i] = '-';
            }
        }
        return StringUtil.charArrayToString(chars);
    }
}
