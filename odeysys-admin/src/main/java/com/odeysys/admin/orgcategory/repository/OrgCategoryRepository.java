package com.odeysys.admin.orgcategory.repository;

import com.odeysys.admin.common.repository.LikePattern;
import com.odeysys.admin.common.repository.Page;
import com.odeysys.admin.orgcategory.dto.OrgCategory;
import com.odeysys.common.web.PaginatedResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** {@code TT_ORG_CATEGORIES} and their attributes in {@code TT_ORG_CATEGORY_ATTRIBUTES}. */
@Repository
@RequiredArgsConstructor
public class OrgCategoryRepository {

    private static final String SELECT = """
            SELECT CATEGORY_ID, CATEGORY_NAME, IS_MANDATORY, IS_MULTI_SELECT, HAS_DEFAULT_VALUE, STATUS, CAN_EDIT
            FROM TT_ORG_CATEGORIES""";

    private final JdbcClient jdbc;

    /** Null means any. */
    public record Filter(String name, Boolean mandatory, Boolean multiselect, Boolean haveDefaultValue, Boolean status,
                         Boolean canEdit) {

        public static Filter active() {
            return new Filter(null, null, null, null, true, null);
        }
    }

    public PaginatedResponse<OrgCategory> search(Filter filter, Page page) {
        List<Object> params = new ArrayList<>();
        String where = where(filter, params);
        long total = jdbc.sql("SELECT COUNT(*) FROM TT_ORG_CATEGORIES" + where).params(params).query(Long.class).single();
        String sql = page.limit(SELECT + where + " ORDER BY CATEGORY_ID", params);
        return new PaginatedResponse<>(withOptions(categories(jdbc.sql(sql).params(params))), total);
    }

    private static String where(Filter filter, List<Object> params) {
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        if (filter.name() != null && !filter.name().isEmpty()) {
            where.append(" AND CATEGORY_NAME LIKE ?");
            params.add(LikePattern.contains(filter.name()));
        }
        equal(where, "IS_MANDATORY", filter.mandatory(), params);
        equal(where, "IS_MULTI_SELECT", filter.multiselect(), params);
        equal(where, "HAS_DEFAULT_VALUE", filter.haveDefaultValue(), params);
        equal(where, "STATUS", filter.status(), params);
        equal(where, "CAN_EDIT", filter.canEdit(), params);
        return where.toString();
    }

    private static void equal(StringBuilder where, String column, Boolean value, List<Object> params) {
        if (value != null) {
            where.append(" AND ").append(column).append(" = ?");
            params.add(value);
        }
    }

    public Optional<OrgCategory> find(int id) {
        return withOptions(categories(jdbc.sql(SELECT + " WHERE CATEGORY_ID = ?").param(id))).stream().findFirst();
    }

    /** Waits for the changes of the category and of its assignments to agencies, which lock the same row. */
    public void lock(int id) {
        jdbc.sql("SELECT CATEGORY_ID FROM TT_ORG_CATEGORIES WHERE CATEGORY_ID = ? FOR UPDATE").param(id)
                .query(Integer.class).optional();
    }

    private static List<OrgCategory> categories(JdbcClient.StatementSpec statement) {
        return statement.query((rs, i) -> new OrgCategory(rs.getInt(1), rs.getString(2), rs.getObject(3, Boolean.class),
                rs.getObject(4, Boolean.class), rs.getObject(5, Boolean.class), List.of(), rs.getObject(6, Boolean.class),
                rs.getBoolean(7))).list();
    }

    private List<OrgCategory> withOptions(List<OrgCategory> categories) {
        if (categories.isEmpty()) {
            return categories;
        }
        Map<Integer, List<OrgCategory.Option>> options = new HashMap<>();
        jdbc.sql("""
                        SELECT CATEGORY_ID, CATEGORY_ATTRIBUTE_ID, ATTRIBUTE_NAME, STATUS, IS_DEFAULT FROM TT_ORG_CATEGORY_ATTRIBUTES
                        WHERE CATEGORY_ID IN (:categories) ORDER BY CATEGORY_ATTRIBUTE_ID""")
                .param("categories", categories.stream().map(OrgCategory::id).toList())
                .query(rs -> {
                    options.computeIfAbsent(rs.getInt(1), id -> new ArrayList<>()).add(new OrgCategory.Option(rs.getInt(2),
                            rs.getString(3), rs.getObject(4, Boolean.class), rs.getObject(5, Boolean.class)));
                });
        return categories.stream().map(one -> one.withOptions(options.getOrDefault(one.id(), List.of()))).toList();
    }

