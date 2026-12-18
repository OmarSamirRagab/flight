package com.odeysys.admin.agencyassignment.repository;

import com.odeysys.admin.agencyassignment.dto.AssignmentRow;
import com.odeysys.admin.common.dto.IdName;
import com.odeysys.admin.common.repository.Page;
import com.odeysys.common.web.PaginatedResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/**
 * An attribute of an agency category is assigned at most once ({@code TT_AGENCY_ATTRIBUTE_ASSIGNMENTS}); the agencies that
 * have it are in {@code TT_AGENCY_ASSIGNED_ATTRIBUTES}.
 */
@Repository
@RequiredArgsConstructor
public class AgencyAssignmentRepository {

    private static final String FROM = " FROM TT_AGENCY_ATTRIBUTE_ASSIGNMENTS a"
            + " JOIN TT_ORG_CATEGORY_ATTRIBUTES ca ON ca.CATEGORY_ATTRIBUTE_ID = a.CATEGORY_ATTRIBUTE_ID"
            + " JOIN TT_ORG_CATEGORIES c ON c.CATEGORY_ID = ca.CATEGORY_ID";

    /** Agency {@code g} has an attribute of the category, other than {@code :except}. */
    private static final String IN_CATEGORY = " EXISTS (SELECT 1 FROM TT_AGENCY_ASSIGNED_ATTRIBUTES x"
            + " JOIN TT_ORG_CATEGORY_ATTRIBUTES y ON y.CATEGORY_ATTRIBUTE_ID = x.CATEGORY_ATTRIBUTE_ID"
            + " WHERE x.AGENCY_ID = g.GROUP_ID AND y.CATEGORY_ID = :category AND x.CATEGORY_ATTRIBUTE_ID <> :except)";

    private static final String ACTIVE_OF_BRANCHES = " FROM TT_USER_GROUP g JOIN TT_ORGANIZATION o ON o.GROUP_ID = g.GROUP_ID"
            + " WHERE g.PARENT_GROUP IN (:branches) AND o.STATUS = 1 AND o.APPROVAL_STATUS = 1";

    private final JdbcClient jdbc;

    public record Category(int id, String name, boolean active, boolean multiSelect) {
    }

    public record Attribute(int id, String name, boolean active) {
    }

    public record Assignment(int id, int status, Attribute attribute, Category category) {
    }

    public record AssignedAgency(String agencyName, String agencyCode, String categoryName, String attributeName, int status) {
    }

    /** Null or empty ids mean any; a negative status any. */
    public record Filter(List<Integer> categoryIds, List<Integer> attributeIds, int status) {
    }

    public PaginatedResponse<AssignmentRow> search(Filter filter, Page page) {
        List<Object> params = new ArrayList<>();
        String where = where(filter, params);
        long total = jdbc.sql("SELECT COUNT(*)" + FROM + where).params(params).query(Long.class).single();
        String sql = page.limit("SELECT a.ATTRIBUTE_ASSIGNMENT_ID, a.STATUS, c.CATEGORY_NAME, ca.ATTRIBUTE_NAME" + FROM + where
                + " ORDER BY a.ATTRIBUTE_ASSIGNMENT_ID", params);
        return new PaginatedResponse<>(jdbc.sql(sql).params(params)
                .query((rs, i) -> new AssignmentRow(rs.getInt(1), rs.getInt(2), rs.getString(3), rs.getString(4)))
                .list(), total);
    }

