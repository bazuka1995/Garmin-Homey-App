import Toybox.Application;
import Toybox.Graphics;
import Toybox.Lang;
import Toybox.WatchUi;

// The device list, using the watch's own menu style. At the top: your
// home/away state (see Presence), a warning row if the key lacks
// permissions, then one if lights are left on (see Warn). Then the starred
// Flows (tap to run), groups and devices in the phone's order and layout
// (see ListPlan): one list, rooms under headings, or room folders that
// open a screen of their own. A group opens a screen with an "All" row
// and each member.
// The devices:
//   lights, plugs, switches  -> on/off toggle
//   blinds with a position   -> opens the position screen
//   blinds with only up/down -> Open / Close
//   thermostats              -> power, temperature, mode and fan
//   dimmable lights          -> opens the brightness screen
//   sensors                  -> read only; a tap shows every reading
//   groups (see Groups)      -> the same, for all members at once
// Every device row is an IconMenuItem with a coloured DeviceIcon. On/off
// devices are toggled by selecting the row (the icon and "On"/"Off" show the
// state), because a ToggleMenuItem can't show an icon beside the row.
module DeviceMenu {

    // The list on display, so the lights-on row can follow new results.
    var shown as WatchUi.Menu2? = null;
    // The device list the rows were built from. A device row's id is its
    // index in it.
    var shownList as Array<Array> = [] as Array<Array>;
    // The groups the rows were built from (a group row's id is its id).
    var shownGroups as Array<Array> = [] as Array<Array>;
    // Room folders on display: [name, [indexes]]. A folder row's id is
    // "r:" + its index here.
    var rooms as Array<Array> = [] as Array<Array>;
    // Every menu open, the list first: [menu, group or null]. Room and
    // group screens are added when opened and taken off on BACK.
    var screens as Array<Array> = [] as Array<Array>;
    // Device ids in the order their rows show (group members and folder
    // contents where the group or folder is), so the load reads them first.
    var shownOrder as Array = [];
    // The list's title text: "Homey", "Updating" while it loads, "Saved"
    // when Homey couldn't be reached.
    var titleText as String = "Homey";
    // A newer list whose rows couldn't be built because another screen was
    // over the list; built when the list is back on screen.
    var pendingList as Array<Array>? = null;
    // True while the list is on screen (DeviceList.onShow / onHide).
    var visible as Boolean = false;
    // The last row tapped on the list: a device's id for device rows, else
    // the row's id ("f:" + id for Flows), so a rebuild can keep it in view.
    var focusKey = null;

    // Rebuilds the list from list (the rows on screen go back to the row
    // last tapped).
    function show(list as Array<Array>, title as String) as Void {
        var view = build(list, title);
        WatchUi.switchToView(view[0], view[1], WatchUi.SLIDE_IMMEDIATE);
    }

    // The list to save: one waiting to be shown, else the one on screen
    // (null before any list is shown).
    function newest() as Array<Array>? {
        var p = pendingList;
        if (p != null) {
            return p;
        }
        return shown != null ? shownList : null;
    }

    // Rebuild with list now if the list is on top, else once it is back.
    function rebuildWith(list as Array<Array>) as Void {
        if (isOnTop()) {
            show(list, titleText);
        } else {
            pendingList = list;
        }
    }

    // The list came back on screen, or a screen over it closed.
    function backOnTop() as Void {
        if (pendingList != null) {
            Sync.get().rebuildSoon();
        }
    }

    function rebuildIfPending() as Void {
        var list = pendingList;
        if (list != null && isOnTop()) {
            show(list, titleText);
        }
    }

    // The key of a row: see focusKey.
    function rowKey(id, list as Array<Array>) {
        if (id instanceof Number) {
            return id >= 0 && id < list.size() ? list[id][Devices.ID] : null;
        } else if (id instanceof Array) {
            return "f:" + id[Flows.F_ID];
        }
        return id;
    }

