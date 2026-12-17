package com.odeysys.admin.staff.repository;

import com.odeysys.admin.common.repository.LikePattern;
import com.odeysys.admin.staff.dto.StaffRow;
import com.odeysys.admin.staff.dto.StaffSearchRequest;
import com.odeysys.admin.staff.model.StaffData;
import com.odeysys.admin.staff.model.StaffScope;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Staff: {@code TT_USER} + {@code TT_TS_USER_STAFF} (same id), with their branches ({@code TT_GROUP_USER_MAPPING}),
 * operating countries, departments and roles. Roles are kept twice, as legacy does.
 */
@Repository
@RequiredArgsConstructor
public class StaffRepository {

    private static final String FROM = " FROM TT_TS_USER_STAFF s JOIN TT_USER u ON u.USER_ID = s.USER_ID";

    private final JdbcClient jdbc;

    public record StaffRecord(int userType, String userName, String name, String email, String phone,
                              String secondaryPhone, int approverId, boolean importPnr, int designation,
                              boolean undercut, boolean undercutBelowNetPrice, int approvalStatus, String remarks) {
    }

    /** {@code decidedBy} null: not decided yet, which clears the approval date and approver. */
    public record Approval(int approvalStatus, int status, String remarks, Integer decidedBy) {
    }

    // ---------------------------------------------------------------- read

    public long count(StaffSearchRequest filter, StaffScope scope) {
        List<Object> params = new ArrayList<>();
        String where = where(filter, scope, params);
        return jdbc.sql("SELECT COUNT(*)" + FROM + where).params(params).query(Long.class).single();
    }

    /** One page, or every row when {@code limit} is null. */
    public List<StaffRow> search(StaffSearchRequest filter, StaffScope scope, Integer limit, long offset) {
        List<Object> params = new ArrayList<>();
        String sql = """
                SELECT s.USER_ID, COALESCE(u.FIRST_NAME, ''), u.USER_ALIAS, COALESCE(s.STATUS, 0),
                    COALESCE(s.APPROVAL_STATUS, 0),
                    COALESCE((SELECT MAX(e.VALUE) FROM TT_ENUM_VALUES e
                              WHERE e.TYPE_NAME = 'USER_TYPE' AND e.INT_CODE = u.USER_TYPE), ''),
                    (SELECT MAX(r.ROLE_NAME) FROM TT_TS_USER_ROLES ur JOIN TT_TS_ROLE r ON r.ROLE_ID = ur.ROLE_ID
                     WHERE ur.USER_ID = s.USER_ID)""" + FROM + where(filter, scope, params) + " ORDER BY s.USER_ID";
        if (limit != null) {
            sql += " LIMIT ? OFFSET ?";
            params.add(limit);
            params.add(offset);
        }
        return jdbc.sql(sql).params(params)
                .query((rs, i) -> new StaffRow(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getInt(4),
                        rs.getInt(5), rs.getString(6), rs.getString(7)))
                .list();
    }

    private static String where(StaffSearchRequest filter, StaffScope scope, List<Object> params) {
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        if (filter.userName() != null && !filter.userName().isEmpty()) {
            where.append(" AND u.USER_ALIAS LIKE ?");
            params.add(LikePattern.contains(filter.userName()));
        }
        if (filter.staffName() != null && !filter.staffName().isEmpty()) {
            where.append(" AND u.FIRST_NAME LIKE ?");
            params.add(LikePattern.contains(filter.staffName()));
        }
        if (filter.designationId() != null && filter.designationId() > 0) {
            where.append(" AND s.DESIGNATION = ?");
            params.add(filter.designationId());
        }
        if (filter.status() > -1) {
            where.append(" AND s.STATUS = ?");
            params.add(filter.status());
        }
        List<Integer> departments = filter.departmentIds() == null ? List.of()
                : filter.departmentIds().stream().filter(Objects::nonNull).toList();
        if (!departments.isEmpty()) {
            where.append(" AND EXISTS (SELECT 1 FROM TT_TS_STAFF_DEPARTMENT_MAPPING d WHERE d.USER_ID = s.USER_ID"
                    + " AND d.CONTENT_ID IN (").append(marks(departments.size())).append("))");
            params.addAll(departments);
        }
        // legacy joins the branches: staff without any is never listed
        where.append(" AND EXISTS (SELECT 1 FROM TT_GROUP_USER_MAPPING g WHERE g.USER_ID = s.USER_ID");
        if (filter.branchId() != null && filter.branchId() > 0) {
            where.append(" AND g.GROUP_ID = ?");
            params.add(filter.branchId());
        }
        appendOwnGroups(where, scope, params);
        where.append(")");
        appendType(where, scope, params);
        return where.toString();
    }

