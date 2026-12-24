import Toybox.Communications;
import Toybox.Lang;
import Toybox.Test;
import Toybox.WatchUi;

// Unit tests, run in the simulator with "Monkey C: Run Tests".
// (:test) code is left out of normal builds.

(:test)
function testLocalAddressFromIp(logger as Test.Logger) as Boolean {
    var url = HomeyConfig.normalize("192.168.1.20", ".homey.homeylocal.com", true);
    logger.debug("local: " + url);
    return "https://192-168-1-20.homey.homeylocal.com".equals(url);
}

(:test)
function testFullAddressIsTrimmed(logger as Test.Logger) as Boolean {
    var url = HomeyConfig.normalize("  https://example.homey.app/ ", ".homey.homeylocal.com", true);
    logger.debug("full: " + url);
    return "https://example.homey.app".equals(url);
}

(:test)
function testCloudAddressFromId(logger as Test.Logger) as Boolean {
    var url = HomeyConfig.normalize("5f2a0c9e1b2d3c4e5f6a7b8c", ".connect.athom.com", false);
    logger.debug("cloud: " + url);
    return "https://5f2a0c9e1b2d3c4e5f6a7b8c.connect.athom.com".equals(url);
}

(:test)
function testEmptySettingIsIgnored(logger as Test.Logger) as Boolean {
    return HomeyConfig.normalize("   ", ".homey.homeylocal.com", true) == null
        && HomeyConfig.normalize(null, ".homey.homeylocal.com", true) == null;
}

(:test)
function testDevicesAreReducedAndSorted(logger as Test.Logger) as Boolean {
    var list = Devices.fromHomey(TestKit.sampleHomeyDevices(), null);
    for (var i = 0; i < list.size(); i++) {
        logger.debug(list[i].toString());
    }
    var summary = Devices.summary(list);
    logger.debug("summary: " + summary);

    return list.size() == 5
        && "Attic blind".equals(list[0][Devices.NAME]) && list[0][Devices.KIND] == Devices.POSITION
        && "bedroom lamp".equals(list[1][Devices.NAME]) && list[1][Devices.VALUE] == true
        && list[1][Devices.KIND] == Devices.DIMMER && list[1][Devices.DIM] == 0.5
        && "Curtain".equals(list[2][Devices.NAME]) && list[2][Devices.KIND] == Devices.UPDOWN
        && "Plug".equals(list[3][Devices.NAME]) && list[3][Devices.VALUE] == false
        && "Thermometer".equals(list[4][Devices.NAME]) && list[4][Devices.KIND] == Devices.SENSOR
        && "1 on, blind 40%".equals(summary);
}

(:test)
function testFavouritesKeepPhoneOrder(logger as Test.Logger) as Boolean {
    // "zz" doesn't exist: it is skipped.
    var list = Devices.fromHomey(TestKit.sampleHomeyDevices(), ["e", "c", "a", "zz"]);
    for (var i = 0; i < list.size(); i++) {
        logger.debug(list[i].toString());
    }
    return list.size() == 3
        && "Plug".equals(list[0][Devices.NAME])
        && "Thermometer".equals(list[1][Devices.NAME])
        && "Attic blind".equals(list[2][Devices.NAME]);
}

// GET /api/manager/devices/device/<id> returns one device, the same shape as
// one entry of the full list.
(:test)
function testSingleDeviceAndTooLarge(logger as Test.Logger) as Boolean {
    var entry = Devices.fromDevice(TestKit.sampleHomeyDevices()["a"]);
    logger.debug("single: " + entry);
    return entry != null
        && "Attic blind".equals(entry[Devices.NAME]) && entry[Devices.KIND] == Devices.POSITION
        && Devices.fromDevice(null) == null
        && HomeyApi.isTooLarge(Communications.NETWORK_RESPONSE_TOO_LARGE)
        && HomeyApi.isTooLarge(Communications.NETWORK_RESPONSE_OUT_OF_MEMORY)
        && !HomeyApi.isTooLarge(404)
        && "Too many devices".equals(HomeyApi.errorText(Communications.NETWORK_RESPONSE_TOO_LARGE));
}

// An air conditioner: target temperature, mode and fan enums, and on/off.
(:test)
function testThermostat(logger as Test.Logger) as Boolean {
    var entry = Devices.fromDevice({"id" => "t", "name" => "Aircon", "capabilitiesObj" => {
        "onoff" => {"value" => true},
        "target_temperature" => {"value" => 22, "min" => 16, "max" => 30, "step" => 1},
        "measure_temperature" => {"value" => 24.5},
        "thermostat_mode" => {"type" => "enum", "value" => "cool", "values" => [
            {"id" => "heat", "title" => {"en" => "Heat"}}, {"id" => "cool", "title" => "Cool"}]},
        "fan_speed" => {"type" => "enum", "value" => "high", "values" => [
            {"id" => "low", "title" => "Low"}, {"id" => "high", "title" => "High"}]}}});
    logger.debug("thermostat: " + entry);
    if (entry == null || entry[Devices.KIND] != Devices.THERMO) {
        return false;
    }
    var c = entry[Devices.CLIMATE] as Array;
    var label = Devices.thermoLabel(entry);
    logger.debug("label: " + label);
    return c[Devices.C_MIN] == 16 && c[Devices.C_MAX] == 30 && c[Devices.C_POWER] == true
        && "thermostat_mode".equals((c[Devices.C_MODE] as Array)[Devices.E_CAP])
        && "fan_speed".equals((c[Devices.C_FAN] as Array)[Devices.E_CAP])
        && "High".equals(Devices.enumTitle(c[Devices.C_FAN]))
        && "22° · Cool".equals(label)
        && "21.5°".equals(Devices.temperature(21.5, 0.5));
}

(:test)
function testLabels(logger as Test.Logger) as Boolean {
    return "40% open".equals(Devices.positionLabel(0.4))
        && "100% open".equals(Devices.positionLabel(1))
        && "Position unknown".equals(Devices.positionLabel(null))
        && Devices.percent(0.333) == 33;
}

(:test)
function testShortStatus(logger as Test.Logger) as Boolean {
    var lamp = ["l", "Lounge lamp", Devices.TOGGLE, "onoff", true];
    var plug = ["p", "Plug", Devices.TOGGLE, "onoff", false];
    var shut = ["s", "Shutter", Devices.TOGGLE, "windowcoverings_closed", true];
    var door = ["o", "Door", Devices.TOGGLE, "windowcoverings_closed", false];
    var blind = ["b", "Bedroom", Devices.POSITION, "windowcoverings_set", 0.4];
    var down = ["c", "Curtain", Devices.UPDOWN, "windowcoverings_state", "down"];
    var up = ["u", "Up", Devices.UPDOWN, "windowcoverings_state", "up"];
    var idle = ["i", "Idle", Devices.UPDOWN, "windowcoverings_state", "idle"];
    var air = TestKit.sampleAircon();
    logger.debug("aircon: " + Devices.glanceText(air));
    return "On".equals(Devices.shortStatus(lamp))
        && "Off".equals(Devices.shortStatus(plug))
        && "Closed".equals(Devices.shortStatus(shut))
        && "Open".equals(Devices.shortStatus(door))
        && "40%".equals(Devices.shortStatus(blind))
        && "Closed".equals(Devices.shortStatus(down))
        && "Open".equals(Devices.shortStatus(up))
        && "".equals(Devices.shortStatus(idle))
        && "Lounge lamp On".equals(Devices.glanceText(lamp))
        && "Bedroom 40%".equals(Devices.glanceText(blind))
        && "Curtain Closed".equals(Devices.glanceText(down))
        && "Idle".equals(Devices.glanceText(idle))
        && "Aircon 22° · Cool".equals(Devices.glanceText(air));
}

(:test)
function testGlanceLines(logger as Test.Logger) as Boolean {
    var list = Devices.fromHomey(TestKit.sampleHomeyDevices(), null);
    var byDefault = Devices.glanceLines(list, null);
    var notArray = Devices.glanceLines(list, "summary");
    var both = Devices.glanceLines(list, ["summary", "b"]);
    var deviceFirst = Devices.glanceLines(list, ["a", "summary"]);
    var unknown = Devices.glanceLines(list, ["zz", "e"]);
    var empty = Devices.glanceLines(list, ["", ""]);
    var noList = Devices.glanceLines(null, ["summary", "b"]);
    logger.debug("both: " + both + ", deviceFirst: " + deviceFirst + ", unknown: " + unknown);
    return byDefault.size() == 1 && "1 on, blind 40%".equals(byDefault[0])
        && notArray.size() == 1 && "1 on, blind 40%".equals(notArray[0])
        && both.size() == 2 && "1 on, blind 40%".equals(both[0]) && "bedroom lamp On 50%".equals(both[1])
        && deviceFirst.size() == 2 && "Attic blind 40%".equals(deviceFirst[0])
        && unknown.size() == 1 && "Plug Off".equals(unknown[0])
        && empty.size() == 0
        && noList.size() == 0;
}