    // The index of the row with this key in menu, or -1.
    function rowIndex(menu as WatchUi.Menu2, key, list as Array<Array>) as Number {
        if (key == null) {
            return -1;
        }
        for (var i = 0; i < 200; i++) {
            var item = menu.getItem(i);
            if (item == null) {
                break;
            }
            var k = rowKey(item.getId(), list);
            if (k != null && (k instanceof String ? k.equals(key) : k == key)) {
                return i;
            }
        }
        return -1;
    }

    // The list and its delegate, for show or as the app's first screen.
    function build(list as Array<Array>, title as String) as [WatchUi.Menu2, DeviceMenuDelegate] {
        titleText = title;
        pendingList = null;
        visible = false;
        var menu = new DeviceList({:title => new LinkTitle(title)});
        applyTheme(menu);
        // Home/away first, if the phone turned it on (see Presence).
        if (Presence.userId() != null) {
            menu.addItem(new WatchUi.IconMenuItem(Presence.label(Presence.shownHome()), Presence.subLabel(),
                :presence, new HouseIcon(), null));
        }
        // A key without the permissions the watch needs: say so.
        var missing = Permissions.storedMissing();
        if (missing.size() > 0) {
            menu.addItem(new WatchUi.IconMenuItem("Key missing permissions", Permissions.joinNames(missing),
                :perms, new WarningIcon(), null));
        }
        // Lights left on (see Warn).
        var warnLine = Application.Storage.getValue("warnLine");
        if (warnLine instanceof String) {
            menu.addItem(new WatchUi.IconMenuItem(warnLine, warnWhy(), :warn, new WarningIcon(), null));
        }
        shown = menu;
        shownList = list;
        shownGroups = Groups.stored();
        rooms = [] as Array<Array>;
        screens = [[menu, null]] as Array<Array>;
        // Flows, groups and devices (see ListPlan). A flow row's id is the
        // flow itself, a group row's the group id ("g:...").
        var flows = Flows.load();
        var rows = ListPlan.plan(ListPlan.mode(),
            ListPlan.orderOr(Application.Storage.getValue("order"), flows, Devices.favourites()),
            ListPlan.rooms(), flows, shownGroups, list, Groups.extraIds());
        var things = 0;
        var order = [];
        for (var i = 0; i < rows.size(); i++) {
            var kind = rows[i][0];
            var value = rows[i][1];
            if (kind == ListPlan.DEVICE) {
                menu.addItem(deviceItem(value as Number));
                order.add(list[value as Number][Devices.ID]);
                things++;
            } else if (kind == ListPlan.GROUP) {
                var group = value as Array;
                order.addAll(group[Groups.G_MEMBERS] as Array);
                menu.addItem(new WatchUi.IconMenuItem(group[Groups.G_NAME] as String, Groups.label(group, list),
                    group[Groups.G_ID], new GroupIcon(group, list), null));
                things++;
            } else if (kind == ListPlan.FLOW) {
                var flow = value as Array;
                var starting = Flows.starting.hasKey(flow[Flows.F_ID]);
                menu.addItem(new WatchUi.IconMenuItem(flow[Flows.F_NAME] as String, starting ? "Starting..." : "Run",
                    flow, new FlowIcon(), null));
            } else if (kind == ListPlan.HEAD) {
                menu.addItem(new WatchUi.IconMenuItem((value as String).toUpper(), null, :head, new HeadingIcon(), null));
            } else {
                var room = value as Array;
                rooms.add(room);
                var idxs = room[1] as Array;
                for (var k = 0; k < idxs.size(); k++) {
                    order.add(list[idxs[k] as Number][Devices.ID]);
                }
                menu.addItem(new WatchUi.IconMenuItem(room[0] as String, ListPlan.roomLabel(list, room[1] as Array),
                    "r:" + (rooms.size() - 1), new FolderIcon(list, room[1] as Array), null));
                things++;
            }
        }
        if (things == 0) {
            menu.addItem(new WatchUi.MenuItem("No devices", "Nothing to switch", :none, null));
        }
        menu.addItem(new WatchUi.MenuItem("Refresh", null, :refresh, null));
        shownOrder = order;
        // A rebuild keeps the row last tapped in view.
        var focus = rowIndex(menu, focusKey, list);
        if (focus >= 0) {
            menu.setFocus(focus);
        }
        return [menu, new DeviceMenuDelegate(list, null, null)];
    }

