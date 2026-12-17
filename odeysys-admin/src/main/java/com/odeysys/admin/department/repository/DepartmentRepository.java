package com.odeysys.admin.department.repository;

import com.odeysys.admin.department.dto.DepartmentRow;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * {@code TT_TS_DEPARTMENT} and its queue and staff mappings, with the filters of legacy {@code DepartmentDaoImpl}.
 * Parameters are bound (legacy concatenated the searched name into HQL).
 */
@Repository
@RequiredArgsConstructor
public class DepartmentRepository {

    private final JdbcClient jdbc;

    public record Department(int id, String name, Integer status, String approvalRemarks) {
    }

    /** Null {@code name} or {@code approvalUserId} means no filter; status -1 means "every status but deleted". */
    public record Filter(String name, int status, Integer approvalUserId) {
    }

    /** {@code approvedBy} null keeps the stored approver and approval date. */
    public record Update(int id, String name, int status, int approvalStatus, String remarks, Integer approvedBy,
                         int updatedBy) {
    }

    public long count(Filter filter) {
        List<Object> params = new ArrayList<>();
        String where = where(filter, params);
        return jdbc.sql("SELECT COUNT(*) FROM TT_TS_DEPARTMENT" + where).params(params).query(Long.class).single();
    }

    /** One page, or every row when {@code limit} is null. */
    public List<DepartmentRow> search(Filter filter, Integer limit, long offset) {
        List<Object> params = new ArrayList<>();
        String sql = "SELECT DEPARTMENT, CONTENT_ID, STATUS, APPROVAL_STATUS FROM TT_TS_DEPARTMENT"
                + where(filter, params) + " ORDER BY DEPARTMENT, LAST_MOD_TIME DESC";
        if (limit != null) {
            sql += " LIMIT ? OFFSET ?";
            params.add(limit);
            params.add(offset);
        }
        return jdbc.sql(sql).params(params)
                .query((rs, i) -> new DepartmentRow(rs.getString(1), rs.getInt(2),
                        rs.getObject(3, Integer.class), rs.getObject(4, Integer.class)))
                .list();
    }

    private static String where(Filter filter, List<Object> params) {
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        if (filter.name() != null && !filter.name().isEmpty()) {
            where.append(" AND DEPARTMENT LIKE ?");
            params.add("%" + escapeLike(filter.name().trim()) + "%");
        }
        if (filter.approvalUserId() != null) {
            where.append(" AND APPROVAL_USER_ID = ?");
            params.add(filter.approvalUserId());
        }
        if (filter.status() > -1) {
            where.append(" AND STATUS = ?");
            params.add(filter.status());
        } else if (filter.status() == -1) {
            where.append(" AND STATUS <> -1");
        }
        return where.toString();
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    /** Deleted departments (status -1) are returned too. */
    public Optional<Department> findById(int id) {
        return jdbc.sql("SELECT CONTENT_ID, DEPARTMENT, STATUS, APPROVAL_REMARKS FROM TT_TS_DEPARTMENT WHERE CONTENT_ID = ?")
                .param(id)
                .query((rs, i) -> new Department(rs.getInt(1), rs.getString(2), rs.getObject(3, Integer.class),
                        rs.getString(4)))
                .optional();
    }

    public List<Integer> findQueueIds(int id) {
        return jdbc.sql("SELECT QUEUE_ID FROM TT_TS_DEPARTMENT_QUEUE_MAPPING WHERE CONTENT_ID = ? ORDER BY QUEUE_ID")
                .param(id).query(Integer.class).list();
    }

    public boolean nameExists(String name) {
        return jdbc.sql("SELECT COUNT(*) FROM TT_TS_DEPARTMENT WHERE DEPARTMENT = ? AND STATUS <> -1")
                .param(name).query(Long.class).single() > 0;
    }

    public boolean hasStaff(int id) {
        return jdbc.sql("SELECT COUNT(*) FROM TT_TS_STAFF_DEPARTMENT_MAPPING WHERE CONTENT_ID = ?")
                .param(id).query(Long.class).single() > 0;
    }

    /** A new department is inactive and waits for approval. */
    public void insert(int id, String name, int siteId, Integer approvalUserId, int userId) {
        LocalDateTime now = LocalDateTime.now();
        jdbc.sql("""
                        INSERT INTO TT_TS_DEPARTMENT (CONTENT_ID, DEPARTMENT, STATUS, CREATION_TIME, LAST_MOD_TIME,
                            CREATED_BY, LAST_UPDATED_BY, SITE_ID, APPROVAL_USER_ID, APPROVAL_STATUS)
                        VALUES (?, ?, 0, ?, ?, ?, ?, ?, ?, 0)""")
                .param(id).param(name).param(now).param(now).param(userId).param(userId).param(siteId)
                .param(approvalUserId)
                .update();
    }

    public void update(Update update) {
        LocalDateTime now = LocalDateTime.now();
        jdbc.sql("""
                        UPDATE TT_TS_DEPARTMENT SET DEPARTMENT = ?, STATUS = ?, APPROVAL_STATUS = ?, APPROVAL_REMARKS = ?,
                            LAST_MOD_TIME = ?, LAST_UPDATED_BY = ?
                        WHERE CONTENT_ID = ?""")
                .param(update.name()).param(update.status()).param(update.approvalStatus()).param(update.remarks())
                .param(now).param(update.updatedBy()).param(update.id())
                .update();
        if (update.approvedBy() != null) {
            jdbc.sql("UPDATE TT_TS_DEPARTMENT SET APPROVAL_DATE = ?, APPROVAL_BY = ? WHERE CONTENT_ID = ?")
                    .param(now).param(update.approvedBy()).param(update.id()).update();
        }
    }

    public void replaceQueues(int id, Collection<Integer> queueIds) {
        jdbc.sql("DELETE FROM TT_TS_DEPARTMENT_QUEUE_MAPPING WHERE CONTENT_ID = ?").param(id).update();
        for (Integer queueId : queueIds) {
            jdbc.sql("INSERT INTO TT_TS_DEPARTMENT_QUEUE_MAPPING (CONTENT_ID, QUEUE_ID) VALUES (?, ?)")
                    .param(id).param(queueId).update();
        }
    }

    public void updateApproval(int id, int approvalStatus, int status, String remarks, int userId) {
        LocalDateTime now = LocalDateTime.now();
        jdbc.sql("""
                        UPDATE TT_TS_DEPARTMENT SET APPROVAL_STATUS = ?, STATUS = ?, APPROVAL_REMARKS = ?,
                            APPROVAL_DATE = ?, APPROVAL_BY = ?, LAST_MOD_TIME = ?
                        WHERE CONTENT_ID = ?""")
                .param(approvalStatus).param(status).param(remarks).param(now).param(userId).param(now).param(id)
                .update();
    }

    public void updateStatus(int id, int status) {
        jdbc.sql("UPDATE TT_TS_DEPARTMENT SET STATUS = ?, LAST_MOD_TIME = ? WHERE CONTENT_ID = ?")
                .param(status).param(LocalDateTime.now()).param(id).update();
    }
}