(:test)
function testAccentText(logger as Test.Logger) as Boolean {
    var navy = Accent.readable(0x000080);
    var black = Accent.readable(0x000000);
    logger.debug("navy -> " + navy.format("%06X") + ", black -> " + black.format("%06X"));
    return Accent.DEFAULT == 0x00D8F5
        && Accent.readable(Accent.DEFAULT) == Accent.DEFAULT
        && Accent.readable(0xFF8800) == 0xFF8800
        && Accent.readable(0x12FF8800) == 0xFF8800
        // Too dark: lightened to readable, keeping its hue (blue stays bluest).
        && Accent.luma(navy) >= Accent.MIN_TEXT_LUMA
        && (navy & 0xFF) > ((navy >> 16) & 0xFF)
        && Accent.luma(black) >= Accent.MIN_TEXT_LUMA
        && Accent.luma(0xFFFFFF) == 255 && Accent.luma(0) == 0;
}

(:test)
function testMenuTheme(logger as Test.Logger) as Boolean {
    return DeviceMenu.menuTheme(Accent.DEFAULT) == WatchUi.MENU_THEME_CYAN
        && DeviceMenu.menuTheme(0xFF8800) == WatchUi.MENU_THEME_ORANGE
        && DeviceMenu.menuTheme(0xE53935) == WatchUi.MENU_THEME_RED
        && DeviceMenu.menuTheme(0x3366FF) == WatchUi.MENU_THEME_BLUE
        && DeviceMenu.menuTheme(0x43A047) == WatchUi.MENU_THEME_GREEN
        && DeviceMenu.menuTheme(0x8E24AA) == WatchUi.MENU_THEME_PURPLE
        && DeviceMenu.menuTheme(0x808080) == WatchUi.MENU_THEME_DEFAULT
        && DeviceMenu.menuTheme(0x000000) == WatchUi.MENU_THEME_DEFAULT;
}

(:test)
function testDeviceIcons(logger as Test.Logger) as Boolean {
    var shut = ["s", "Shutter", Devices.TOGGLE, "windowcoverings_closed", true];
    var door = ["o", "Door", Devices.TOGGLE, "windowcoverings_closed", false];
    var blind = ["b", "Bedroom", Devices.POSITION, "windowcoverings_set", 0.4];
    var unknown = ["b", "Bedroom", Devices.POSITION, "windowcoverings_set", null];
    var down = ["c", "Curtain", Devices.UPDOWN, "windowcoverings_state", "down"];
    var up = ["u", "Up", Devices.UPDOWN, "windowcoverings_state", "up"];
    var idle = ["i", "Idle", Devices.UPDOWN, "windowcoverings_state", "idle"];
    var cool = TestKit.airconWith("cool", null);
    var heat = TestKit.airconWith("auto_heat", true);
    var auto = TestKit.airconWith("auto", true);
    var off = TestKit.airconWith("heat", false);
    var offMode = TestKit.airconWith("off", null);
    return DeviceIcons.blindLook(shut) == DeviceIcons.BLIND_CLOSED
        && DeviceIcons.blindLook(door) == DeviceIcons.BLIND_OPEN
        && DeviceIcons.blindLook(blind) == DeviceIcons.BLIND_HALF
        && DeviceIcons.blindLook(unknown) == DeviceIcons.BLIND_HALF
        && DeviceIcons.blindLook(down) == DeviceIcons.BLIND_CLOSED
        && DeviceIcons.blindLook(up) == DeviceIcons.BLIND_OPEN
        && DeviceIcons.blindLook(idle) == DeviceIcons.BLIND_HALF
        && DeviceIcons.thermoColour(cool, 0x123456) == DeviceIcons.COOL
        && DeviceIcons.thermoColour(heat, 0x123456) == DeviceIcons.HEAT
        && DeviceIcons.thermoColour(auto, 0x123456) == 0x123456
        && DeviceIcons.thermoColour(off, 0x123456) == DeviceIcons.OFF_GREY
        && DeviceIcons.thermoColour(offMode, 0x123456) == DeviceIcons.OFF_GREY;
}

// Three looks, with BLIND_EDGE = 15 percent at each end.
(:test)
function testBlindLookEdges(logger as Test.Logger) as Boolean {
    return DeviceIcons.blindLook(TestKit.blindAt(0)) == DeviceIcons.BLIND_CLOSED
        && DeviceIcons.blindLook(TestKit.blindAt(0.15)) == DeviceIcons.BLIND_CLOSED
        && DeviceIcons.blindLook(TestKit.blindAt(0.16)) == DeviceIcons.BLIND_HALF
        && DeviceIcons.blindLook(TestKit.blindAt(0.5)) == DeviceIcons.BLIND_HALF
        && DeviceIcons.blindLook(TestKit.blindAt(0.84)) == DeviceIcons.BLIND_HALF
        && DeviceIcons.blindLook(TestKit.blindAt(0.85)) == DeviceIcons.BLIND_OPEN
        && DeviceIcons.blindLook(TestKit.blindAt(1)) == DeviceIcons.BLIND_OPEN;
}

(:test)
function testDimmer(logger as Test.Logger) as Boolean {
    var on = Devices.fromDevice({"id" => "d", "name" => "Desk", "capabilitiesObj" => {
        "onoff" => {"value" => true}, "dim" => {"value" => 0.6}}}) as Array;
    var off = ["d", "Desk", Devices.DIMMER, "onoff", false, 0.6];
    var unknown = ["d", "Desk", Devices.DIMMER, "onoff", true, null];
    logger.debug("dimmer: " + on);
    return on[Devices.KIND] == Devices.DIMMER && "onoff".equals(on[Devices.CAP])
        && "On · 60%".equals(DeviceMenu.subLabel(on))
        && "Off".equals(DeviceMenu.subLabel(off))
        && "On".equals(DeviceMenu.subLabel(unknown))
        && "Desk On 60%".equals(Devices.glanceText(on))
        && "Desk Off".equals(Devices.glanceText(off))
        && "1 on".equals(Devices.summary([on, off]))
        && DeviceIcons.bulbLevel(on) == 60
        && DeviceIcons.bulbLevel(["d", "Desk", Devices.DIMMER, "onoff", true, 0.05]) == 20
        && DeviceIcons.bulbLevel(unknown) == 100;
}

(:test)
function testDimmerLevels(logger as Test.Logger) as Boolean {
    return Dimmer.clampLevel(62) == 60 && Dimmer.clampLevel(63) == 65
        && Dimmer.clampLevel(0) == Dimmer.MIN && Dimmer.clampLevel(-40) == Dimmer.MIN
        && Dimmer.clampLevel(130) == 100
        && Dimmer.stepLevel(43, true) == 50 && Dimmer.stepLevel(43, false) == 40
        && Dimmer.stepLevel(40, true) == 50 && Dimmer.stepLevel(40, false) == 30
        && Dimmer.stepLevel(5, true) == 10 && Dimmer.stepLevel(10, false) == Dimmer.MIN
        && Dimmer.stepLevel(100, true) == 100
        // Blinds: the next multiple of 10, down to 0.
        && Dimmer.stepPosition(45, true) == 50 && Dimmer.stepPosition(45, false) == 40
        && Dimmer.stepPosition(55, false) == 50 && Dimmer.stepPosition(50, true) == 60
        && Dimmer.stepPosition(5, false) == 0 && Dimmer.stepPosition(0, false) == 0
        && Dimmer.stepPosition(95, true) == 100 && Dimmer.stepPosition(100, true) == 100;
}

(:test)
function testSensors(logger as Test.Logger) as Boolean {
    var climate = TestKit.sensorWith({"measure_temperature" => {"value" => 21.5}, "measure_humidity" => {"value" => 48},
        "measure_battery" => {"value" => 80}});
    var door = TestKit.sensorWith({"alarm_contact" => {"value" => true}, "alarm_battery" => {"value" => false}});
    var shut = TestKit.sensorWith({"alarm_contact" => {"value" => false}, "measure_battery" => {"value" => 10}});
    var motion = TestKit.sensorWith({"alarm_motion" => {"value" => false}});
    var button = TestKit.sensorWith({"measure_battery" => {"value" => 80}});
    logger.debug("climate: " + climate + " -> " + Devices.sensorLabel(climate));
    return climate[Devices.KIND] == Devices.SENSOR
        && Devices.fromDevice({"id" => "x", "name" => "X", "capabilitiesObj" => {"measure_power" => {"value" => 3}}}) == null
        && "21.5° · 48%".equals(Devices.sensorLabel(climate))
        && "21.5° · 48% · Battery 80%".equals(Devices.sensorDetails(climate))
        && "Open".equals(DeviceMenu.subLabel(door))
        && "Closed · Low battery".equals(Devices.sensorLabel(shut))
        && "No motion".equals(Devices.sensorLabel(motion))
        && "Battery 80%".equals(Devices.sensorLabel(button))
        && "Sensor 21.5° · 48%".equals(Devices.glanceText(climate))
        && !Devices.sensorAlert(climate) && Devices.sensorAlert(door) && Devices.sensorAlert(shut)
        && !Devices.sensorAlert(motion)
        && DeviceIcons.sensorShape(climate) == DeviceIcons.SHAPE_THERMO
        && DeviceIcons.sensorShape(door) == DeviceIcons.SHAPE_DOOR
        && DeviceIcons.sensorShape(motion) == DeviceIcons.SHAPE_WAVES
        && "0 on".equals(Devices.summary([climate, door]));
}

// A toggle on its way is cached with its old value; others are untouched.
(:test)
function testPendingNotStored(logger as Test.Logger) as Boolean {
    var lamp = ["l", "Lamp", Devices.TOGGLE, "onoff", true];
    var plug = ["p", "Plug", Devices.TOGGLE, "onoff", true];
    var list = [lamp, plug] as Array<Array>;
    Devices.markPending("l", false);
    var stored = Devices.storable(list);
    var pending = Devices.isPending("l") && !Devices.isPending("p");
    Devices.clearPending("l");
    return pending
        && stored[0][Devices.VALUE] == false && lamp[Devices.VALUE] == true
        && stored[1] == plug
        && Devices.storable(list) == list
        && !Devices.isPending("l");
}

