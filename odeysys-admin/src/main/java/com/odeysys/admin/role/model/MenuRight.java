package com.odeysys.admin.role.model;

/** Rights on one third-level menu of {@code TT_TS_MENUS}. */
public record MenuRight(int menuId, boolean view, boolean edit, boolean approve) {

    private static final int LEVEL = 1000;

    public boolean any() {
        return view || edit || approve;
    }

    /** A menu id is {@code tab * 1000000 + menu * 1000 + submenu}; the old tab table stores the three parts. */
    public int tab() {
        return menuId / LEVEL / LEVEL;
    }

    public int menu() {
        return menuId / LEVEL % LEVEL;
    }

    public int submenu() {
        return menuId % LEVEL;
    }
}