    private static void appendOwnGroups(StringBuilder where, StaffScope scope, List<Object> params) {
        if (scope.groupsOfUserId() != null) {
            where.append(" AND g.GROUP_ID IN (SELECT own.GROUP_ID FROM TT_GROUP_USER_MAPPING own WHERE own.USER_ID = ?)");
            params.add(scope.groupsOfUserId());
        }
    }

    private static void appendType(StringBuilder where, StaffScope scope, List<Object> params) {
        if (scope.userType() != null) {
            where.append(" AND u.USER_TYPE = ?");
            params.add(scope.userType());
        }
    }

    /** Empty when there is no such staff member, or the scope does not include them. */
    public Optional<StaffRecord> find(int id, StaffScope scope) {
        List<Object> params = new ArrayList<>(List.of(id));
        StringBuilder where = new StringBuilder(" WHERE s.USER_ID = ?");
        if (scope.groupsOfUserId() != null) {
            where.append(" AND EXISTS (SELECT 1 FROM TT_GROUP_USER_MAPPING g WHERE g.USER_ID = s.USER_ID");
            appendOwnGroups(where, scope, params);
            where.append(")");
        }
        appendType(where, scope, params);
        return jdbc.sql("""
                        SELECT u.USER_TYPE, u.USER_ALIAS, u.FIRST_NAME, u.EMAIL, u.MOBILE_NUMBER, u.MOBILE_NUMBER1,
                            u.APPROVAL_ID, u.IMPORT_PNR, s.DESIGNATION, s.IS_UNDERCUT, s.UNDERCUT_BELOW_NET_PRICE,
                            s.APPROVAL_STATUS, s.APPROVAL_REMARKS""" + FROM + where)
                .params(params)
                .query((rs, i) -> new StaffRecord(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getString(5), rs.getString(6), rs.getInt(7), rs.getInt(8) == 1, rs.getInt(9),
                        rs.getInt(10) == 1, rs.getInt(11) == 1, rs.getInt(12), rs.getString(13)))
                .optional();
    }

    public List<Integer> findCountryIds(int id) {
        return ids("SELECT GROUP_ID FROM TT_USER_OPERATING_COUNTRY_MAPPING WHERE USER_ID = ? ORDER BY GROUP_ID", id);
    }

    public List<Integer> findBranchIds(int id) {
        return ids("SELECT GROUP_ID FROM TT_GROUP_USER_MAPPING WHERE USER_ID = ? ORDER BY GROUP_ID", id);
    }

    /** Only active and approved departments. */
    public List<Integer> findDepartmentIds(int id) {
        return ids("""
                SELECT d.CONTENT_ID FROM TT_TS_STAFF_DEPARTMENT_MAPPING m JOIN TT_TS_DEPARTMENT d ON d.CONTENT_ID = m.CONTENT_ID
                WHERE m.USER_ID = ? AND d.STATUS = 1 AND d.APPROVAL_STATUS = 1 ORDER BY d.CONTENT_ID""", id);
    }

    public List<Integer> findRoleIds(int id) {
        return ids("SELECT ROLE_ID FROM TT_TS_USER_ROLES WHERE USER_ID = ? AND ROLE_ID IS NOT NULL", id);
    }

    private List<Integer> ids(String sql, int id) {
        return jdbc.sql(sql).param(id).query(Integer.class).list();
    }

    /** Whether a user other than {@code exceptId} has the login name. */
    public boolean userNameExists(String userName, int exceptId) {
        return jdbc.sql("SELECT COUNT(*) FROM TT_USER WHERE USER_ALIAS = ? AND USER_ID <> ?")
                .param(userName).param(exceptId).query(Long.class).single() > 0;
    }