    // The list's title: "Updating" while devices load, then "Homey" (or
    // "Saved" when Homey couldn't be reached).
    function setTitle(text as String) as Void {
        titleText = text;
        var menu = shown;
        if (menu != null) {
            menu.setTitle(new LinkTitle(text));
            WatchUi.requestUpdate();
        }
    }

    // The list itself is on screen (no room, group or other screen over it):
    // by the list's own onShow / onHide, or else by the view on top being
    // the list (in case a watch doesn't call them on menus).
    function isOnTop() as Boolean {
        var menu = shown;
        if (menu == null || screens.size() != 1) {
            return false;
        }
        return visible || WatchUi.getCurrentView()[0] == menu;
    }

    // Brings the "Key missing permissions" row up to date after a check.
    // A row that must appear needs the list rebuilt (rows only add at the
    // end), done if the list is on screen, else when it is back on screen.
    function refreshPerms() as Void {
        var menu = shown;
        if (menu == null) {
            return;
        }
        var missing = Permissions.storedMissing();
        var index = menu.findItemById(:perms);
        if (missing.size() > 0) {
            var item = index >= 0 ? menu.getItem(index) : null;
            if (item != null) {
                item.setSubLabel(Permissions.joinNames(missing));
            } else {
                var p = pendingList;
                rebuildWith(p != null ? p : shownList);
                return;
            }
        } else if (index >= 0) {
            menu.deleteItem(index);
        }
        WatchUi.requestUpdate();
    }

    function deviceItem(index as Number) as WatchUi.MenuItem {
        var entry = shownList[index];
        return new WatchUi.IconMenuItem(entry[Devices.NAME] as String, subLabel(entry), index,
            new DeviceIcon(entry), null);
    }

    // A room folder's screen: the room's devices, as in the list.
    function openRoom(index as Number) as Void {
        if (index < 0 || index >= rooms.size()) {
            return;
        }
        var room = rooms[index];
        var menu = new WatchUi.Menu2({:title => room[0] as String});
        applyTheme(menu);
        var idxs = room[1] as Array;
        for (var i = 0; i < idxs.size(); i++) {
            menu.addItem(deviceItem(idxs[i] as Number));
        }
        pushScreen(menu, null);
    }

    // A group's screen: "All lights" / "All blinds" for the whole group,
    // then each loaded member.
    function openGroup(group as Array) as Void {
        var list = shownList;
        var menu = new WatchUi.Menu2({:title => group[Groups.G_NAME] as String});
        applyTheme(menu);
        menu.addItem(new WatchUi.IconMenuItem(Groups.allName(group), Groups.allLabel(group, list), :all,
            new GroupIcon(group, list), null));
        var members = Groups.members(group, list);
        for (var i = 0; i < members.size(); i++) {
            var index = list.indexOf(members[i]);
            if (index >= 0) {
                menu.addItem(deviceItem(index));
            }
        }
        pushScreen(menu, group);
    }

    function pushScreen(menu as WatchUi.Menu2, group as Array?) as Void {
        screens.add([menu, group]);
        WatchUi.pushView(menu, new DeviceMenuDelegate(shownList, group, menu), WatchUi.SLIDE_LEFT);
    }

    // BACK on a room or group screen.
    function closeScreen(menu as WatchUi.Menu2) as Void {
        for (var i = screens.size() - 1; i > 0; i--) {
            if (screens[i][0] == menu) {
                screens = screens.slice(0, i);
                break;
            }
        }
        backOnTop();
    }