(:test)
function testRowLabels(logger as Test.Logger) as Boolean {
    var lamp = ["l", "Lounge lamp", Devices.TOGGLE, "onoff", true];
    var blind = ["b", "Bedroom", Devices.POSITION, "windowcoverings_set", 0.4];
    var down = ["c", "Curtain", Devices.UPDOWN, "windowcoverings_state", "down"];
    return "On".equals(DeviceMenu.subLabel(lamp))
        && "40% open".equals(DeviceMenu.subLabel(blind))
        && "Closed".equals(DeviceMenu.subLabel(down))
        && "22° · Cool".equals(DeviceMenu.subLabel(TestKit.sampleAircon()));
}
// Scopes nest: "homey" grants all, "homey.device" grants its children only.
(:test)
function testScopeHierarchy(logger as Test.Logger) as Boolean {
    var need = Permissions.needed(false, null, false);
    var checks = [] as Array<Boolean>;
    checks.add(TestKit.missingCount(["homey"], need) == 0);
    checks.add(TestKit.missingCount(["homey.device"], need) == 0);
    checks.add(TestKit.missingCount(["homey.device.readonly", "homey.device.control"], need) == 0);
    checks.add(Permissions.grants(["homey.device"], "homey.device.control"));
    checks.add(!Permissions.grants(["homey.dev"], "homey.device.control"));
    checks.add(!Permissions.grants(["homey.device.control"], "homey.device"));
    checks.add(!Permissions.grants(["homey.device.readonly"], "homey.device.control"));
    checks.add(!Permissions.grants(["homey.flow"], "homey.device.readonly"));
    checks.add(!Permissions.grants([], "homey.device.readonly"));
    var left = Permissions.missing(["homey.device.readonly"], need);
    checks.add(left.size() == 1 && "homey.device.control".equals(left[0]));
    checks.add(TestKit.missingCount([], need) == 2);
    return TestKit.allTrue(checks, logger);
}

(:test)
function testNeededScopes(logger as Test.Logger) as Boolean {
    var flowsMe = Permissions.needed(true, "me", false);
    var all = Permissions.needed(false, "all", false);
    var missing = Permissions.missing(["homey.device", "homey.flow.readonly"], flowsMe);
    logger.debug("missing: " + missing);
    var checks = [] as Array<Boolean>;
    checks.add(flowsMe.size() == 4);
    checks.add(flowsMe.indexOf("homey.flow.start") >= 0);
    checks.add(flowsMe.indexOf("homey.user.readonly") >= 0);
    checks.add(all.size() == 3);
    checks.add(all.indexOf("homey.user.readonly") >= 0);
    checks.add(Permissions.needed(false, "always", false).size() == 2);
    // Home/away row alone: presence only (it grants reading presence).
    var rowOnly = Permissions.needed(false, null, true);
    checks.add(rowOnly.size() == 3 && rowOnly.indexOf("homey.presence") >= 0 && rowOnly.indexOf("homey.user.readonly") < 0);
    // With the warning by presence too: users to read, presence to set.
    var pres = Permissions.needed(false, "me", true);
    checks.add(pres.size() == 4 && pres.indexOf("homey.presence") >= 0);
    checks.add("Change presence".equals(Permissions.plainName("homey.presence")));
    checks.add(TestKit.missingCount(["homey.device", "homey.user.readonly", "homey.presence"], pres) == 0);
    checks.add(TestKit.missingCount(["homey.device", "homey.user", "homey.presence.readonly"], pres) == 1);
    checks.add(TestKit.missingCount(["homey.device", "homey.flow", "homey.user"], flowsMe) == 0);
    checks.add("Start Flows, View users".equals(Permissions.joinNames(missing)));
    checks.add("View devices, Control devices".equals(Permissions.joinNames(Permissions.needed(false, null, false))));
    checks.add("homey.other".equals(Permissions.plainName("homey.other")));
    return TestKit.allTrue(checks, logger);
}

(:test)
function testScopesAndWarnParsing(logger as Test.Logger) as Boolean {
    var checks = [] as Array<Boolean>;
    var scopes = Permissions.scopesFrom({"id" => "x", "scopes" => ["homey.device", 5, "homey.flow.start"]});
    checks.add(scopes != null && scopes.size() == 2);
    checks.add(Permissions.scopesFrom({"id" => "x"}) == null);
    checks.add(Permissions.scopesFrom("text") == null);
    // "intersectedScopes" wins over "scopes", like the phone app.
    var both = Permissions.scopesFrom({"scopes" => ["homey"], "intersectedScopes" => ["homey.device.readonly"]});
    checks.add(both != null && both.size() == 1 && "homey.device.readonly".equals(both[0]));
    var emptyIntersect = Permissions.scopesFrom({"scopes" => ["homey"], "intersectedScopes" => []});
    checks.add(emptyIntersect != null && "homey".equals(emptyIntersect[0]));
    checks.add(Permissions.scopesFrom({"scopes" => [""]}) == null);
    // Only phone messages with a key are taken.
    checks.add(ConfigMessage.accepts({"type" => "config", "key" => "k", "url" => "x"}));
    checks.add(!ConfigMessage.accepts({"type" => "config", "url" => "x"}));
    checks.add(!ConfigMessage.accepts({"type" => "config", "key" => " ", "url" => "x"}));
    checks.add(!ConfigMessage.accepts({"type" => "other", "key" => "k"}));
    checks.add(!ConfigMessage.accepts("config"));
    checks.add(Permissions.parseWarn(null) == null);
    var warn = Permissions.parseWarn({"on" => true, "devices" => ["a", 3, ""], "when" => "later"});
    if (warn == null) {
        return false;
    }
    checks.add(warn["on"] == true);
    checks.add("always".equals(warn["when"]));
    checks.add((warn["devices"] as Array).size() == 1);
    checks.add("".equals(warn["user"]));
    var meWarn = Permissions.parseWarn({"when" => "me", "user" => "u1"});
    checks.add(meWarn != null && "me".equals(meWarn["when"]) && meWarn["on"] == false);
    return TestKit.allTrue(checks, logger);
}

(:test)
function testFlowsParsing(logger as Test.Logger) as Boolean {
    var input = [] as Array;
    input.add(["f1", "Good night", false]);
    input.add(["f2", "Away", true]);
    input.add(["", "Bad", false]);
    input.add("junk");
    input.add([7, "No id"]);
    input.add(["f3"]);
    var flows = Flows.parse(input);
    logger.debug("flows: " + flows);
    if (flows.size() != 3) {
        return false;
    }
    var checks = [] as Array<Boolean>;
    checks.add("Good night".equals(flows[0][Flows.F_NAME]));
    checks.add(flows[0][Flows.F_ADVANCED] == false);
    checks.add(flows[1][Flows.F_ADVANCED] == true);
    checks.add("Flow".equals(flows[2][Flows.F_NAME]));
    checks.add(flows[2][Flows.F_ADVANCED] == false);
    checks.add(Flows.parse(null).size() == 0);
    checks.add(Flows.parse({"a" => 1}).size() == 0);
    return TestKit.allTrue(checks, logger);
}

(:test)
function testFlowResultsAndForbidden(logger as Test.Logger) as Boolean {
    var checks = [] as Array<Boolean>;
    checks.add("Started".equals(Flows.resultText(200)));
    checks.add("Started".equals(Flows.resultText(Communications.INVALID_HTTP_BODY_IN_NETWORK_RESPONSE)));
    checks.add("Flow not found".equals(Flows.resultText(404)));
    checks.add("Key lacks permission".equals(Flows.resultText(403)));
    checks.add("Key lacks permission".equals(HomeyApi.errorText(403)));
    checks.add("API key rejected".equals(HomeyApi.errorText(401)));
    return TestKit.allTrue(checks, logger);
}

// Lights-on warning: how many are on, and when it shows.
(:test)
function testWarnDecision(logger as Test.Logger) as Boolean {
    var on = {"a" => true, "b" => false, "c" => true, "x" => true};
    var checks = [] as Array<Boolean>;
    checks.add(Warn.count(["a", "b", "c"], on) == 2);
    checks.add(Warn.count(["b", "zz"], on) == 0);
    checks.add(Warn.count([], on) == 0);
    checks.add(Warn.shouldWarn(2, "always", null));
    checks.add(!Warn.shouldWarn(0, "always", true));
    checks.add(Warn.shouldWarn(1, "me", true));
    checks.add(!Warn.shouldWarn(1, "me", false));
    checks.add(!Warn.shouldWarn(1, "me", null));
    checks.add(Warn.shouldWarn(3, "all", true));
    checks.add(!Warn.shouldWarn(0, "all", true));
    checks.add(!Warn.shouldWarn(3, "all", false));
    checks.add("1 light on".equals(Warn.line(1)));
    checks.add("2 lights on".equals(Warn.line(2)));
    checks.add("You're away".equals(Warn.reason("me")));
    checks.add("Everyone's away".equals(Warn.reason("all")));
    checks.add("".equals(Warn.reason("always")));
    return TestKit.allTrue(checks, logger);
}

