package com.odeysys.admin.auth.service;

import com.odeysys.admin.auth.dto.MenuItem;
import com.odeysys.admin.auth.dto.MenuPermission;
import com.odeysys.admin.auth.dto.MenuTab;
import com.odeysys.admin.auth.dto.SubMenuItem;
import com.odeysys.admin.auth.model.MenuRow;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class MenuTreeBuilderTest {

    private static MenuRow menu(int id, String key, int index) {
        return new MenuRow(id, key, index, null, null, null, null);
    }

    private static MenuRow child(int id, String key, int index, int parent) {
        return new MenuRow(id, key, index, parent, null, null, null);
    }

    private static MenuRow tab(int id, String key, int index, int parent, int view, int edit, int approve) {
        return new MenuRow(id, key, index, parent, view, edit, approve);
    }

    @Test
    void buildsThreeLevelsSortsSubMenusAndTabsAndKeepsMenuRowOrder() {
        List<MenuRow> rows = List.of(
                menu(14, "master", 2),
                child(14002, "flight", 2, 14),
                child(14001, "general", 1, 14),
                tab(14002002, "dealCode", 2, 14002, 1, 0, 0),
                tab(14002001, "airline", 1, 14002, 1, 1, 0),
                menu(11, "admin", 1),
                child(11001, "staff", 1, 11),
                tab(11001001, "searchStaff", 1, 11001, 1, 1, 1));

        List<MenuItem> tree = MenuTreeBuilder.build(rows);

        assertThat(tree).extracting(MenuItem::key).containsExactly("master", "admin");
        MenuItem master = tree.getFirst();
        assertThat(master.submenuItems()).extracting(SubMenuItem::key).containsExactly("general", "flight");
        SubMenuItem flight = master.submenuItems().get(1);
        assertThat(flight.tabs()).extracting(MenuTab::key).containsExactly("airline", "dealCode");
        assertThat(flight.tabs().getFirst().permissions()).isEqualTo(new MenuPermission(true, true, false));
        assertThat(master.submenuItems().getFirst().tabs()).isEmpty();
    }

    @Test
    void repeatedMenuIdDoesNotFail() {
        List<MenuRow> rows = List.of(
                menu(14, "master", 1),
                menu(14, "master", 1),
                child(14001, "flight", 1, 14),
                tab(14001001, "airline", 1, 14001, 1, 0, 0),
                tab(14001001, "airline", 1, 14001, 1, 0, 0));

        List<MenuItem> tree = MenuTreeBuilder.build(rows);

        assertThat(tree).hasSize(1);
        assertThat(tree.getFirst().submenuItems()).hasSize(1);
        // Legacy added a tab per row; so does the port.
        assertThat(tree.getFirst().submenuItems().getFirst().tabs()).hasSize(2);
    }

    @Test
    void childrenOfAMenuNotSeenYetAreDroppedLikeLegacy() {
        List<MenuRow> rows = List.of(
                child(14001, "flight", 1, 14),
                menu(14, "master", 1));

        List<MenuItem> tree = MenuTreeBuilder.build(rows);

        assertThat(tree).hasSize(1);
        assertThat(tree.getFirst().submenuItems()).isEmpty();
    }
}