    // The row's second line, e.g. "On", "40% open", "22° · Cool".
    function subLabel(entry as Array) as String {
        var kind = entry[Devices.KIND];
        if (kind == Devices.TOGGLE) {
            return Devices.shortStatus(entry);
        } else if (kind == Devices.POSITION) {
            return Devices.positionLabel(entry[Devices.VALUE]);
        } else if (kind == Devices.THERMO) {
            return Devices.thermoLabel(entry);
        } else if (kind == Devices.DIMMER) {
            return Devices.dimmerLabel(entry, " · ");
        } else if (kind == Devices.SENSOR) {
            return Devices.sensorLabel(entry);
        }
        return Devices.stateLabel(entry[Devices.VALUE]);
    }

    function warnWhy() as String? {
        var why = Application.Storage.getValue("warnWhy");
        return why instanceof String && why.length() > 0 ? why : null;
    }

    // Brings the lights-on row up to date: new text, or gone when the
    // warning stopped. A warning that starts shows on the next open.
    function refreshWarning() as Void {
        var menu = shown;
        if (menu == null) {
            return;
        }
        var index = menu.findItemById(:warn);
        if (index < 0) {
            return;
        }
        var line = Application.Storage.getValue("warnLine");
        if (line instanceof String) {
            var item = menu.getItem(index);
            if (item != null) {
                item.setLabel(line);
                item.setSubLabel(warnWhy());
            }
        } else {
            menu.deleteItem(index);
        }
        WatchUi.requestUpdate();
    }

    // Brings the home/away row up to date.
    function refreshPresence() as Void {
        var menu = shown;
        if (menu == null) {
            return;
        }
        var index = menu.findItemById(:presence);
        var item = index >= 0 ? menu.getItem(index) : null;
        if (item != null) {
            item.setLabel(Presence.label(Presence.shownHome()));
            item.setSubLabel(Presence.subLabel());
            redrawIcon(item);
        }
        WatchUi.requestUpdate();
    }

    // Shows the entry's current state in its rows on every open screen: the
    // text, and the icon (which draws from the entry; setting it again makes
    // the menu redraw it). Group, "All" and folder rows follow too, as the
    // device may be in them. item: a row of the entry's own, or null.
    function refreshRow(item as WatchUi.MenuItem?, entry as Array) as Void {
        if (item != null) {
            item.setSubLabel(subLabel(entry));
            redrawIcon(item);
        }
        refreshScreens(shownList.indexOf(entry));
        WatchUi.requestUpdate();
    }

    // Every group, "All" and folder row on the open screens, and the rows
    // of the device at index (-1: none).
    function refreshScreens(index as Number) as Void {
        var list = shownList;
        for (var s = 0; s < screens.size(); s++) {
            var menu = screens[s][0] as WatchUi.Menu2;
            var group = screens[s][1] as Array?;
            for (var i = 0; i < 200; i++) {
                var item = menu.getItem(i);
                if (item == null) {
                    break;
                }
                var id = item.getId();
                var text = null;
                if (id instanceof Number) {
                    if (id != index || index < 0) {
                        continue;
                    }
                    text = subLabel(list[index]);
                } else if (id instanceof String && Groups.isGroupId(id)) {
                    var g = Groups.find(shownGroups, id);
                    if (g == null) {
                        continue;
                    }
                    text = Groups.label(g, list);
                } else if (id instanceof String && id.find("r:") == 0) {
                    var n = id.substring(2, id.length());
                    var r = n != null ? n.toNumber() : null;
                    if (r == null || r < 0 || r >= rooms.size()) {
                        continue;
                    }
                    text = ListPlan.roomLabel(list, rooms[r][1] as Array);
                } else if (id == :all && group != null) {
                    text = Groups.allLabel(group, list);
                } else {
                    continue;
                }
                item.setSubLabel(text);
                redrawIcon(item);
            }
        }
    }

    // After a group change: every open row that can show it.
    function refreshGroups() as Void {
        refreshScreens(-1);
        WatchUi.requestUpdate();
    }

    function redrawIcon(item as WatchUi.MenuItem) as Void {
        if (item instanceof WatchUi.IconMenuItem) {
            var icon = (item as WatchUi.IconMenuItem).getIcon();
            (item as WatchUi.IconMenuItem).setIcon(icon);
        }
    }