(:test)
function testWarnPresenceAndDevice(logger as Test.Logger) as Boolean {
    var home = {"id" => "u1", "present" => true, "asleep" => false};
    var out = {"id" => "u2", "present" => false};
    var unknown = {"id" => "u3", "present" => null};
    var checks = [] as Array<Boolean>;
    checks.add(Warn.userAway(out) == true);
    checks.add(Warn.userAway(home) == false);
    checks.add(Warn.userAway(unknown) == null);
    checks.add(Warn.userAway("text") == null);
    checks.add(Warn.allAway({"u2" => out, "u3" => unknown}) == true);
    checks.add(Warn.allAway({"u1" => home, "u2" => out}) == false);
    checks.add(Warn.allAway({"u3" => unknown}) == null);
    checks.add(Warn.allAway({}) == null);
    checks.add(Warn.allAway(null) == null);
    // A disabled user doesn't count, even if marked present.
    var disabled = {"id" => "u4", "present" => true, "enabled" => false};
    checks.add(Warn.allAway({"u2" => out, "u4" => disabled}) == true);
    checks.add(Warn.allAway({"u4" => disabled}) == null);
    checks.add(Warn.onoffText("true") == true);
    checks.add(Warn.onoffText("false\n") == false);
    checks.add(Warn.onoffText(true) == true);
    checks.add(Warn.onoffText("null") == null);
    checks.add(Warn.onoffText(null) == null);
    // The value inside an object.
    checks.add(Warn.onoffText("{\"value\":true,\"value2\":false}") == true);
    checks.add(Warn.onoffText("{\"value\": false}") == false);
    checks.add(Warn.onoffText("{\"present\":true}") == true);
    checks.add(Warn.onoffText("{\"value\":null}") == null);
    checks.add(Warn.onoffText("{\"other\":true}") == null);
    // Plain words for errors.
    checks.add("Homey offline".equals(HomeyApi.errorText(503)));
    checks.add("Connection problem".equals(HomeyApi.errorText(-2)));
    checks.add("Homey error 400".equals(HomeyApi.errorText(400)));
    return TestKit.allTrue(checks, logger);
}

(:test)
function testWarnDevices(logger as Test.Logger) as Boolean {
    // Sample: b dimmer on, a blind, c sensor, d up/down, e plug off.
    var list = Devices.fromHomey(TestKit.sampleHomeyDevices(), null);
    var all = WarnList.idsFor(list, [], true);
    logger.debug("ids: " + all);
    var checks = [] as Array<Boolean>;
    checks.add(all.size() == 2 && all.indexOf("b") >= 0 && all.indexOf("e") >= 0);
    checks.add(WarnList.idsFor(list, null, true).size() == 2);
    // No stars and none chosen: nothing watched.
    checks.add(WarnList.idsFor(list, [], false).size() == 0);
    checks.add(WarnList.idsFor(list, ["e"], false).size() == 1);
    var chosen = WarnList.idsFor(list, ["e", 5, "far"], true);
    checks.add(chosen.size() == 2 && "e".equals(chosen[0]) && "far".equals(chosen[1]));
    // "far" isn't in the list: its last known state stays. "gone" isn't watched.
    var on = WarnList.statesFor(list, chosen, {"far" => true, "gone" => true, "e" => true});
    logger.debug("on: " + on);
    checks.add(on["e"] == false);
    checks.add(on["far"] == true);
    checks.add(!on.hasKey("gone"));
    checks.add(!on.hasKey("b"));
    checks.add(Warn.count(chosen, on) == 1);
    var onAll = WarnList.statesFor(list, all, {});
    checks.add(onAll["b"] == true && onAll["e"] == false);
    return TestKit.allTrue(checks, logger);
}

// The lights-on row's names, and what the background hands back.
(:test)
function testWarnNamesAndExit(logger as Test.Logger) as Boolean {
    var list = Devices.fromHomey(TestKit.sampleHomeyDevices(), null);
    var checks = [] as Array<Boolean>;
    var names = WarnList.namesFor(list, ["b", "e", "far"], {"b" => true, "e" => false, "far" => true});
    logger.debug("names: " + names);
    checks.add("bedroom lamp, 1 more".equals(names));
    checks.add("2 lights on (not in your list)".equals(WarnList.namesFor(list, ["x", "y"], {"x" => true, "y" => true})));
    checks.add("bedroom lamp".equals(WarnList.namesFor(list, ["b"], {"b" => true})));
    checks.add("".equals(WarnList.namesFor(list, ["b"], {"b" => false})));
    var saved = Warn.exitData({"saved" => true, "on" => {"a" => true}, "away" => true});
    checks.add(saved.size() == 1 && saved["saved"] == true);
    var unsaved = Warn.exitData({"saved" => false, "on" => {"a" => true}});
    checks.add(unsaved["saved"] == false && unsaved["on"] instanceof Dictionary);
    var many = {} as Dictionary;
    for (var i = 0; i <= Warn.EXIT_MAX_ON; i++) {
        many["id" + i] = true;
    }
    var big = Warn.exitData({"saved" => false, "on" => many, "away" => false});
    checks.add(!big.hasKey("on") && big["away"] == false);
    return TestKit.allTrue(checks, logger);
}

(:test)
function testFlowSame(logger as Test.Logger) as Boolean {
    return Flows.isSame(["f1", "A", false], ["f1", "B", true])
        && !Flows.isSame(["f1", "A", false], ["f2", "A", false])
        && !Flows.isSame([], ["f1"]);
}


// ---- Groups ----

(:test)
function testGroupParse(logger as Test.Logger) as Boolean {
    var groups = Groups.parse([
        ["g:1", "Lights", "onoff", ["l1", 5, "l2"]],
        ["x:1", "Bad id", "onoff", []],
        ["g:2", "Bad type", "fan", []],
        ["g:3", 7, "dim", "notarray"],
        "junk"
    ]);
    logger.debug("groups: " + groups);
    return groups.size() == 2
        && "g:1".equals(groups[0][Groups.G_ID]) && (groups[0][Groups.G_MEMBERS] as Array).size() == 2
        && "Group".equals(groups[1][Groups.G_NAME]) && (groups[1][Groups.G_MEMBERS] as Array).size() == 0
        && Groups.parse(null).size() == 0
        && Groups.ids(["a", "", 3, "b"]).size() == 2;
}

(:test)
function testGroupMaths(logger as Test.Logger) as Boolean {
    var list = TestKit.sampleGroupList();
    var checks = [] as Array<Boolean>;
    // Missing ("zz") and wrong-type ("b1") members are ignored.
    var lights = ["g:l", "Lights", "onoff", ["l1", "l2", "zz", "b1"]];
    checks.add(Groups.members(lights, list).size() == 2);
    checks.add("2 lights · 1 on".equals(Groups.label(lights, list)));
    checks.add("Lights 1/2 on".equals(Groups.glanceText(lights, list)));
    // Brightness: the average of the members that are on.
    var dims = ["g:d", "Dims", "dim", ["d1", "d2", "l2"]];
    logger.debug("dims: " + Groups.label(dims, list));
    checks.add("On · 60%".equals(Groups.label(dims, list)));
    checks.add("Dims On 60%".equals(Groups.glanceText(dims, list)));
    var blinds = ["g:b", "Blinds", "position", ["b1", "b2"]];
    checks.add("40% open".equals(Groups.label(blinds, list)));
    checks.add("Blinds 40%".equals(Groups.glanceText(blinds, list)));
    var ups = ["g:u", "Ups", "updown", ["u1", "u2"]];
    checks.add("Open or close".equals(Groups.label(ups, list)));
    checks.add("Ups".equals(Groups.glanceText(ups, list)));
    checks.add("Open".equals(Groups.label(["g:u", "Ups", "updown", ["u1"]], list)));
    var gone = ["g:n", "Gone", "onoff", ["zz"]];
    checks.add("Not loaded".equals(Groups.label(gone, list)));
    checks.add("Gone".equals(Groups.glanceText(gone, list)));
    // Off when none is on; the icon entry follows.
    list[0][Devices.VALUE] = false;
    checks.add("Lights Off".equals(Groups.glanceText(lights, list)));
    checks.add(Groups.asEntry(lights, Groups.members(lights, list))[Devices.VALUE] == false);
    list[1][Devices.VALUE] = true;
    list[0][Devices.VALUE] = true;
    checks.add("Lights On".equals(Groups.glanceText(lights, list)));
    checks.add(DeviceIcons.blindLook(Groups.asEntry(blinds, Groups.members(blinds, list))) == DeviceIcons.BLIND_HALF);
    checks.add(Groups.average([] as Array<Array>, Devices.VALUE, false) == null);
    return TestKit.allTrue(checks, logger);
}

