package com.odeysys.admin.role.repository;

import com.odeysys.admin.common.dto.IdName;
import com.odeysys.admin.common.repository.LikePattern;
import com.odeysys.admin.role.dto.RolePermission;
import com.odeysys.admin.role.dto.RoleRow;
import com.odeysys.admin.role.model.MenuRight;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * {@code TT_TS_ROLE} with its permissions. They are kept twice, as legacy does: {@code TT_TS_ROLE_MENU_PERMISSIONS}
 * (read by the login of both apps) and the old {@code TT_TS_ROLE_TAB_MENU} (read by the legacy JSP screens).
 */
@Repository
@RequiredArgsConstructor
public class RoleRepository {

    private final JdbcClient jdbc;

    /** Null or empty {@code name} and null {@code approvalUserId} mean no filter; a negative status means any. */
    public record Filter(String name, int status, Integer approvalUserId) {
    }

    public record Decision(int approvalStatus, int status, String remarks) {
    }

    /** Name, remarks and rights of one screen. */
    public record PermissionRow(String roleName, String remarks, RolePermission permission) {
    }

    private record Rights(boolean view, boolean edit, boolean approve) {
    }

    public long count(Filter filter) {
        List<Object> params = new ArrayList<>();
        String where = where(filter, params);
        return jdbc.sql("SELECT COUNT(*) FROM TT_TS_ROLE" + where).params(params).query(Long.class).single();
    }

    /** One page, or every row when {@code limit} is null. */
    public List<RoleRow> search(Filter filter, Integer limit, long offset) {
        List<Object> params = new ArrayList<>();
        String sql = "SELECT ROLE_ID, ROLE_NAME, STATUS, APPROVAL_STATUS FROM TT_TS_ROLE" + where(filter, params)
                + " ORDER BY ROLE_NAME, ROLE_ID";
        if (limit != null) {
            sql += " LIMIT ? OFFSET ?";
            params.add(limit);
            params.add(offset);
        }
        return jdbc.sql(sql).params(params)
                .query((rs, i) -> new RoleRow(rs.getInt(1), rs.getString(2), rs.getObject(3, Integer.class),
                        rs.getObject(4, Integer.class)))
                .list();
    }

    private static String where(Filter filter, List<Object> params) {
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        if (filter.name() != null && !filter.name().isEmpty()) {
            where.append(" AND ROLE_NAME LIKE ?");
            params.add(LikePattern.contains(filter.name()));
        }
        if (filter.approvalUserId() != null) {
            where.append(" AND APPROVAL_USER_ID = ?");
            params.add(filter.approvalUserId());
        }
        if (filter.status() > -1) {
            where.append(" AND STATUS = ?");
            params.add(filter.status());
        }
        return where.toString();
    }

    /** Active and approved roles by name. */
    public List<IdName> findUsable() {
        return jdbc.sql("""
                        SELECT ROLE_ID, ROLE_NAME FROM TT_TS_ROLE WHERE STATUS = 1 AND APPROVAL_STATUS = 1
                        ORDER BY ROLE_NAME, ROLE_ID""")
                .query((rs, i) -> new IdName(rs.getInt(1), rs.getString(2)))
                .list();
    }

    public boolean exists(int id) {
        return jdbc.sql("SELECT COUNT(*) FROM TT_TS_ROLE WHERE ROLE_ID = ?").param(id).query(Long.class).single() > 0;
    }

    /** Whether a role other than {@code exceptId} (0: any role) has the name, whatever its status. */
    public boolean nameExists(String name, int exceptId) {
        return jdbc.sql("SELECT COUNT(*) FROM TT_TS_ROLE WHERE ROLE_NAME = ? AND ROLE_ID <> ?")
                .param(name).param(exceptId).query(Long.class).single() > 0;
    }

