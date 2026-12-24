import Toybox.Application;
import Toybox.Communications;
import Toybox.Lang;
import Toybox.WatchUi;

// The status screen currently on display, if any, so new settings can reload it.
var gStatusView as StatusView? = null;

// Receives settings from the Android app while this app is open:
//   {"type" => "config", "url" => "192.168.1.20", "cloud" => "<homey id>",
//    "key" => "<api key>", "favs" => ["<device id>", ...],
//    "glance" => ["summary", "<device id>"], "accent" => 0xRRGGBB}
// "glance" is the glance's top and bottom line: "summary", "" (none) or a
// starred device's id. Without it the glance shows just the summary.
// "accent" is the colour picked in the phone app, used for titles and
// highlights (see Accent). Older phone apps don't send it; then any colour
// stored before is kept.
// "flows" => [[id, name, advanced], ...] are the starred Flows (see Flows).
// "warn" => {"on", "devices", "when", "user"} are the lights-on warning's
// settings (see Warn); absent means off.
// "groups" => [[id, name, type, [member ids]], ...] are the starred groups,
// "extra" => [id, ...] their members that aren't starred (see Groups).
// "favs" may hold group ids ("g:...") where groups were starred.
// "buzz" => Boolean: vibrate after changes (absent: on, see Buzz).
// "presence" => {"on", "user"}: the home/away row (see Presence).
// "comp" => {"show", "id"}: the complication (see CompPlan).
// "order" => [ref, ...] and "layout" => {"mode", "rooms"}: the list's order
// and look (see ListPlan); absent means the old order as one list.
// They're stored and take priority over the values in properties.xml.
// A message without a key is ignored: the app ID is public, so another app
// on the phone could send one, and a URL alone would otherwise be paired
// with the key typed into properties.xml (see HomeyConfig.setting). The
// phone app always sends its key.
module ConfigMessage {

    function accepts(data) as Boolean {
        if (!(data instanceof Dictionary) || !"config".equals(data["type"])) {
            return false;
        }
        var key = data["key"];
        return key instanceof String && HomeyConfig.trim(key).length() > 0;
    }
}

class PhoneLink {

    function initialize() {
    }

    function start() as Void {
        Communications.registerForPhoneAppMessages(method(:onMessage));
    }

    function onMessage(msg as Communications.PhoneAppMessage) as Void {
        var raw = msg.data;
        if (!ConfigMessage.accepts(raw)) {
            return;
        }
        var data = raw as Dictionary;
        store("cfgUrl", data["url"]);
        store("cfgCloud", data["cloud"]);
        store("cfgKey", data["key"]);
        // The addresses may be new: find out again which one answers.
        Net.confirmed = false;
        Net.setup++;
        var favs = data["favs"];
        if (favs instanceof Array && favs.size() > 0) {
            Application.Storage.setValue("favs", favs);
        } else {
            Application.Storage.deleteValue("favs");
        }
        // Starred groups, and the members to load for them (see Groups).
        var groups = Groups.parse(data["groups"]);
        if (groups.size() > 0) {
            Application.Storage.setValue("groups", groups);
        } else {
            Application.Storage.deleteValue("groups");
        }
        var extra = Groups.ids(data["extra"]);
        if (extra.size() > 0) {
            Application.Storage.setValue("extra", extra);
        } else {
            Application.Storage.deleteValue("extra");
        }
        var glance = data["glance"];
        if (glance instanceof Array) {
            var choices = [] as Array<String>;
            for (var i = 0; i < glance.size() && choices.size() < 2; i++) {
                var choice = (glance as Array)[i];
                if (choice instanceof String) {
                    choices.add(choice);
                }
            }
            Application.Storage.setValue("glance", choices);
        } else {
            Application.Storage.deleteValue("glance");
        }
        var accent = data["accent"];
        if (accent instanceof Number) {
            Application.Storage.setValue("accent", accent & 0xFFFFFF);
        } else if (accent instanceof Long) {
            Application.Storage.setValue("accent", accent.toNumber() & 0xFFFFFF);
        }
        var flows = Flows.parse(data["flows"]);
        if (flows.size() > 0) {
            Application.Storage.setValue("flows", flows);
        } else {
            Application.Storage.deleteValue("flows");
        }
        var warn = Permissions.parseWarn(data["warn"]);
        if (warn != null) {
            Application.Storage.setValue("warn", warn);
        } else {
            Application.Storage.deleteValue("warn");
        }
        // Vibrate on results: absent means on.
        if (data["buzz"] == false) {
            Application.Storage.setValue("buzz", false);
        } else {
            Application.Storage.deleteValue("buzz");
        }
        // The home/away row (see Presence) and the complication (see CompPlan).
        storeDict("presence", Presence.parse(data["presence"]));
        Application.Storage.deleteValue("presHome");
        Application.Storage.deleteValue("presHomeAt");
        storeDict("comp", CompPlan.parse(data["comp"]));
        // The list's order and look (see ListPlan).
        var order = ListPlan.parseOrder(data["order"]);
        if (order != null) {
            Application.Storage.setValue("order", order);
        } else {
            Application.Storage.deleteValue("order");
        }
        storeDict("layout", ListPlan.parseLayout(data["layout"]));
        // The key may have changed: check its permissions again.
        Permissions.clear();
        // The warning's user or devices may have changed too.
        WarnList.clearPresence();
        // Update the glance and complication from the cached list, in case
        // loading fails.
        var cached = Devices.load();
        Devices.saveGlance(cached);
        if (cached != null) {
            WarnList.update(cached);
        } else {
            Warn.refresh();
        }
        // Also starts or stops the background check (WarnList.schedule).
        CompPlan.update(cached);

        Ui.toast("Settings received");
        var view = gStatusView;
        if (view != null) {
            view.load();
        } else if (DeviceMenu.shown != null) {
            // The list is open: read the devices again with the new
            // settings, then rebuild its rows.
            Launch.refresh(true);
        }
    }

    private function storeDict(key as String, value as Dictionary?) as Void {
        if (value != null) {
            Application.Storage.setValue(key, value as Dictionary<Application.PropertyKeyType, Application.PropertyValueType>);
        } else {
            Application.Storage.deleteValue(key);
        }
    }

    private function store(key as String, value) as Void {
        if (value instanceof String && value.length() > 0) {
            Application.Storage.setValue(key, value);
        } else {
            Application.Storage.deleteValue(key);
        }
    }
}
