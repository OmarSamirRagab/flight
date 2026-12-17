package com.odeysys.admin.auth.service;

import com.odeysys.admin.auth.dto.MenuItem;
import com.odeysys.admin.auth.dto.MenuPermission;
import com.odeysys.admin.auth.dto.MenuTab;
import com.odeysys.admin.auth.dto.SubMenuItem;
import com.odeysys.admin.auth.model.MenuRow;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds the menu tree of {@code GET /Admin2/userRolePermission} from the flat rows, like legacy
 * {@code LoginApplicationServiceImpl.buildMenuStructures}: same walk over the rows in query order, same levels and
 * same sorting (sub-menus and tabs by index; top-level menus stay in row order).
 *
 * <p>One difference: legacy collected the rows by menu id with {@code Collectors.toMap}, which threw (HTTP 500) when
 * a menu id came twice. Here the first row of a menu id is kept; the parent lookups only read its key and parent,
 * which are the same on every row of that menu.
 */
final class MenuTreeBuilder {

    private MenuTreeBuilder() {
    }

    static List<MenuItem> build(List<MenuRow> rows) {
        Map<Integer, MenuRow> byId = new HashMap<>();
        for (MenuRow row : rows) {
            byId.putIfAbsent(row.menuId(), row);
        }

        Map<String, MutableMenu> menus = new LinkedHashMap<>();
        for (MenuRow current : rows) {
            Integer parentId = current.menuParent();
            if (parentId == null) {
                menus.computeIfAbsent(current.menuKey(), key -> new MutableMenu(key, current.menuIndex()));
                continue;
            }
            MenuRow parent = byId.get(parentId);
            if (parent == null) {
                continue;
            }
            if (parent.menuParent() == null) {
                MutableMenu menu = menus.get(parent.menuKey());
                if (menu != null) {
                    menu.subMenu(current);
                }
            } else if (byId.containsKey(parent.menuParent())) {
                MenuRow grandParent = byId.get(parent.menuParent());
                MutableMenu menu = menus.get(grandParent.menuKey());
                if (menu != null) {
                    menu.subMenu(parent).tabs.add(tab(current));
                }
            }
        }
        return menus.values().stream().map(MutableMenu::toItem).toList();
    }

    private static MenuTab tab(MenuRow row) {
        return new MenuTab(row.menuKey(), row.menuIndex(),
                new MenuPermission(isSet(row.view()), isSet(row.edit()), isSet(row.approve())));
    }

    private static boolean isSet(Integer flag) {
        return flag != null && flag != 0;
    }

    private static final Comparator<Integer> BY_INDEX = Comparator.nullsLast(Comparator.naturalOrder());

    private static final class MutableMenu {
        private final String key;
        private final Integer index;
        private final List<MutableSubMenu> subMenus = new ArrayList<>();

        MutableMenu(String key, Integer index) {
            this.key = key;
            this.index = index;
        }

        /** Legacy {@code getOrCreateSubMenu}: found by key, else appended. */
        MutableSubMenu subMenu(MenuRow row) {
            for (MutableSubMenu existing : subMenus) {
                if (existing.key.equals(row.menuKey())) {
                    return existing;
                }
            }
            MutableSubMenu created = new MutableSubMenu(row.menuKey(), row.menuIndex());
            subMenus.add(created);
            return created;
        }

        MenuItem toItem() {
            List<SubMenuItem> items = subMenus.stream()
                    .sorted(Comparator.comparing((MutableSubMenu s) -> s.index, BY_INDEX))
                    .map(s -> new SubMenuItem(s.key, s.index,
                            s.tabs.stream().sorted(Comparator.comparing(MenuTab::index, BY_INDEX)).toList()))
                    .toList();
            return new MenuItem(key, index, items);
        }
    }

    private static final class MutableSubMenu {
        private final String key;
        private final Integer index;
        private final List<MenuTab> tabs = new ArrayList<>();

        MutableSubMenu(String key, Integer index) {
            this.key = key;
            this.index = index;
        }
    }
}