    // Menu highlight in the colour the phone sent, on watches with menu
    // themes. Without a colour from the phone the watch's own theme stays.
    function applyTheme(menu as WatchUi.Menu2) as Void {
        if (Application.Storage.getValue("accent") instanceof Number && menu has :setTheme) {
            menu.setTheme(menuTheme(Accent.colour()));
        }
    }

    // The menu theme nearest to a colour, by hue. Greys get the default.
    function menuTheme(rgb as Number) as WatchUi.MenuTheme {
        var r = (rgb >> 16) & 0xFF;
        var g = (rgb >> 8) & 0xFF;
        var b = rgb & 0xFF;
        var max = r > g ? (r > b ? r : b) : (g > b ? g : b);
        var min = r < g ? (r < b ? r : b) : (g < b ? g : b);
        var d = max - min;
        if (max == 0 || d * 100 / max < 25 || max < 0x30) {
            return WatchUi.MENU_THEME_DEFAULT;
        }
        var hue;
        if (max == r) {
            hue = 60 * (g - b) / d;
        } else if (max == g) {
            hue = 120 + 60 * (b - r) / d;
        } else {
            hue = 240 + 60 * (r - g) / d;
        }
        if (hue < 0) {
            hue += 360;
        }
        if (hue < 15 || hue >= 345) {
            return WatchUi.MENU_THEME_RED;
        } else if (hue < 40) {
            return WatchUi.MENU_THEME_ORANGE;
        } else if (hue < 65) {
            return WatchUi.MENU_THEME_YELLOW;
        } else if (hue < 90) {
            return WatchUi.MENU_THEME_GREEN_YELLOW;
        } else if (hue < 160) {
            return WatchUi.MENU_THEME_GREEN;
        } else if (hue < 200) {
            return WatchUi.MENU_THEME_CYAN;
        } else if (hue < 255) {
            return WatchUi.MENU_THEME_BLUE;
        } else if (hue < 290) {
            return WatchUi.MENU_THEME_PURPLE;
        }
        return WatchUi.MENU_THEME_PINK;
    }
}

// The device list's menu: knows when it is on screen, so a rebuild that had
// to wait (see DeviceMenu.pendingList) happens when the list comes back.
class DeviceList extends WatchUi.Menu2 {

    function initialize(options) {
        Menu2.initialize(options);
    }

    function onShow() as Void {
        Menu2.onShow();
        if (DeviceMenu.shown == self) {
            DeviceMenu.visible = true;
            DeviceMenu.backOnTop();
        }
    }

    function onHide() as Void {
        Menu2.onHide();
        if (DeviceMenu.shown == self) {
            DeviceMenu.visible = false;
        }
    }
}

// Menu title: the text with the connection icon after it.
class LinkTitle extends WatchUi.Drawable {

    private var _text as String;

    function initialize(text as String) {
        Drawable.initialize({});
        _text = text;
    }

    function draw(dc as Graphics.Dc) as Void {
        var font = Graphics.FONT_SMALL;
        var h = dc.getFontHeight(font);
        var icon = (h * 0.7).toNumber();
        var gap = icon / 3;
        var w = dc.getTextWidthInPixels(_text, font) + gap + icon;
        var x = (dc.getWidth() - w) / 2;
        var y = dc.getHeight() / 2;
        dc.setColor(Accent.forText(), Graphics.COLOR_TRANSPARENT);
        dc.drawText(x, y, font, _text, Graphics.TEXT_JUSTIFY_LEFT | Graphics.TEXT_JUSTIFY_VCENTER);
        Link.drawIcon(dc, x + w - icon, y - icon / 2, icon);
    }
}

// For the list, a room screen and a group screen. menu: the room or group
// screen's own menu (null for the list); group: the group screen's group.
class DeviceMenuDelegate extends WatchUi.Menu2InputDelegate {

    private var _list as Array<Array>;
    private var _group as Array?;
    private var _menu as WatchUi.Menu2?;

    function initialize(list as Array<Array>, group as Array?, menu as WatchUi.Menu2?) {
        Menu2InputDelegate.initialize();
        _list = list;
        _group = group;
        _menu = menu;
    }