(:test)
function testGroupRowsAndExtras(logger as Test.Logger) as Boolean {
    var checks = [] as Array<Boolean>;
    var ids = Groups.loadIds(["l1", "g:a", "b1"], ["d1", "l1", 4]);
    logger.debug("ids: " + ids);
    checks.add(ids.size() == 3 && "l1".equals(ids[0]) && "b1".equals(ids[1]) && "d1".equals(ids[2]));
    // Loaded: l1, b1, d1 (extra). Rows: l1, group a, b1; d1 hidden.
    var list = [
        ["l1", "Lamp", Devices.TOGGLE, "onoff", true],
        ["b1", "Blind", Devices.POSITION, "windowcoverings_set", 0.5],
        ["d1", "Dim", Devices.DIMMER, "onoff", true, 0.3]
    ] as Array<Array>;
    var groups = [["g:a", "Group A", "dim", ["d1"]], ["g:b", "Unstarred", "onoff", []]] as Array<Array>;
    var starred = [groups[0]] as Array<Array>;
    var noFlows = [] as Array<Array>;
    var rows = ListPlan.plan("list", ["l1", "g:a", "b1", "g:zz"], [], noFlows, starred, list, ["d1"]);
    logger.debug("rows: " + rows);
    checks.add(rows.size() == 3 && rows[0][1] == 0 && rows[1][0] == ListPlan.GROUP && rows[2][1] == 1);
    checks.add("g:a".equals((rows[1][1] as Array)[Groups.G_ID]));
    // Without favs: every visible device (and the starred group).
    checks.add(ListPlan.plan("list", ListPlan.orderOr(null, noFlows, null), [], noFlows, starred, list, ["d1"]).size() == 3);
    // Summary and warning count only devices with their own row.
    var visible = Groups.visible(list, ["d1"]);
    checks.add(visible.size() == 2 && "1 on, blind 50%".equals(Devices.summary(visible)));
    checks.add(WarnList.idsFor(visible, null, true).size() == 1);
    // ...unless the warning chose the extra device.
    var chosen = WarnList.idsFor(visible, ["d1"], true);
    checks.add(chosen.size() == 1 && WarnList.statesFor(list, chosen, {})["d1"] == true);
    // Glance lines: a group id shows the group; the summary skips extras.
    var lines = Devices.glanceLinesWith(list, ["g:a", "summary"], groups, ["d1"]);
    logger.debug("lines: " + lines);
    checks.add(lines.size() == 2 && "Group A On 30%".equals(lines[0]) && "1 on, blind 50%".equals(lines[1]));
    checks.add(Devices.glanceLinesWith(list, ["g:zz", "d1"], groups, ["d1"]).size() == 1);
    return TestKit.allTrue(checks, logger);
}

// One pulse for success, two for failure; a group buzzes once.
(:test)
function testBuzz(logger as Test.Logger) as Boolean {
    var checks = [] as Array<Boolean>;
    checks.add(Buzz.pattern(true).size() == 1);
    var fail = Buzz.pattern(false);
    checks.add(fail.size() == 3 && fail[0] == fail[2] && fail[1] > 0);
    checks.add(Buzz.forGroup(0, 0) == null);
    checks.add(Buzz.forGroup(3, 0) == true);
    checks.add(Buzz.forGroup(3, 1) == false);
    checks.add(Buzz.forGroup(1, 1) == false);
    return TestKit.allTrue(checks, logger);
}

(:test)
function testPresenceRow(logger as Test.Logger) as Boolean {
    var checks = [] as Array<Boolean>;
    checks.add("You: Home".equals(Presence.label(true)));
    checks.add("You: Away".equals(Presence.label(false)));
    checks.add("You: Unknown".equals(Presence.label(null)));
    checks.add(Presence.parse(null) == null);
    var p = Presence.parse({"on" => true, "user" => 5});
    checks.add(p != null && p["on"] == true && "".equals(p["user"]));
    // The warning's cached presence after setting user "u" home / away.
    var mine = Presence.warnUpdate("me", "u", "u", false);
    checks.add(mine != null && mine["away"] == true);
    var other = Presence.warnUpdate("me", "x", "u", true);
    checks.add(other != null && other.size() == 0);
    var allHome = Presence.warnUpdate("all", "", "u", true);
    checks.add(allHome != null && allHome["away"] == false);
    checks.add(Presence.warnUpdate("all", "", "u", false) == null);
    var always = Presence.warnUpdate("always", "", "u", false);
    checks.add(always != null && always.size() == 0);
    return TestKit.allTrue(checks, logger);
}

(:test)
function testCompText(logger as Test.Logger) as Boolean {
    var checks = [] as Array<Boolean>;
    checks.add("2".equals(Comp.format("lights", [true, false, true, null])));
    checks.add("0".equals(Comp.format("lights", [])));
    checks.add("On".equals(Comp.format("onoff", [true])));
    checks.add("Off".equals(Comp.format("onoff", [false, null])));
    checks.add("1/2 on".equals(Comp.format("onoff", [true, false])));
    checks.add("--".equals(Comp.format("onoff", [null])));
    // Unknown members don't count: one known and on is "On".
    checks.add("On".equals(Comp.format("onoff", [true, null])));
    checks.add("1/2 on".equals(Comp.format("onoff", [true, false, null])));
    // A device not in the list keeps a plan that reads only it.
    checks.add(CompPlan.onlyReads(["onoff", [["a", "onoff"]], null], "a"));
    checks.add(!CompPlan.onlyReads(["onoff", [["a", "onoff"], ["b", "onoff"]], null], "a"));
    checks.add(!CompPlan.onlyReads(["text", [], "x"], "a"));
    checks.add(!CompPlan.onlyReads(null, "a"));
    // A fetched device's plan carries its id, so a "text" plan counts too.
    checks.add(CompPlan.ownedBy(["text", [], "x", "a"], "a"));
    checks.add(!CompPlan.ownedBy(["text", [], "x", "b"], "a"));
    checks.add(!CompPlan.ownedBy(["text", [], "x"], "a"));
    checks.add(CompPlan.ownedBy(["onoff", [["a", "onoff"]], null], "a"));
    checks.add("Closed".equals(Comp.format("closed", [true])));
    checks.add("40%".equals(Comp.format("pos", [0.4])));
    checks.add("50%".equals(Comp.format("pos", [0.4, 0.6, null])));
    checks.add("Open".equals(Comp.format("updown", ["up", "up"])));
    checks.add("--".equals(Comp.format("updown", ["up", "down"])));
    checks.add("--".equals(Comp.format("updown", ["idle"])));
    checks.add("60%".equals(Comp.format("dim", [true, 0.6])));
    checks.add("Off".equals(Comp.format("dim", [false, 0.6])));
    checks.add("21.5°".equals(Comp.format("temp", [21.5])));
    checks.add("21°".equals(Comp.format("temp", [21])));
    checks.add("--".equals(Comp.format("temp", [null])));
    checks.add("22°".equals(Comp.format("target", [22.0])));
    // Capability values read as text.
    checks.add(Comp.parseText("true") == true);
    checks.add(Comp.parseText("false") == false);
    checks.add("up".equals(Comp.parseText("\"up\"")));
    var n = Comp.parseText("21.5");
    checks.add(n != null && (n as Float) > 21.4 && (n as Float) < 21.6);
    checks.add(Comp.parseText("null") == null);
    var wrapped = Comp.parseText("{\"value\":21.5}");
    checks.add(wrapped != null && (wrapped as Float) > 21.4 && (wrapped as Float) < 21.6);
    checks.add("up".equals(Comp.parseText("{\"value\":\"up\"}")));
    // The background is needed for the warning or a complication to read.
    checks.add(Comp.needsBackground(true, false, 1));
    checks.add(Comp.needsBackground(true, true, 0));
    checks.add(!Comp.needsBackground(true, false, 0));
    checks.add(!Comp.needsBackground(false, true, 3));
    return TestKit.allTrue(checks, logger);
}

(:test)
function testCompPlans(logger as Test.Logger) as Boolean {
    var checks = [] as Array<Boolean>;
    var list = Devices.fromHomey(TestKit.sampleHomeyDevices(), null);
    var none = [] as Array<Array>;
    // Lights: starred lights and plugs (b on, e off); no stars, none chosen: 0.
    var lights = CompPlan.planFor("lights", "", list, none, [], null, true) as Array;
    var vals = CompPlan.valuesFor(lights, list, [], [], {});
    logger.debug("lights: " + lights + " " + vals);
    checks.add((lights[1] as Array).size() == 2 && "1".equals(Comp.format("lights", vals)));
    var empty = CompPlan.planFor("lights", "", list, none, [], null, false) as Array;
    checks.add((empty[1] as Array).size() == 0 && "0".equals(Comp.format("lights", [])));
    // Chosen devices count even when not loaded, with their known state.
    var chosen = CompPlan.planFor("lights", "", list, none, [], ["zz"], false) as Array;
    checks.add("1".equals(Comp.format("lights", CompPlan.valuesFor(chosen, list, [], [], {"zz" => true}))));
    // A device: the blind's position, the dimmer's brightness.
    var blind = CompPlan.planFor("device", "a", list, none, [], null, true) as Array;
    checks.add("40%".equals(Comp.format(blind[0] as String, CompPlan.valuesFor(blind, list, [], [], {}))));
    var lamp = CompPlan.planFor("device", "b", list, none, [], null, true) as Array;
    checks.add("50%".equals(Comp.format(lamp[0] as String, CompPlan.valuesFor(lamp, list, [], [], {}))));
    checks.add(CompPlan.planFor("device", "zz", list, none, [], null, true) == null);
    // A group of on/off members.
    var groups = [["g:x", "Lights", "onoff", ["b", "e"]]] as Array<Array>;
    var group = CompPlan.planFor("device", "g:x", list, groups, [], null, true) as Array;
    checks.add("1/2 on".equals(Comp.format(group[0] as String, CompPlan.valuesFor(group, list, [], [], {}))));
    // Temperature from a sensor; a device not loaded keeps its old value.
    var temp = CompPlan.planFor("temp", "c", list, none, [], null, true) as Array;
    checks.add("21°".equals(Comp.format("temp", CompPlan.valuesFor(temp, list, [], [], {}))));
    var away = CompPlan.planFor("temp", "q", list, none, [], null, true) as Array;
    var old = CompPlan.valuesFor(away, list, [["q", "measure_temperature"]], [19.5], {});
    checks.add("19.5°".equals(Comp.format("temp", old)));
    checks.add(CompPlan.planFor("temp", "", list, none, [], null, true) == null);
    // Settings: absent means lights.
    var c = CompPlan.parse({"show" => "odd", "id" => 3});
    checks.add(c != null && "lights".equals(c["show"]) && "".equals(c["id"]));
    checks.add(CompPlan.parse(null) == null);
    return TestKit.allTrue(checks, logger);
}