    /** Legacy {@code GET_ROLE_MENU_PERMISSIONS_BY_ID}: empty for an unknown role and for one without permissions. */
    public List<PermissionRow> findPermissions(int id) {
        return jdbc.sql("""
                        SELECT r.ROLE_NAME, r.APPROVAL_REMARKS, m.MENU_DISPLAY_TEXT, p.IS_VIEW, p.IS_EDIT, p.IS_APPROVE
                        FROM TT_TS_ROLE r
                        JOIN TT_TS_ROLE_MENU_PERMISSIONS rmp ON r.ROLE_ID = rmp.ROLE_ID
                        JOIN TT_TS_MENUS m ON rmp.MENU_ID = m.MENU_ID
                        JOIN TT_TS_PERMISSIONS p ON rmp.PERMISSION_ID = p.PERMISSION_ID
                        WHERE r.ROLE_ID = ?
                        ORDER BY m.MENU_DISPLAY_TEXT, m.MENU_ID""")
                .param(id)
                .query((rs, i) -> new PermissionRow(rs.getString(1), rs.getString(2), new RolePermission(
                        rs.getString(3), rs.getBoolean(4), rs.getBoolean(5), rs.getBoolean(6))))
                .list();
    }

    public List<MenuRight> findRights(int id) {
        return jdbc.sql("""
                        SELECT rmp.MENU_ID, p.IS_VIEW, p.IS_EDIT, p.IS_APPROVE
                        FROM TT_TS_ROLE_MENU_PERMISSIONS rmp
                        JOIN TT_TS_PERMISSIONS p ON rmp.PERMISSION_ID = p.PERMISSION_ID
                        WHERE rmp.ROLE_ID = ? ORDER BY rmp.MENU_ID""")
                .param(id)
                .query((rs, i) -> new MenuRight(rs.getInt(1), rs.getBoolean(2), rs.getBoolean(3), rs.getBoolean(4)))
                .list();
    }