    public Set<Integer> findAssignedOptionIds() {
        return new HashSet<>(jdbc.sql("SELECT CATEGORY_ATTRIBUTE_ID FROM TT_AGENCY_ATTRIBUTE_ASSIGNMENTS").query(Integer.class).list());
    }

    public int insert(OrgCategory category) {
        GeneratedKeyHolder key = new GeneratedKeyHolder();
        jdbc.sql("""
                        INSERT INTO TT_ORG_CATEGORIES (CATEGORY_NAME, IS_MANDATORY, IS_MULTI_SELECT, HAS_DEFAULT_VALUE, STATUS, CAN_EDIT)
                        VALUES (?, ?, ?, ?, ?, ?)""")
                .param(category.name()).param(category.mandatory()).param(category.multiselect())
                .param(category.haveDefaultValue()).param(category.status()).param(category.canEdit())
                .update(key, "CATEGORY_ID");
        return key.getKey().intValue();
    }

    public void insertOption(int categoryId, OrgCategory.Option option) {
        jdbc.sql("INSERT INTO TT_ORG_CATEGORY_ATTRIBUTES (CATEGORY_ID, ATTRIBUTE_NAME, STATUS, IS_DEFAULT) VALUES (?, ?, ?, ?)")
                .param(categoryId).param(option.name()).param(option.status()).param(Boolean.TRUE.equals(option.isDefault()))
                .update();
    }

    /** A null {@code haveDefaultValue} or {@code canEdit} leaves the stored one. */
    public void update(int id, OrgCategory category) {
        jdbc.sql("""
                        UPDATE TT_ORG_CATEGORIES SET CATEGORY_NAME = ?, IS_MANDATORY = ?, IS_MULTI_SELECT = ?, STATUS = ?,
                            HAS_DEFAULT_VALUE = COALESCE(?, HAS_DEFAULT_VALUE), CAN_EDIT = COALESCE(?, CAN_EDIT)
                        WHERE CATEGORY_ID = ?""")
                .param(category.name()).param(category.mandatory()).param(category.multiselect()).param(category.status())
                .param(category.haveDefaultValue()).param(category.canEdit()).param(id)
                .update();
    }

    /** A null {@code isDefault} leaves the stored one. */
    public void updateOption(OrgCategory.Option option) {
        jdbc.sql("""
                        UPDATE TT_ORG_CATEGORY_ATTRIBUTES SET ATTRIBUTE_NAME = ?, STATUS = ?, IS_DEFAULT = COALESCE(?, IS_DEFAULT)
                        WHERE CATEGORY_ATTRIBUTE_ID = ?""")
                .param(option.name()).param(option.status()).param(option.isDefault()).param(option.id())
                .update();
    }

    public void updateStatus(int id, boolean status) {
        jdbc.sql("UPDATE TT_ORG_CATEGORIES SET STATUS = ? WHERE CATEGORY_ID = ?").param(status).param(id).update();
    }

    /** Whether an attribute is assigned to agencies, by an active assignment, while it or the category is inactive. */
    public boolean isInactiveButAssigned(int id) {
        return jdbc.sql("""
                        SELECT COUNT(*) FROM TT_AGENCY_ATTRIBUTE_ASSIGNMENTS a
                        JOIN TT_ORG_CATEGORY_ATTRIBUTES ca ON ca.CATEGORY_ATTRIBUTE_ID = a.CATEGORY_ATTRIBUTE_ID
                        JOIN TT_ORG_CATEGORIES c ON c.CATEGORY_ID = ca.CATEGORY_ID
                        WHERE c.CATEGORY_ID = ? AND a.STATUS = 1 AND (ca.STATUS = FALSE OR c.STATUS = FALSE)""")
                .param(id).query(Long.class).single() > 0;
    }

    /** Whether an agency has more than one attribute of the category. */
    public boolean hasAgencyWithSeveral(int id) {
        return jdbc.sql("""
                        SELECT COUNT(*) FROM (SELECT s.AGENCY_ID FROM TT_AGENCY_ASSIGNED_ATTRIBUTES s
                            JOIN TT_ORG_CATEGORY_ATTRIBUTES ca ON ca.CATEGORY_ATTRIBUTE_ID = s.CATEGORY_ATTRIBUTE_ID
                            WHERE ca.CATEGORY_ID = ? GROUP BY s.AGENCY_ID HAVING COUNT(*) > 1) several""")
                .param(id).query(Long.class).single() > 0;
    }
}