// ---- List order and layout ----

(:test)
function testListPlanModes(logger as Test.Logger) as Boolean {
    var checks = [] as Array<Boolean>;
    var list = TestKit.samplePlanList();
    var flows = [["f1", "Night", false], ["f2", "Away", false]] as Array<Array>;
    var groups = [["g:a", "Lights", "onoff", ["l1", "x1"]]] as Array<Array>;
    var hiddenIds = ["x1"];
    // Mixed order; unknown flow, group and device refs are skipped. f2 is
    // not in the order, so it follows it; d1 has no ref, so it comes last.
    var order = ["b1", "f:f1", "g:a", "f:zz", "g:zz", "zz", "l1", "l2"];
    var flat = TestKit.planText(ListPlan.plan("list", order, [], flows, groups, list, hiddenIds));
    logger.debug("list: " + flat);
    checks.add("D:3 F:f1 G:g:a D:0 D:1 F:f2 D:2".equals(flat));
    // An unknown mode is a list too.
    checks.add(flat.equals(TestKit.planText(ListPlan.plan("odd", order, [], flows, groups, list, hiddenIds))));
    // Headings: pinned flows and groups, then rooms in order, then Other
    // (devices in no room, in order order). Missing refs are skipped; a
    // room with nothing loaded is left out; a device in two rooms shows once.
    var rooms = [["Living", ["l2", "zz", "l1"]], ["Empty", ["zz"]], ["Hall", ["l1", "d1"]]];
    var heads = TestKit.planText(ListPlan.plan("headings", order, rooms, flows, groups, list, hiddenIds));
    logger.debug("headings: " + heads);
    checks.add("F:f1 G:g:a F:f2 H:Living D:1 D:0 H:Hall D:2 H:Other D:3".equals(heads));
    var folders = TestKit.planText(ListPlan.plan("folders", order, rooms, flows, groups, list, hiddenIds));
    logger.debug("folders: " + folders);
    // Folders: the flows in one "Flows" row where the first one is.
    checks.add("FS:f1,f2 G:g:a R:Living[1, 0] R:Hall[2] R:Other[3]".equals(folders));
    checks.add("G:g:a FS:f1,f2 R:Living[1, 0] R:Hall[2] R:Other[3]".equals(TestKit.planText(
        ListPlan.plan("folders", ["g:a", "f:f1"], rooms, flows, groups, list, hiddenIds))));
    // No flows: no Flows row.
    checks.add("G:g:a R:Living[1, 0] R:Hall[2] R:Other[3]".equals(TestKit.planText(
        ListPlan.plan("folders", order, rooms, [] as Array<Array>, groups, list, hiddenIds))));
    // Every device in a room: no Other.
    var all = [["All", ["l1", "l2", "d1", "b1"]]];
    checks.add("R:All[0, 1, 2, 3]".equals(TestKit.planText(ListPlan.plan("folders", [], all, [] as Array<Array>,
        [] as Array<Array>, list, hiddenIds))));
    // A hidden group member listed in a room gets no row and isn't counted.
    var withHidden = [["Living", ["x1", "l1", "l2"]]];
    checks.add("R:Living[0, 1] R:Other[2, 3]".equals(TestKit.planText(ListPlan.plan("folders", [], withHidden, [] as Array<Array>,
        [] as Array<Array>, list, hiddenIds))));
    checks.add("H:Living D:0 D:1 H:Other D:2 D:3".equals(TestKit.planText(ListPlan.plan("headings", [], withHidden,
        [] as Array<Array>, [] as Array<Array>, list, hiddenIds))));
    // No order sent: flows first, then the starred order.
    var old = ListPlan.orderOr(null, flows, ["l2", "g:a"]);
    checks.add(old.size() == 4 && "f:f1".equals(old[0]) && "g:a".equals(old[3]));
    checks.add(ListPlan.orderOr(["a"], flows, null).size() == 1);
    return TestKit.allTrue(checks, logger);
}

(:test)
function testListPlanParsingAndLabels(logger as Test.Logger) as Boolean {
    var checks = [] as Array<Boolean>;
    var list = TestKit.samplePlanList();
    checks.add("1 of 3 on".equals(ListPlan.roomLabel(list, [0, 1, 2])));
    checks.add("0 of 1 on".equals(ListPlan.roomLabel(list, [1])));
    checks.add("1 device".equals(ListPlan.roomLabel(list, [3])));
    checks.add("2 devices".equals(ListPlan.roomLabel(list, [3, 3])));
    checks.add(ListPlan.anyOn(list, [1, 0]) && !ListPlan.anyOn(list, [1, 3]));
    // Layout: a bad mode is "list"; bad rooms are dropped or fixed.
    var l = ListPlan.parseLayout({"mode" => "folders", "rooms" => [["Hall", ["a", 3]], "junk", [5, ["b"]], ["x"]]});
    logger.debug("layout: " + l);
    checks.add(l != null && "folders".equals(l["mode"]) && (l["rooms"] as Array).size() == 2);
    var rooms = (l as Dictionary)["rooms"] as Array;
    var hall = rooms[0] as Array;
    checks.add("Hall".equals(hall[0]) && (hall[1] as Array).size() == 1 && "Room".equals((rooms[1] as Array)[0]));
    var odd = ListPlan.parseLayout({"mode" => "grid"});
    checks.add(odd != null && "list".equals(odd["mode"]) && (odd["rooms"] as Array).size() == 0);
    checks.add(ListPlan.parseLayout(null) == null);
    // Order: strings only; empty means absent.
    var o = ListPlan.parseOrder(["a", 1, "g:b", ""]);
    checks.add(o != null && o.size() == 2);
    checks.add(ListPlan.parseOrder([]) == null && ListPlan.parseOrder("x") == null);
    return TestKit.allTrue(checks, logger);
}

(:test)
function testBatteryCount(logger as Test.Logger) as Boolean {
    var checks = [] as Array<Boolean>;
    var list = [
        TestKit.sensorWith({"measure_battery" => {"value" => 9}}),
        TestKit.sensorWith({"alarm_battery" => {"value" => true}, "measure_battery" => {"value" => 80}}),
        TestKit.sensorWith({"measure_battery" => {"value" => 15}}),
        TestKit.sensorWith({"measure_temperature" => {"value" => 20}}),
        ["l1", "Lamp", Devices.TOGGLE, "onoff", true]
    ] as Array<Array>;
    checks.add(Devices.lowBatteryCount(list) == 2);
    checks.add(Devices.lowBatteryCount([] as Array<Array>) == 0);
    var p = CompPlan.planFor("battery", "", list, [] as Array<Array>, [], null, true) as Array;
    logger.debug("battery: " + p);
    checks.add("text".equals(p[0]) && "2".equals(p[2]) && (p[1] as Array).size() == 0);
    checks.add(CompPlan.planFor("battery", "", null, [] as Array<Array>, [], null, true) == null);
    var c = CompPlan.parse({"show" => "battery"});
    checks.add(c != null && "battery".equals(c["show"]));
    // Blinds, thermostats and plugs with a battery count too.
    var blind = Devices.fromDevice({"id" => "b", "name" => "Blind", "capabilitiesObj" => {
        "windowcoverings_set" => {"value" => 0.5}, "measure_battery" => {"value" => 8}}}) as Array;
    var trv = Devices.fromDevice({"id" => "t", "name" => "TRV", "capabilitiesObj" => {
        "target_temperature" => {"value" => 20}, "alarm_battery" => {"value" => true}}}) as Array;
    var plug = Devices.fromDevice({"id" => "p", "name" => "Plug", "capabilitiesObj" => {
        "onoff" => {"value" => true}, "measure_battery" => {"value" => 60}}}) as Array;
    var lamp = Devices.fromDevice({"id" => "l", "name" => "Lamp", "capabilitiesObj" => {
        "onoff" => {"value" => true}, "alarm_battery" => {"value" => true}}}) as Array;
    checks.add(blind[Devices.KIND] == Devices.POSITION && blind[Devices.VALUE] == 0.5);
    checks.add(trv[Devices.KIND] == Devices.THERMO && trv[Devices.CLIMATE] instanceof Array);
    checks.add(plug.size() == 5 && lamp.size() == 7 && lamp[Devices.VALUE] == true);
    checks.add(Devices.lowBatteryCount([blind, trv, plug, lamp] as Array<Array>) == 3);
    return TestKit.allTrue(checks, logger);
}

// A read's reply is ignored when the user changed the device after the
// read was sent, while a change is on its way, or while a toggle is pending.
(:test)
function testSyncStaleRule(logger as Test.Logger) as Boolean {
    var checks = [] as Array<Boolean>;
    checks.add(!Sync.isStale(1000, null, null, false));     // never touched
    checks.add(!Sync.isStale(1000, 900, null, false));      // change before the read
    checks.add(Sync.isStale(1000, 1000, null, false));      // same moment: keep the change
    checks.add(Sync.isStale(1000, 1500, null, false));      // change after the read was sent
    checks.add(Sync.isStale(1000, 900, 1, false));          // a change still on its way
    checks.add(!Sync.isStale(1000, 900, 0, false));
    checks.add(Sync.isStale(1000, null, null, true));       // toggle shown, not yet answered
    return TestKit.allTrue(checks, logger);
}

