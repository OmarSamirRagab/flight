package com.odeysys.admin.auth.model;

/**
 * One row of the menu-permission query (legacy {@code RoleTabMenuDTO}). Menus have three levels: menu, sub-menu and
 * tab; only a tab row carries rights ({@code view}, {@code edit}, {@code approve}; null on the parent rows).
 */
public record MenuRow(Integer menuId, String menuKey, Integer menuIndex, Integer menuParent,
                      Integer view, Integer edit, Integer approve) {
}
