package com.odeysys.admin.report.repository;

import com.odeysys.admin.report.dto.AgencyCategory;
import com.odeysys.admin.report.dto.AgencyCategory.Attribute;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The categories of agencies and their active attribute assignments; the rows of legacy procedure
 * {@code GET_ORGANIZATION_ASSIGNED_ATTRIBUTES_DETAILS}, grouped here instead of in JSON.
 */
@Repository
@RequiredArgsConstructor
public class AgencyCategoryRepository {

    private final JdbcClient jdbc;

    /** By organization code, then category; ordered by category and attribute id (legacy had no order). */
    public Map<String, List<AgencyCategory>> findByAgencies(List<String> organizationIds) {
        if (organizationIds.isEmpty()) {
            return Map.of();
        }
        record Line(String org, Integer categoryId, String categoryName, Integer attributeId, String attributeName) {
        }
        List<Line> lines = jdbc.sql("""
                        SELECT org.ORGANIZATION_ID, d.CATEGORY_ID, d.CATEGORY_NAME, c.CATEGORY_ATTRIBUTE_ID, c.ATTRIBUTE_NAME
                        FROM TT_ORGANIZATION org
                        JOIN TT_AGENCY_ASSIGNED_ATTRIBUTES a ON a.AGENCY_ID = org.GROUP_ID
                        JOIN TT_AGENCY_ATTRIBUTE_ASSIGNMENTS b ON a.ATTRIBUTE_ASSIGNMENT_ID = b.ATTRIBUTE_ASSIGNMENT_ID
                        JOIN TT_ORG_CATEGORY_ATTRIBUTES c ON c.CATEGORY_ATTRIBUTE_ID = b.CATEGORY_ATTRIBUTE_ID
                        JOIN TT_ORG_CATEGORIES d ON d.CATEGORY_ID = c.CATEGORY_ID
                        WHERE b.STATUS = 1 AND org.ORGANIZATION_ID IN (%s)
                        ORDER BY org.ORGANIZATION_ID, d.CATEGORY_ID, c.CATEGORY_ATTRIBUTE_ID"""
                        .formatted(String.join(", ", organizationIds.stream().map(id -> "?").toList())))
                .params(new ArrayList<Object>(organizationIds))
                .query((rs, i) -> new Line(rs.getString(1), rs.getObject(2, Integer.class), rs.getString(3),
                        rs.getObject(4, Integer.class), rs.getString(5)))
                .list();
        Map<String, Map<Integer, List<Line>>> grouped = new LinkedHashMap<>();
        lines.forEach(line -> grouped.computeIfAbsent(line.org(), org -> new LinkedHashMap<>())
                .computeIfAbsent(line.categoryId(), category -> new ArrayList<>()).add(line));
        Map<String, List<AgencyCategory>> categories = new LinkedHashMap<>();
        grouped.forEach((org, byCategory) -> categories.put(org, byCategory.values().stream()
                .map(category -> AgencyCategory.of(category.getFirst().categoryId(), category.getFirst().categoryName(),
                        category.stream().map(line -> new Attribute(line.attributeId(), line.attributeName())).toList()))
                .toList()));
        return categories;
    }
}