    function onBack() as Void {
        var menu = _menu;
        if (menu != null) {
            DeviceMenu.closeScreen(menu);
            WatchUi.popView(WatchUi.SLIDE_RIGHT);
        } else {
            Menu2InputDelegate.onBack();
        }
    }

    function onSelect(item as WatchUi.MenuItem) as Void {
        var id = item.getId();
        if (_menu == null) {
            DeviceMenu.focusKey = DeviceMenu.rowKey(id, _list);
        }
        if (id == :head || id == :none) {
            return;
        } else if (id == :all) {
            groupAll(item);
            return;
        } else if (id == :refresh) {
            // Reads the devices again; the rows follow as they come in.
            Launch.refresh(false);
            return;
        } else if (id == :presence) {
            var user = Presence.userId();
            if (user != null) {
                new PresenceAction(user).start();
            }
            return;
        } else if (id == :perms) {
            PermissionsMenu.show(Permissions.storedMissing());
            return;
        } else if (id == :warn) {
            var names = WarnList.onNames(_list);
            if (names.length() > 0) {
                Ui.toast(names);
            }
            return;
        } else if (id instanceof Array) {
            new FlowAction(id, item).start();
            return;
        } else if (id instanceof String) {
            if (Groups.isGroupId(id)) {
                // The group the row was built from, so it opens what it shows.
                var group = Groups.find(DeviceMenu.shownGroups, id);
                if (group != null) {
                    DeviceMenu.openGroup(group);
                }
            } else if (id.find("r:") == 0) {
                var n = id.substring(2, id.length());
                var r = n != null ? n.toNumber() : null;
                if (r != null) {
                    DeviceMenu.openRoom(r);
                }
            }
            return;
        }
        if (!(id instanceof Number)) {
            return;
        }
        var entry = _list[id];
        var kind = entry[Devices.KIND];
        if (kind == Devices.TOGGLE) {
            // A tap while the last one is still on its way is ignored.
            if (Devices.isPending(entry[Devices.ID])) {
                return;
            }
            new CapabilityAction(_list, entry, item, entry[Devices.VALUE] != true, null).startShown();
        } else if (kind == Devices.DIMMER) {
            var view = new DimmerView(_list, entry, item, null);
            WatchUi.pushView(view, new DimmerDelegate(view), WatchUi.SLIDE_LEFT);
        } else if (kind == Devices.SENSOR) {
            Ui.toast(Devices.sensorDetails(entry));
        } else if (kind == Devices.POSITION) {
            var view = new BlindsView(_list, entry, item, null);
            WatchUi.pushView(view, new BlindsDelegate(view), WatchUi.SLIDE_LEFT);
        } else if (kind == Devices.THERMO) {
            ThermostatMenu.show(_list, entry, item);
        } else {
            var menu = new WatchUi.Menu2({:title => entry[Devices.NAME] as String});
            DeviceMenu.applyTheme(menu);
            // No Stop: blinds like Aqara's run to the end on their own.
            menu.addItem(new WatchUi.MenuItem("Open", null, "up", null));
            menu.addItem(new WatchUi.MenuItem("Close", null, "down", null));
            WatchUi.pushView(menu, new UpDownDelegate(_list, entry, item, null), WatchUi.SLIDE_LEFT);
        }
    }