    public List<AssignedAgency> findAssignedAgencies(Filter filter) {
        List<Object> params = new ArrayList<>();
        String sql = "SELECT g.GROUP_NAME, o.ORGANIZATION_ID, c.CATEGORY_NAME, ca.ATTRIBUTE_NAME, a.STATUS" + FROM
                + " JOIN TT_AGENCY_ASSIGNED_ATTRIBUTES s ON s.ATTRIBUTE_ASSIGNMENT_ID = a.ATTRIBUTE_ASSIGNMENT_ID"
                + " JOIN TT_ORGANIZATION o ON o.GROUP_ID = s.AGENCY_ID"
                + " JOIN TT_USER_GROUP g ON g.GROUP_ID = s.AGENCY_ID" + where(filter, params)
                + " ORDER BY c.CATEGORY_NAME, ca.ATTRIBUTE_NAME, g.GROUP_NAME, o.ORGANIZATION_ID";
        return jdbc.sql(sql).params(params)
                .query((rs, i) -> new AssignedAgency(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getInt(5)))
                .list();
    }

    private static String where(Filter filter, List<Object> params) {
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        in(where, "c.CATEGORY_ID", filter.categoryIds(), params);
        in(where, "ca.CATEGORY_ATTRIBUTE_ID", filter.attributeIds(), params);
        if (filter.status() >= 0) {
            where.append(" AND a.STATUS = ?");
            params.add(filter.status());
        }
        return where.toString();
    }

    private static void in(StringBuilder where, String column, List<Integer> ids, List<Object> params) {
        if (ids != null && !ids.isEmpty()) {
            where.append(" AND ").append(column).append(" IN (")
                    .append(String.join(", ", Collections.nCopies(ids.size(), "?"))).append(')');
            params.addAll(ids);
        }
    }

    public Optional<Assignment> find(int id) {
        return jdbc.sql("SELECT a.ATTRIBUTE_ASSIGNMENT_ID, a.STATUS, ca.CATEGORY_ATTRIBUTE_ID, ca.ATTRIBUTE_NAME, ca.STATUS,"
                        + " c.CATEGORY_ID, c.CATEGORY_NAME, c.STATUS, c.IS_MULTI_SELECT" + FROM
                        + " WHERE a.ATTRIBUTE_ASSIGNMENT_ID = ?")
                .param(id)
                .query((rs, i) -> new Assignment(rs.getInt(1), rs.getInt(2), attribute(rs, 3), category(rs, 6)))
                .optional();
    }

    /**
     * Locks the category until the end of the transaction, so that no two changes give an agency two attributes of a
     * category with a single choice.
     */
    public Optional<Category> lockCategory(int id) {
        return jdbc.sql("""
                        SELECT CATEGORY_ID, CATEGORY_NAME, STATUS, IS_MULTI_SELECT FROM TT_ORG_CATEGORIES
                        WHERE CATEGORY_ID = ? FOR UPDATE""")
                .param(id)
                .query((rs, i) -> category(rs, 1))
                .optional();
    }

    public List<Attribute> findAttributes(int categoryId) {
        return jdbc.sql("""
                        SELECT CATEGORY_ATTRIBUTE_ID, ATTRIBUTE_NAME, STATUS FROM TT_ORG_CATEGORY_ATTRIBUTES
                        WHERE CATEGORY_ID = ?""")
                .param(categoryId)
                .query((rs, i) -> attribute(rs, 1))
                .list();
    }

    private static Category category(ResultSet rs, int column) throws SQLException {
        return new Category(rs.getInt(column), rs.getString(column + 1), active(rs, column + 2), rs.getBoolean(column + 3));
    }

    private static Attribute attribute(ResultSet rs, int column) throws SQLException {
        return new Attribute(rs.getInt(column), rs.getString(column + 1), active(rs, column + 2));
    }

    /** No status counts as active, as in legacy. */
    private static boolean active(ResultSet rs, int column) throws SQLException {
        return rs.getBoolean(column) || rs.wasNull();
    }

    public boolean isAssigned(int attributeId) {
        return jdbc.sql("SELECT COUNT(*) FROM TT_AGENCY_ATTRIBUTE_ASSIGNMENTS WHERE CATEGORY_ATTRIBUTE_ID = ?")
                .param(attributeId).query(Long.class).single() > 0;
    }