// The list load reads the rows on screen first, then the rest in the
// phone's order; ids not to load and duplicates are dropped.
(:test)
function testSyncLoadOrder(logger as Test.Logger) as Boolean {
    var checks = [] as Array<Boolean>;
    var all = ["a", "b", "c", "d"];
    var order = Sync.loadOrder(["c", "x", "a", "c", null], all);
    logger.debug("order: " + order);
    checks.add(order.toString().equals(["c", "a", "b", "d"].toString()));
    checks.add(Sync.loadOrder([], all).toString().equals(all.toString()));
    checks.add(Sync.loadOrder(["a"], []).size() == 0);
    // Ids are compared by text, not by object (they come from different places).
    var built = "x" + "y";
    checks.add(Sync.loadOrder([built, "z"], ["z", "xy"]).toString().equals(["xy", "z"].toString()));
    // Without a saved list: the phone's order (flows and groups skipped).
    var first = ListPlan.orderOr(["f:1", "g:x", "d", "b"], [] as Array<Array>, null);
    checks.add(Sync.loadOrder(first, all).toString().equals(["d", "b", "a", "c"].toString()));
    return TestKit.allTrue(checks, logger);
}

// Due refreshes come out of the table when their time comes; the timer
// waits for the first one (or the retry after "queue full").
(:test)
function testSyncDueTimes(logger as Test.Logger) as Boolean {
    var checks = [] as Array<Boolean>;
    var due = {"a" => 1000, "b" => 3000};
    checks.add(Sync.nextDelay(due, null, 0) == 1000);
    checks.add(Sync.nextDelay(due, 500, 0) == 500);
    checks.add(Sync.nextDelay(due, null, 990) == 50);   // never shorter than 50 ms
    checks.add(Sync.nextDelay({}, null, 0) == null);
    checks.add(Sync.takeDue(due, 500).size() == 0 && due.size() == 2);
    var taken = Sync.takeDue(due, 1000);
    checks.add(taken.size() == 1 && "a".equals(taken[0]) && due.size() == 1 && due.hasKey("b"));
    return TestKit.allTrue(checks, logger);
}

// After a change the device is read again later; a new change before that
// pushes it back, a refused change reads nothing.
(:test)
function testRefreshScheduling(logger as Test.Logger) as Boolean {
    var checks = [] as Array<Boolean>;
    var engine = new SyncEngine();
    engine.begin("t");
    checks.add(!engine.isDue("t"));
    engine.end("t", true);
    checks.add(engine.isDue("t"));
    engine.begin("t");                  // changed again before the refresh
    checks.add(!engine.isDue("t") && engine.writes() == 1);
    engine.end("t", false);             // refused, but a refresh was waiting: kept
    checks.add(engine.isDue("t") && engine.writes() == 0);
    engine.stop();
    engine.begin("t");
    engine.end("t", false);             // refused, nothing waiting: nothing to read
    checks.add(!engine.isDue("t"));
    engine.begin("a");
    engine.begin("a");
    engine.end("a", true);
    engine.end("a", true);
    checks.add(engine.isDue("a"));
    engine.stop();
    checks.add(!engine.isDue("a"));
    Net.idle = null;
    Net.full = null;
    return TestKit.allTrue(checks, logger);
}

// Reads keep a slot free for the user's changes; a change's refresh also
// follows a failed change when one was waiting; the timer takes the
// earlier of two waits.
(:test)
function testSyncSlotsAndWaits(logger as Test.Logger) as Boolean {
    var checks = [] as Array<Boolean>;
    checks.add(Sync.canRead(0, 1, 0, false));
    checks.add(Sync.canRead(1, 2, 0, false));
    checks.add(!Sync.canRead(2, 2, 0, false));      // limit reached
    checks.add(!Sync.canRead(0, 2, 1, false));      // a change on its way
    checks.add(!Sync.canRead(0, 2, 0, true));       // waiting after "queue full"
    checks.add(Sync.refreshAfter(true, false) && Sync.refreshAfter(false, true) && !Sync.refreshAfter(false, false));
    checks.add(Sync.earlier(null, null) == null && Sync.earlier(5, null) == 5 && Sync.earlier(null, 7) == 7);
    checks.add(Sync.earlier(5, 7) == 5 && Sync.earlier(9, 7) == 7);
    // "Queue full" on a change: sent again by Sync, not reported at once.
    checks.add(Sync.WRITE_RETRY_DELAY >= 500 && Sync.WRITE_RETRY_DELAY <= 1000);
    return TestKit.allTrue(checks, logger);
}

// A rebuild keeps the row last tapped: device rows by device id (their
// index changes), Flows by id, others by their own id.
(:test)
function testRowKeys(logger as Test.Logger) as Boolean {
    var checks = [] as Array<Boolean>;
    var list = [["a", "A", Devices.TOGGLE, "onoff", true], ["b", "B", Devices.TOGGLE, "onoff", false]] as Array<Array>;
    checks.add("b".equals(DeviceMenu.rowKey(1, list)));
    checks.add(DeviceMenu.rowKey(5, list) == null);
    checks.add("f:x".equals(DeviceMenu.rowKey(["x", "Flow", false], list)));
    checks.add("g:1".equals(DeviceMenu.rowKey("g:1", list)));
    checks.add(DeviceMenu.rowKey(:refresh, list) == :refresh);
    // Nothing shown yet: nothing to save.
    checks.add(DeviceMenu.shown != null || DeviceMenu.newest() == null);
    return TestKit.allTrue(checks, logger);
}

// The load's list: devices on screen keep their entry (same array), new
// ones get theirs, gone ones are left out; and when the rows still fit.
(:test)
function testSyncCompose(logger as Test.Logger) as Boolean {
    var checks = [] as Array<Boolean>;
    var lamp = ["l", "Lamp", Devices.TOGGLE, "onoff", true];
    var gone = ["g", "Gone", Devices.TOGGLE, "onoff", false];
    var shown = [lamp, gone] as Array<Array>;
    var fresh = {
        "l" => ["l", "Lamp", Devices.TOGGLE, "onoff", false],
        "n" => ["n", "New", Devices.TOGGLE, "onoff", true]
    };
    var list = Sync.compose(["n", "l", "g"], fresh, shown);
    checks.add(list.size() == 2 && "n".equals(list[0][Devices.ID]) && list[1] == lamp);
    checks.add(!Sync.sameIds(list, shown));
    checks.add(Sync.sameIds(Sync.compose(["l", "g"], {"l" => lamp, "g" => gone}, shown), shown));
    checks.add(!Sync.sameIds([gone, lamp] as Array<Array>, shown));
    // Result codes: a stop error wins; all missing is a failure; else 200.
    checks.add(Sync.loadCode(-104, 3, 0, 5, 404) == -104);
    checks.add(Sync.loadCode(null, 0, 4, 4, 404) == 404);
    checks.add(Sync.loadCode(null, 0, 3, 4, 404) == 200);
    checks.add(Sync.loadCode(null, 2, 2, 4, 404) == 200);
    checks.add(Sync.loadCode(null, 0, 0, 0, 404) == 200);
    return TestKit.allTrue(checks, logger);
}

// A fresh read is copied into the entry on screen, keeping the array.
(:test)
function testCopyInto(logger as Test.Logger) as Boolean {
    var checks = [] as Array<Boolean>;
    var aircon = TestKit.sampleAircon();
    var entry = aircon;
    var fresh = aircon.slice(0, null);
    fresh[Devices.VALUE] = 25;
    fresh.add(true);    // battery now low
    Devices.copyInto(entry, fresh);
    checks.add(entry == aircon && entry[Devices.VALUE] == 25 && entry.size() == 7 && entry[Devices.BATT_LOW] == true);
    Devices.copyInto(entry, ["t", "Aircon", Devices.TOGGLE, "onoff", true]);
    checks.add(entry.size() == 7 && entry[Devices.KIND] == Devices.TOGGLE && entry[5] == null && entry[6] == null);
    checks.add("On".equals(DeviceMenu.subLabel(entry)) && Devices.lowBatteryCount([entry] as Array<Array>) == 0);
    return TestKit.allTrue(checks, logger);
}

// "Queue full" is the watch's own queue: the address stays. Presence read
// within 5 minutes counts as fresh.
(:test)
function testQueueFullAndFreshPresence(logger as Test.Logger) as Boolean {
    var checks = [] as Array<Boolean>;
    checks.add(!Net.shouldTryOtherAddress(Communications.BLE_QUEUE_FULL));
    checks.add(!Net.shouldTryOtherAddress(Communications.BLE_CONNECTION_UNAVAILABLE));
    checks.add(Net.shouldTryOtherAddress(Communications.NETWORK_REQUEST_TIMED_OUT));
    checks.add(!Net.shouldTryOtherAddress(200));
    checks.add(Presence.ageFresh(1000, 1100));
    checks.add(!Presence.ageFresh(1000, 1300));
    checks.add(!Presence.ageFresh(1000, 900));
    checks.add(!Presence.ageFresh(null, 1000));
    return TestKit.allTrue(checks, logger);
}

