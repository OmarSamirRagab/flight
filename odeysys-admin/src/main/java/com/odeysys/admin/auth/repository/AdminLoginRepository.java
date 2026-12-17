package com.odeysys.admin.auth.repository;

import com.odeysys.admin.auth.model.MenuRow;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

/**
 * Reads of the admin login, user details and menu permissions, as plain SQL with the same tables, joins and
 * filters as the legacy HQL/SQL ({@code UserUtil.preparedQueryByUserName}, {@code LoginService.isParentActivated},
 * {@code QueryConstant.FETCH_ALL_USER_ROLE_PERMISSIONS}, ...).
 */
@Repository
@RequiredArgsConstructor
public class AdminLoginRepository {

    private final JdbcClient jdbc;

    /**
     * Legacy {@code FROM User U WHERE U.userScopeType<>1 and U.userAlias = '<name>'} (built by string concatenation
     * in legacy; a bound parameter here). A NULL scope type does not match, as in legacy.
     */
    public List<Integer> findLoginUserIds(String userAlias) {
        return jdbc.sql("SELECT USER_ID FROM TT_USER WHERE USER_SCOPE_TYPE <> 1 AND USER_ALIAS = ?")
                .param(userAlias)
                .query(Integer.class)
                .list();
    }

    /** A group of the user ({@code TT_GROUP_USER_MAPPING} → {@code TT_USER_GROUP}). */
    public record UserGroup(int groupId, Integer parentGroupId) {
    }

    public List<UserGroup> findGroupsOfUser(int userId) {
        return jdbc.sql("""
                        SELECT g.GROUP_ID, g.PARENT_GROUP
                        FROM TT_GROUP_USER_MAPPING gu
                        JOIN TT_USER_GROUP g ON g.GROUP_ID = gu.GROUP_ID
                        WHERE gu.USER_ID = ?""")
                .param(userId)
                .query((rs, i) -> new UserGroup(rs.getInt(1), nullableInt(rs, 2)))
                .list();
    }

    /** Status and type of the organization of a group (legacy {@code getOrgModelByGroupId}: the first match). */
    public record OrganizationState(Integer status, Integer organizationType) {
    }

    public Optional<OrganizationState> findOrganizationOfGroup(int groupId) {
        return jdbc.sql("SELECT STATUS, ORGANIZATION_TYPE FROM TT_ORGANIZATION WHERE GROUP_ID = ? LIMIT 1")
                .param(groupId)
                .query((rs, i) -> new OrganizationState(nullableInt(rs, 1), nullableInt(rs, 2)))
                .optional();
    }

    /** {@code TT_USER_GROUP.PARENT_GROUP} of a group; empty when the group does not exist. */
    public Optional<UserGroup> findGroup(int groupId) {
        return jdbc.sql("SELECT GROUP_ID, PARENT_GROUP FROM TT_USER_GROUP WHERE GROUP_ID = ?")
                .param(groupId)
                .query((rs, i) -> new UserGroup(rs.getInt(1), nullableInt(rs, 2)))
                .optional();
    }

    /** Legacy {@code StaffDaoImpl.getUserRoles}: role names stored in the session. */
    public List<String> findRoleNames(int userId) {
        return jdbc.sql("""
                        SELECT r.ROLE_NAME FROM TT_TS_ROLE r
                        JOIN TT_TS_USER_ROLE_MAP m ON r.ROLE_ID = m.ROLE_ID
                        WHERE m.USER_ID = ?""")
                .param(userId)
                .query(String.class)
                .list();
    }

    /** Legacy {@code FETCH_USER_ROLE_ID_ROLE_NAME}, first row (no ORDER BY, as legacy). */
    public Optional<Integer> findFirstRoleId(int userId) {
        return jdbc.sql("""
                        SELECT r.ROLE_ID FROM TT_TS_USER_ROLES ur
                        JOIN TT_TS_ROLE r ON ur.ROLE_ID = r.ROLE_ID
                        WHERE ur.USER_ID = ?
                        LIMIT 1""")
                .param(userId)
                .query((rs, i) -> nullableInt(rs, 1))
                .optional();
    }

    /** Legacy {@code QueryConstant.FETCH_ALL_USER_ROLE_PERMISSIONS}, unchanged: one row per menu of every level. */
    public List<MenuRow> findMenuPermissions(int userId) {
        return jdbc.sql("""
                        SELECT DISTINCT
                          rmp.ROLE_ID AS roleId,
                          m3.MENU_ID AS menuId,
                          m3.MENU_DISPLAY_TEXT AS menuKey,
                          m3.MENU_ORDER AS menuIndex,
                          m3.PARENT_MENU_ID AS menuParent,
                          CASE WHEN m3.MENU_ID = m.MENU_ID THEN p.IS_VIEW ELSE NULL END AS view,
                          CASE WHEN m3.MENU_ID = m.MENU_ID THEN p.IS_APPROVE ELSE NULL END AS approve,
                          CASE WHEN m3.MENU_ID = m.MENU_ID THEN p.IS_EDIT ELSE NULL END AS edit
                          FROM TT_TS_USER_ROLES ur
                          JOIN TT_TS_ROLE_MENU_PERMISSIONS rmp ON ur.ROLE_ID = rmp.ROLE_ID
                          JOIN TT_TS_MENUS m ON rmp.MENU_ID = m.MENU_ID
                          JOIN TT_TS_PERMISSIONS p ON rmp.PERMISSION_ID = p.PERMISSION_ID
                          LEFT JOIN TT_TS_MENUS m2 ON m.PARENT_MENU_ID = m2.MENU_ID
                          LEFT JOIN TT_TS_MENUS m3 ON m2.PARENT_MENU_ID = m3.MENU_ID
                          OR m2.MENU_ID = m3.MENU_ID
                          OR m.MENU_ID = m3.MENU_ID
                          WHERE ur.USER_ID = ?
                         UNION ALL
                         SELECT NULL AS roleId, m.MENU_ID AS menuId, m.MENU_DISPLAY_TEXT AS menuKey,
                            m.MENU_ORDER AS menuIndex, m.PARENT_MENU_ID AS menuParent,
                            1 AS view, 1 AS approve, 1 AS edit FROM TT_USER u
                         JOIN TT_TS_MENUS m ON m.MENU_DISPLAY_TEXT IN ('importPnr', 'importBookedPnr')
                         WHERE u.USER_ID = ? AND u.IMPORT_PNR = 1""")
                .param(userId)
                .param(userId)
                .query((rs, i) -> new MenuRow(nullableInt(rs, "menuId"), rs.getString("menuKey"),
                        nullableInt(rs, "menuIndex"), nullableInt(rs, "menuParent"),
                        nullableInt(rs, "view"), nullableInt(rs, "edit"), nullableInt(rs, "approve")))
                .list();
    }

    private static Integer nullableInt(ResultSet rs, int column) throws SQLException {
        Object value = rs.getObject(column);
        return value == null ? null : toInt(value);
    }

    private static Integer nullableInt(ResultSet rs, String column) throws SQLException {
        Object value = rs.getObject(column);
        return value == null ? null : toInt(value);
    }

    /** Permission columns are TINYINT(1): the driver may answer Boolean or a number. */
    private static int toInt(Object value) {
        if (value instanceof Boolean b) {
            return b ? 1 : 0;
        }
        return ((Number) value).intValue();
    }
}