    public int insert(int attributeId, int userId) {
        GeneratedKeyHolder key = new GeneratedKeyHolder();
        jdbc.sql("""
                        INSERT INTO TT_AGENCY_ATTRIBUTE_ASSIGNMENTS (CATEGORY_ATTRIBUTE_ID, STATUS, CREATION_TIME, CREATED_BY,
                            LAST_MOD_TIME, LAST_MODIFIED_BY)
                        VALUES (?, 1, NOW(), ?, NOW(), ?)""")
                .param(attributeId).param(userId).param(userId)
                .update(key, "ATTRIBUTE_ASSIGNMENT_ID");
        return key.getKey().intValue();
    }

    public void touch(int id, int userId) {
        jdbc.sql("""
                        UPDATE TT_AGENCY_ATTRIBUTE_ASSIGNMENTS SET LAST_MODIFIED_BY = ?, LAST_MOD_TIME = NOW()
                        WHERE ATTRIBUTE_ASSIGNMENT_ID = ?""")
                .param(userId).param(id)
                .update();
    }

    public void updateStatus(int id, int status, int userId) {
        jdbc.sql("""
                        UPDATE TT_AGENCY_ATTRIBUTE_ASSIGNMENTS SET STATUS = ?, LAST_MODIFIED_BY = ?, LAST_MOD_TIME = NOW()
                        WHERE ATTRIBUTE_ASSIGNMENT_ID = ?""")
                .param(status).param(userId).param(id)
                .update();
    }

    public void delete(int id) {
        jdbc.sql("DELETE FROM TT_AGENCY_ATTRIBUTE_ASSIGNMENTS WHERE ATTRIBUTE_ASSIGNMENT_ID = ?").param(id).update();
    }

    /** How many of the ids are agencies of the branches. */
    public int countAgencies(List<Integer> agencyIds, List<Integer> branchIds) {
        return jdbc.sql("""
                        SELECT COUNT(DISTINCT g.GROUP_ID) FROM TT_USER_GROUP g JOIN TT_ORGANIZATION o ON o.GROUP_ID = g.GROUP_ID
                        WHERE o.ORGANIZATION_TYPE = 3 AND g.GROUP_ID IN (:agencies) AND g.PARENT_GROUP IN (:branches)""")
                .param("agencies", agencyIds).param("branches", branchIds)
                .query(Integer.class).single();
    }

    /** Whether one of the agencies has another attribute of the category. */
    public boolean hasOtherAttribute(Category category, Attribute attribute, List<Integer> agencyIds) {
        return jdbc.sql("SELECT COUNT(*) FROM TT_USER_GROUP g WHERE g.GROUP_ID IN (:agencies) AND" + IN_CATEGORY)
                .param("agencies", agencyIds).param("category", category.id()).param("except", attribute.id())
                .query(Long.class).single() > 0;
    }

    /** Whether an active agency of the branches has no attribute of the category; having {@code except} does not count. */
    public boolean hasFreeAgency(Category category, List<Integer> branchIds, int except) {
        return jdbc.sql("SELECT COUNT(*)" + ACTIVE_OF_BRANCHES + " AND NOT" + IN_CATEGORY)
                .param("branches", branchIds).param("category", category.id()).param("except", except)
                .query(Long.class).single() > 0;
    }

    /**
     * Gives the attribute to the active agencies of the branches that do not have it; in a category with a single choice only
     * to those without another attribute of it.
     */
    public void assignAll(int id, Category category, Attribute attribute, List<Integer> branchIds, int userId) {
        String sql = insertAgencies(ACTIVE_OF_BRANCHES);
        JdbcClient.StatementSpec statement = category.multiSelect() ? jdbc.sql(sql)
                : jdbc.sql(sql + " AND NOT" + IN_CATEGORY).param("category", category.id()).param("except", attribute.id());
        statement.param("id", id).param("attribute", attribute.id()).param("user", userId).param("branches", branchIds).update();
    }