// Helpers for the tests, kept out of release builds by (:test).
(:test)
module TestKit {

    function sampleHomeyDevices() as Dictionary {
        return {
            "b" => {"id" => "b", "name" => "bedroom lamp", "capabilitiesObj" => {
                "onoff" => {"value" => true}, "dim" => {"value" => 0.5}}},
            "a" => {"id" => "a", "name" => "Attic blind", "capabilitiesObj" => {
                "windowcoverings_set" => {"value" => 0.4}, "onoff" => {"value" => false}}},
            "c" => {"id" => "c", "name" => "Thermometer", "capabilitiesObj" => {
                "measure_temperature" => {"value" => 21}}},
            "d" => {"id" => "d", "name" => "Curtain", "capabilitiesObj" => {
                "windowcoverings_state" => {"value" => "idle"}}},
            "e" => {"id" => "e", "name" => "Plug", "capabilitiesObj" => {
                "onoff" => {"value" => false}}}
        };
    }

    function sampleAircon() as Array {
        return Devices.fromDevice({"id" => "t", "name" => "Aircon", "capabilitiesObj" => {
            "target_temperature" => {"value" => 22, "step" => 1},
            "thermostat_mode" => {"type" => "enum", "value" => "cool", "values" => [
                {"id" => "cool", "title" => "Cool"}]}}}) as Array;
    }

    function blindAt(position) as Array {
        return ["b", "Blind", Devices.POSITION, "windowcoverings_set", position];
    }

    function sensorWith(caps as Dictionary) as Array {
        return Devices.fromDevice({"id" => "s", "name" => "Sensor", "capabilitiesObj" => caps}) as Array;
    }

    // An air conditioner in the given mode, with power true/false or no onoff (null).
    function airconWith(mode as String, power) as Array {
        var caps = {
            "target_temperature" => {"value" => 22, "step" => 1},
            "thermostat_mode" => {"type" => "enum", "value" => mode, "values" => [{"id" => mode, "title" => mode}]}};
        if (power != null) {
            caps["onoff"] = {"value" => power};
        }
        return Devices.fromDevice({"id" => "t", "name" => "Aircon", "capabilitiesObj" => caps}) as Array;
    }

    // Each check on its own: long && chains with these types make the compiler
    // run out of memory.
    function allTrue(checks as Array<Boolean>, logger as Test.Logger) as Boolean {
        for (var i = 0; i < checks.size(); i++) {
            if (!checks[i]) {
                logger.debug("check " + i + " failed");
                return false;
            }
        }
        return true;
    }

    function missingCount(have as Array, need as Array<String>) as Number {
        return Permissions.missing(have, need).size();
    }

    function sampleGroupList() as Array<Array> {
        return [
            ["l1", "Lamp 1", Devices.TOGGLE, "onoff", true],
            ["l2", "Lamp 2", Devices.DIMMER, "onoff", false, 0.2],
            ["d1", "Dim 1", Devices.DIMMER, "onoff", true, 0.4],
            ["d2", "Dim 2", Devices.DIMMER, "onoff", true, 0.8],
            ["b1", "Blind 1", Devices.POSITION, "windowcoverings_set", 0.2],
            ["b2", "Blind 2", Devices.POSITION, "windowcoverings_set", 0.6],
            ["u1", "Up 1", Devices.UPDOWN, "windowcoverings_state", "up"],
            ["u2", "Up 2", Devices.UPDOWN, "windowcoverings_state", "down"]
        ] as Array<Array>;
    }

    function samplePlanList() as Array<Array> {
        return [
            ["l1", "Lamp", Devices.TOGGLE, "onoff", true],
            ["l2", "Plug", Devices.TOGGLE, "onoff", false],
            ["d1", "Dim", Devices.DIMMER, "onoff", false, 0.3],
            ["b1", "Blind", Devices.POSITION, "windowcoverings_set", 0.5],
            ["x1", "Extra", Devices.DIMMER, "onoff", true, 0.5]
        ] as Array<Array>;
    }

    // The kinds and values of a plan, as text, e.g. "F:f1 G:g:a D:0".
    function planText(rows as Array<Array>) as String {
        var text = "";
        for (var i = 0; i < rows.size(); i++) {
            var kind = rows[i][0];
            var v = rows[i][1];
            if (kind == ListPlan.FLOW) {
                text += "F:" + (v as Array)[Flows.F_ID];
            } else if (kind == ListPlan.GROUP) {
                text += "G:" + (v as Array)[Groups.G_ID];
            } else if (kind == ListPlan.FLOWS) {
                text += "FS:";
                for (var k = 0; k < (v as Array).size(); k++) {
                    text += (k > 0 ? "," : "") + ((v as Array)[k] as Array)[Flows.F_ID];
                }
            } else if (kind == ListPlan.HEAD) {
                text += "H:" + v;
            } else if (kind == ListPlan.ROOM) {
                text += "R:" + (v as Array)[0] + (v as Array)[1];
            } else {
                text += "D:" + v;
            }
            text += i + 1 < rows.size() ? " " : "";
        }
        return text;
    }
}

// Collects a read's answers, for the tests.
(:test)
class TestAnswers {
    var codes as Array<Number> = [] as Array<Number>;

    function initialize() {
    }

    function onResponse(code as Number, data) as Void {
        codes.add(code);
    }
}

// The first read asks both addresses: the first good answer counts, once,
// and its address is remembered; changes wait for it; an error from one
// address waits for the other.
(:test)
function testFirstReadTakesTheFasterAddress(logger as Test.Logger) as Boolean {
    var checks = [] as Array<Boolean>;
    var savedIndex = Net.preferredIndex();
    var savedConfirmed = Net.confirmed;
    var savedOpen = Net.open;
    var savedIdle = Net.idle;
    Net.idle = null;
    Net.open = 0;
    Net.loose = 0;

    // Away: the cloud answers, the local address gives up much later.
    Net.confirmed = false;
    var got = new TestAnswers();
    var read = new FirstRead("/x", got.method(:onResponse));
    read.begin(2);
    checks.add(Net.open == 1 && Net.hold != null);
    read.onLeg(1, 200, {});
    checks.add(got.codes.size() == 1 && got.codes[0] == 200);
    checks.add(Net.preferredIndex() == 1 && Net.confirmed);
    checks.add(Net.open == 0 && Net.hold == null && Net.loose == 1);
    read.onLeg(0, Communications.NETWORK_REQUEST_TIMED_OUT, null);
    checks.add(got.codes.size() == 1 && Net.preferredIndex() == 1 && Net.loose == 0);

    // Home without internet: the cloud's error comes first, local answers.
    Net.confirmed = false;
    got = new TestAnswers();
    read = new FirstRead("/x", got.method(:onResponse));
    read.begin(2);
    read.onLeg(1, 502, null);
    checks.add(got.codes.size() == 0 && !Net.confirmed);
    read.onLeg(0, 200, {});
    checks.add(got.codes.size() == 1 && got.codes[0] == 200 && Net.preferredIndex() == 0 && Net.loose == 0);

    // Neither address: one error, nothing remembered, changes no longer held.
    Net.confirmed = false;
    got = new TestAnswers();
    read = new FirstRead("/x", got.method(:onResponse));
    read.begin(2);
    read.onLeg(0, Communications.BLE_CONNECTION_UNAVAILABLE, null);
    read.onLeg(1, Communications.BLE_CONNECTION_UNAVAILABLE, null);
    checks.add(got.codes.size() == 1 && got.codes[0] == Communications.BLE_CONNECTION_UNAVAILABLE);
    checks.add(!Net.confirmed && Net.hold == null && Net.flush == null && Net.open == 0);

    // A refused key is refused at both addresses: no waiting. A server error
    // is an answer, but the next read asks both again. Old settings' answers
    // don't count.
    checks.add(Race.won(401) && Race.won(403) && !Race.won(404) && !Race.won(502));
    Net.confirmed = false;
    Net.answered(1, 502, Net.setup);
    checks.add(!Net.confirmed && Net.preferredIndex() == 1);
    Net.answered(0, 200, Net.setup - 1);
    checks.add(!Net.confirmed && Net.preferredIndex() == 1);
    Net.answered(0, 200, Net.setup);
    checks.add(Net.confirmed && Net.preferredIndex() == 0);

    checks.add(Race.saysMore(401, -300) && !Race.saysMore(-300, 401) && !Race.saysMore(404, 401));
    checks.add(Race.saysMore(Communications.BLE_QUEUE_FULL, -300) && !Race.saysMore(-300, Communications.BLE_QUEUE_FULL));

    Net.setPreferredIndex(savedIndex);
    Net.confirmed = savedConfirmed;
    Net.open = savedOpen;
    Net.idle = savedIdle;
    return TestKit.allTrue(checks, logger);
}

// A thermostat's refresh is followed by one more, and stop forgets both.
(:test)
function testThermostatIsReadTwice(logger as Test.Logger) as Boolean {
    var checks = [] as Array<Boolean>;
    var twice = {"t" => true};
    var due = {"t" => 1000, "a" => 1000};
    Sync.dueAgain(due, twice, Sync.takeDue(due, 1000), 1000);
    checks.add(due.size() == 1 && due["t"] == 1000 + Sync.SECOND_DELAY && twice.size() == 0);
    Sync.dueAgain(due, twice, Sync.takeDue(due, 9000), 9000);
    checks.add(due.size() == 0);
    return TestKit.allTrue(checks, logger);
}