    /** Ids of the third-level menus (the screens) by menu key; the lowest id wins for a repeated key. */
    public Map<String, Integer> findScreenIds() {
        return jdbc.sql("""
                        SELECT MENU_DISPLAY_TEXT, MENU_ID FROM TT_TS_MENUS
                        WHERE OLD_LEVEL = 3 AND MENU_DISPLAY_TEXT IS NOT NULL ORDER BY MENU_ID""")
                .query((rs, i) -> Map.entry(rs.getString(1), rs.getInt(2)))
                .list().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (first, second) -> first));
    }

    /** A new role is inactive and waits for approval. Returns its id. */
    public int insert(String name, int approvalUserId, int userId) {
        LocalDateTime now = LocalDateTime.now();
        GeneratedKeyHolder key = new GeneratedKeyHolder();
        jdbc.sql("""
                        INSERT INTO TT_TS_ROLE (ROLE_NAME, ROLE_TYPE, STATUS, CREATED_BY, CREATED_DATE, LAST_MODE_BY,
                            LAST_MODE_TIME, APPROVAL_USER_ID, APPROVAL_STATUS, APPROVAL_BY)
                        VALUES (?, NULL, 0, ?, ?, ?, ?, ?, 0, NULL)""")
                .param(name).param(userId).param(now).param(userId).param(now).param(approvalUserId)
                .update(key, "ROLE_ID");
        return Objects.requireNonNull(key.getKey()).intValue();
    }

    /** {@code approvedBy} null clears the approval date and approver. */
    public void update(int id, String name, Decision decision, Integer approvedBy, int userId) {
        LocalDateTime now = LocalDateTime.now();
        jdbc.sql("""
                        UPDATE TT_TS_ROLE SET ROLE_NAME = ?, APPROVAL_STATUS = ?, STATUS = ?, APPROVAL_REMARKS = ?,
                            APPROVAL_DATE = ?, APPROVAL_BY = ?, LAST_MODE_TIME = ?, LAST_MODE_BY = ?
                        WHERE ROLE_ID = ?""")
                .param(name).param(decision.approvalStatus()).param(decision.status()).param(decision.remarks())
                .param(approvedBy == null ? null : now).param(approvedBy == null ? 0 : approvedBy)
                .param(now).param(userId).param(id)
                .update();
    }

    public void updateApproval(int id, Decision decision, int userId) {
        LocalDateTime now = LocalDateTime.now();
        jdbc.sql("""
                        UPDATE TT_TS_ROLE SET APPROVAL_STATUS = ?, STATUS = ?, APPROVAL_REMARKS = ?, APPROVAL_DATE = ?,
                            APPROVAL_BY = ?, LAST_MODE_TIME = ?
                        WHERE ROLE_ID = ?""")
                .param(decision.approvalStatus()).param(decision.status()).param(decision.remarks()).param(now)
                .param(userId).param(now).param(id)
                .update();
    }

    public void updateStatus(int id, int status, int userId) {
        jdbc.sql("UPDATE TT_TS_ROLE SET STATUS = ?, LAST_MODE_TIME = ?, LAST_MODE_BY = ? WHERE ROLE_ID = ?")
                .param(status).param(LocalDateTime.now()).param(userId).param(id).update();
    }

    public void deleteRights(int id) {
        jdbc.sql("DELETE FROM TT_TS_ROLE_MENU_PERMISSIONS WHERE ROLE_ID = ?").param(id).update();
        jdbc.sql("DELETE FROM TT_TS_ROLE_TAB_MENU WHERE ROLE_ID = ?").param(id).update();
    }

    /**
     * Writes both permission tables; the old one has no row for a screen without any right.
     *
     * @param createdBy stored on the old rows of a new role; null on an update, where legacy stores 0 and no date
     */
    public void insertRights(int id, List<MenuRight> rights, Integer createdBy, int userId) {
        Map<Rights, Integer> permissionIds = findPermissionIds();
        LocalDateTime now = LocalDateTime.now();
        for (MenuRight right : rights) {
            Integer permissionId = permissionIds.get(new Rights(right.view(), right.edit(), right.approve()));
            if (permissionId == null) {
                throw new IllegalStateException("TT_TS_PERMISSIONS has no row for " + right);
            }
            jdbc.sql("""
                            INSERT INTO TT_TS_ROLE_MENU_PERMISSIONS (ROLE_ID, MENU_ID, PERMISSION_ID, LAST_MOD_BY, LAST_MOD_TIME)
                            VALUES (?, ?, ?, ?, ?)""")
                    .param(id).param(right.menuId()).param(permissionId).param(userId).param(now)
                    .update();
            if (right.any()) {
                jdbc.sql("""
                                INSERT INTO TT_TS_ROLE_TAB_MENU (ROLE_ID, TAB_ID, MENU_ID, SUBMENU_ID, EDIT, VIEW, APPROVE,
                                    STATUS, CREATED_BY, CREATED_DATE, LAST_MODE_BY, LAST_MODE_TIME)
                                VALUES (?, ?, ?, ?, ?, ?, ?, 1, ?, ?, ?, ?)""")
                        .param(id).param(right.tab()).param(right.menu()).param(right.submenu())
                        .param(right.edit()).param(right.view()).param(right.approve())
                        .param(createdBy == null ? 0 : createdBy).param(createdBy == null ? null : now)
                        .param(userId).param(now)
                        .update();
            }
        }
    }

    private Map<Rights, Integer> findPermissionIds() {
        return jdbc.sql("SELECT PERMISSION_ID, IS_VIEW, IS_EDIT, IS_APPROVE FROM TT_TS_PERMISSIONS ORDER BY PERMISSION_ID")
                .query((rs, i) -> Map.entry(new Rights(rs.getBoolean(2), rs.getBoolean(3), rs.getBoolean(4)),
                        rs.getInt(1)))
                .list().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (first, second) -> first));
    }
}