    // The group screen's "All" row. On/off groups toggle: any member on ->
    // all off, else all on. The others open the type's screen for all
    // members.
    private function groupAll(item as WatchUi.MenuItem) as Void {
        var group = _group;
        if (group == null) {
            return;
        }
        var members = Groups.members(group, _list);
        if (members.size() == 0) {
            Ui.toast("Not loaded");
            return;
        }
        var type = group[Groups.G_TYPE];
        if ("onoff".equals(type)) {
            var turnOn = Groups.countOn(members) == 0;
            var send = new GroupSend(_list, null);
            for (var i = 0; i < members.size(); i++) {
                // A member still waiting for its last answer is left alone.
                if (!Devices.isPending(members[i][Devices.ID])) {
                    send.set(members[i], turnOn, true);
                }
            }
            send.go();
            DeviceMenu.refreshGroups();
        } else if ("dim".equals(type)) {
            var view = new DimmerView(_list, Groups.asEntry(group, members), item, group);
            WatchUi.pushView(view, new DimmerDelegate(view), WatchUi.SLIDE_LEFT);
        } else if ("position".equals(type)) {
            var view = new BlindsView(_list, Groups.asEntry(group, members), item, group);
            WatchUi.pushView(view, new BlindsDelegate(view), WatchUi.SLIDE_LEFT);
        } else {
            var menu = new WatchUi.Menu2({:title => group[Groups.G_NAME] as String});
            DeviceMenu.applyTheme(menu);
            menu.addItem(new WatchUi.MenuItem("Open", null, "up", null));
            menu.addItem(new WatchUi.MenuItem("Close", null, "down", null));
            WatchUi.pushView(menu, new UpDownDelegate(_list, Groups.asEntry(group, members), item, group),
                WatchUi.SLIDE_LEFT);
        }
    }
}

// A room heading's mark: a short bar in the accent colour.
class HeadingIcon extends WatchUi.Drawable {

    function initialize() {
        Drawable.initialize({});
    }

    function draw(dc as Graphics.Dc) as Void {
        var w = dc.getWidth();
        var h = dc.getHeight();
        var s = (w < h ? w : h) * 0.78;
        dc.setColor(Accent.forText(), Graphics.COLOR_TRANSPARENT);
        dc.fillRoundedRectangle((w - s) / 2, h / 2 - 2, s, 4, 2);
    }
}

// A room folder's icon: a folder in the accent colour, filled when a
// light in the room is on.
class FolderIcon extends WatchUi.Drawable {

    private var _list as Array<Array>;
    private var _idxs as Array;

    function initialize(list as Array<Array>, idxs as Array) {
        Drawable.initialize({});
        _list = list;
        _idxs = idxs;
    }

    function draw(dc as Graphics.Dc) as Void {
        var w = dc.getWidth();
        var h = dc.getHeight();
        var s = (w < h ? w : h) * 0.78;
        var pen = s >= 36 ? 3 : (s >= 20 ? 2 : 1);
        var x = (w - s) / 2;
        var y = (h - s * 0.72) / 2;
        var bh = s * 0.72;
        var tab = s * 0.16;
        dc.setColor(Accent.forText(), Graphics.COLOR_TRANSPARENT);
        dc.setPenWidth(pen);
        // Tab on the top left, then the body.
        dc.fillRoundedRectangle(x, y, s * 0.42, tab + 3, 2);
        if (ListPlan.anyOn(_list, _idxs)) {
            dc.fillRoundedRectangle(x, y + tab, s, bh - tab, 3);
        } else {
            dc.drawRoundedRectangle(x, y + tab, s, bh - tab, 3);
        }
        dc.setPenWidth(1);
    }
}

class UpDownDelegate extends WatchUi.Menu2InputDelegate {

    private var _list as Array<Array>;
    private var _entry as Array;
    private var _deviceItem as WatchUi.MenuItem;
    private var _group as Array?;

    // group: send to all its loaded members instead of the one entry.
    function initialize(list as Array<Array>, entry as Array, deviceItem as WatchUi.MenuItem, group as Array?) {
        Menu2InputDelegate.initialize();
        _list = list;
        _entry = entry;
        _deviceItem = deviceItem;
        _group = group;
    }

    function onSelect(item as WatchUi.MenuItem) as Void {
        var group = _group;
        if (group != null) {
            var send = new GroupSend(_list, null);
            var members = Groups.members(group, _list);
            for (var i = 0; i < members.size(); i++) {
                send.set(members[i], item.getId(), false);
            }
            send.go();
        } else {
            new CapabilityAction(_list, _entry, _deviceItem, item.getId(), null).start();
        }
        WatchUi.popView(WatchUi.SLIDE_RIGHT);
    }
}