    public Optional<String> findStaffUserName(int id) {
        return jdbc.sql("SELECT u.USER_ALIAS" + FROM + " WHERE s.USER_ID = ?").param(id).query(String.class).optional();
    }

    /** Those of the departments that are active and approved. */
    public List<Integer> usableDepartments(List<Integer> departmentIds) {
        if (departmentIds.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("SELECT CONTENT_ID FROM TT_TS_DEPARTMENT WHERE STATUS = 1 AND APPROVAL_STATUS = 1 AND CONTENT_ID IN ("
                        + marks(departmentIds.size()) + ") ORDER BY CONTENT_ID")
                .params(departmentIds).query(Integer.class).list();
    }

    public Optional<Integer> findUsableRoleId(String roleName) {
        return jdbc.sql("""
                        SELECT ROLE_ID FROM TT_TS_ROLE WHERE ROLE_NAME = ? AND STATUS = 1 AND APPROVAL_STATUS = 1
                        ORDER BY ROLE_ID LIMIT 1""")
                .param(roleName).query(Integer.class).optional();
    }

    public Optional<String> findOrganizationId(int groupId) {
        return jdbc.sql("SELECT ORGANIZATION_ID FROM TT_ORGANIZATION WHERE GROUP_ID = ? LIMIT 1")
                .param(groupId).query(String.class).optional();
    }

    /** Whether every branch belongs to the "ODR" brand: one that is set and is neither 0 nor 1. */
    public boolean onlyOdrBranches(List<Integer> branchIds) {
        List<Integer> distinct = branchIds.stream().distinct().toList();
        return jdbc.sql("SELECT COUNT(DISTINCT GROUP_ID) FROM TT_ORGANIZATION WHERE BRAND NOT IN ('0', '1') AND GROUP_ID IN ("
                        + marks(distinct.size()) + ")")
                .params(distinct).query(Integer.class).single() == distinct.size();
    }

    // ---------------------------------------------------------------- write

    /** A new staff member cannot log in until approved. Returns the id. */
    public int insert(StaffData staff, String passwordHash, int approvalUserId) {
        LocalDateTime now = LocalDateTime.now();
        GeneratedKeyHolder key = new GeneratedKeyHolder();
        jdbc.sql("""
                        INSERT INTO TT_USER (USER_ALIAS, PASSWORD, TITLE, FIRST_NAME, MOBILE_NUMBER, MOBILE_NUMBER1, EMAIL,
                            GENDER, MARITAL_STATUS, USER_TYPE, APPROVAL_ID, CREATION_TIME, LAST_MOD_TIME, USER_STATUS,
                            DISABLE_SIGNIN, IMPORT_PNR, TRANSFER_PNR, USER_SCOPE_TYPE)
                        VALUES (?, ?, 0, ?, ?, ?, ?, 0, 0, ?, ?, ?, ?, 0, 0, ?, NULL, 0)""")
                .param(staff.userName()).param(passwordHash).param(staff.name()).param(staff.phone())
                .param(staff.secondaryPhone()).param(staff.email()).param(staff.userType()).param(staff.approverId())
                .param(now).param(now).param(staff.importPnr() ? 1 : 0)
                .update(key, "USER_ID");
        int id = Objects.requireNonNull(key.getKey()).intValue();
        jdbc.sql("""
                        INSERT INTO TT_TS_USER_STAFF (USER_ID, STAFF_CODE, DEPARTMENT, DESIGNATION, IS_UNDERCUT,
                            UNDERCUT_BELOW_NET_PRICE, STATUS, APPROVAL_USER_ID, APPROVAL_STATUS)
                        VALUES (?, ?, 0, 0, ?, ?, 0, ?, 0)""")
                .param(id).param("EMP" + id).param(flag(staff.undercut())).param(flag(staff.undercutBelowNetPrice()))
                .param(approvalUserId)
                .update();
        insertLinks(id, staff);
        return id;
    }

    /** Replaces everything but the password; {@code approval} also decides whether the user can log in. */
    public void update(int id, StaffData staff, Approval approval, boolean odrScope) {
        jdbc.sql("""
                        UPDATE TT_USER SET USER_ALIAS = ?, FIRST_NAME = ?, MOBILE_NUMBER = ?, MOBILE_NUMBER1 = ?, EMAIL = ?,
                            USER_TYPE = ?, APPROVAL_ID = ?, IMPORT_PNR = ?, USER_SCOPE_TYPE = ?
                        WHERE USER_ID = ?""")
                .param(staff.userName()).param(staff.name()).param(staff.phone()).param(staff.secondaryPhone())
                .param(staff.email()).param(staff.userType()).param(staff.approverId())
                .param(staff.importPnr() ? 1 : null).param(odrScope ? 1 : 0).param(id)
                .update();
        jdbc.sql("UPDATE TT_TS_USER_STAFF SET IS_UNDERCUT = ?, UNDERCUT_BELOW_NET_PRICE = ? WHERE USER_ID = ?")
                .param(flag(staff.undercut())).param(flag(staff.undercutBelowNetPrice())).param(id)
                .update();
        updateApproval(id, approval);
        for (String table : List.of("TT_GROUP_USER_MAPPING", "TT_USER_OPERATING_COUNTRY_MAPPING",
                "TT_TS_STAFF_DEPARTMENT_MAPPING", "TT_TS_USER_ROLES", "TT_TS_USER_ROLE_MAP")) {
            jdbc.sql("DELETE FROM " + table + " WHERE USER_ID = ?").param(id).update();
        }
        insertLinks(id, staff);
    }

    /** {@code DISABLE_SIGNIN} and {@code USER_STATUS} are 1 for a user who can log in. */
    public void updateApproval(int id, Approval approval) {
        LocalDateTime now = LocalDateTime.now();
        jdbc.sql("""
                        UPDATE TT_TS_USER_STAFF SET APPROVAL_STATUS = ?, STATUS = ?, APPROVAL_REMARKS = ?, APPROVAL_DATE = ?,
                            APPROVAL_BY = ?
                        WHERE USER_ID = ?""")
                .param(approval.approvalStatus()).param(approval.status()).param(approval.remarks())
                .param(approval.decidedBy() == null ? null : now)
                .param(approval.decidedBy() == null ? 0 : approval.decidedBy()).param(id)
                .update();
        jdbc.sql("UPDATE TT_USER SET DISABLE_SIGNIN = ?, USER_STATUS = ?, LAST_MOD_TIME = ? WHERE USER_ID = ?")
                .param(approval.status()).param(approval.status()).param(now).param(id)
                .update();
    }

    public void updateStatus(int id, int status) {
        jdbc.sql("UPDATE TT_TS_USER_STAFF SET STATUS = ? WHERE USER_ID = ?").param(status).param(id).update();
        jdbc.sql("UPDATE TT_USER SET DISABLE_SIGNIN = ?, LAST_MOD_TIME = ? WHERE USER_ID = ?")
                .param(status).param(LocalDateTime.now()).param(id).update();
    }

    private void insertLinks(int id, StaffData staff) {
        insertLinks("INSERT INTO TT_USER_OPERATING_COUNTRY_MAPPING (USER_ID, GROUP_ID) VALUES (?, ?)", id, staff.countryIds());
        insertLinks("INSERT INTO TT_GROUP_USER_MAPPING (USER_ID, GROUP_ID) VALUES (?, ?)", id, staff.branchIds());
        insertLinks("INSERT INTO TT_TS_STAFF_DEPARTMENT_MAPPING (USER_ID, CONTENT_ID) VALUES (?, ?)", id, staff.departmentIds());
        insertLinks("INSERT INTO TT_TS_USER_ROLES (USER_ID, ROLE_ID) VALUES (?, ?)", id, List.of(staff.roleIds().getFirst()));
        insertLinks("INSERT INTO TT_TS_USER_ROLE_MAP (USER_ID, ROLE_ID) VALUES (?, ?)", id, staff.roleIds());
    }

    private void insertLinks(String sql, int id, List<Integer> targets) {
        for (int target : targets) {
            jdbc.sql(sql).param(id).param(target).update();
        }
    }

    private static Integer flag(Boolean value) {
        return value == null ? null : value ? 1 : 0;
    }

    private static String marks(int count) {
        return String.join(", ", Collections.nCopies(count, "?"));
    }
}