    /** Gives the attribute to those of the agencies that do not have it. */
    public void assign(int id, Attribute attribute, List<Integer> agencyIds, int userId) {
        jdbc.sql(insertAgencies(" FROM TT_USER_GROUP g WHERE g.GROUP_ID IN (:agencies)"))
                .param("id", id).param("attribute", attribute.id()).param("user", userId).param("agencies", agencyIds)
                .update();
    }

    private static String insertAgencies(String agencies) {
        return "INSERT INTO TT_AGENCY_ASSIGNED_ATTRIBUTES (ATTRIBUTE_ASSIGNMENT_ID, AGENCY_ID, CATEGORY_ATTRIBUTE_ID, CREATED_BY,"
                + " CREATION_TIME) SELECT :id, g.GROUP_ID, :attribute, :user, NOW()" + agencies
                + " AND NOT EXISTS (SELECT 1 FROM TT_AGENCY_ASSIGNED_ATTRIBUTES z"
                + " WHERE z.AGENCY_ID = g.GROUP_ID AND z.CATEGORY_ATTRIBUTE_ID = :attribute)";
    }

    public void unassign(int id, List<Integer> agencyIds) {
        jdbc.sql("DELETE FROM TT_AGENCY_ASSIGNED_ATTRIBUTES WHERE ATTRIBUTE_ASSIGNMENT_ID = :id AND AGENCY_ID IN (:agencies)")
                .param("id", id).param("agencies", agencyIds)
                .update();
    }

    public void unassignAll(int id) {
        jdbc.sql("DELETE FROM TT_AGENCY_ASSIGNED_ATTRIBUTES WHERE ATTRIBUTE_ASSIGNMENT_ID = ?").param(id).update();
    }

    /** Whether the assignment would keep an agency without these. */
    public boolean hasOtherAgency(int id, List<Integer> agencyIds) {
        return jdbc.sql("""
                        SELECT COUNT(*) FROM TT_AGENCY_ASSIGNED_ATTRIBUTES
                        WHERE ATTRIBUTE_ASSIGNMENT_ID = :id AND AGENCY_ID NOT IN (:agencies)""")
                .param("id", id).param("agencies", agencyIds)
                .query(Long.class).single() > 0;
    }

    public List<IdName> findAgencies(int id) {
        return names("""
                SELECT g.GROUP_ID, g.GROUP_NAME FROM TT_AGENCY_ASSIGNED_ATTRIBUTES s
                JOIN TT_USER_GROUP g ON g.GROUP_ID = s.AGENCY_ID
                WHERE s.ATTRIBUTE_ASSIGNMENT_ID = ? ORDER BY g.GROUP_NAME, g.GROUP_ID""", id);
    }

    public List<IdName> findBranches(int id) {
        return names("""
                SELECT DISTINCT b.GROUP_ID, b.GROUP_NAME FROM TT_AGENCY_ASSIGNED_ATTRIBUTES s
                JOIN TT_USER_GROUP g ON g.GROUP_ID = s.AGENCY_ID
                JOIN TT_USER_GROUP b ON b.GROUP_ID = g.PARENT_GROUP
                WHERE s.ATTRIBUTE_ASSIGNMENT_ID = ? ORDER BY b.GROUP_NAME, b.GROUP_ID""", id);
    }

    public List<IdName> findCountries(int id) {
        return names("""
                SELECT DISTINCT n.COUNTRY_ID, n.COUNTRY_NAME FROM TT_AGENCY_ASSIGNED_ATTRIBUTES s
                JOIN TT_ORGANIZATION o ON o.GROUP_ID = s.AGENCY_ID
                JOIN TT_COUNTRY n ON n.COUNTRY_ID = o.COUNTRY_ID
                WHERE s.ATTRIBUTE_ASSIGNMENT_ID = ? ORDER BY n.COUNTRY_NAME, n.COUNTRY_ID""", id);
    }

    private List<IdName> names(String sql, int id) {
        return jdbc.sql(sql).param(id).query((rs, i) -> new IdName(rs.getInt(1), rs.getString(2))).list();
    }
}
