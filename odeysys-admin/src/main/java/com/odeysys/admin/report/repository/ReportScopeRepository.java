package com.odeysys.admin.report.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Look-ups of {@code ReportScopeService}. */
@Repository
@RequiredArgsConstructor
public class ReportScopeRepository {

    private final JdbcClient jdbc;

    /** Group ids of the branches the user is assigned to (legacy {@code GET_BRANCH_BY_USER_ID}). */
    public List<Integer> findAssignedBranches(int userId) {
        return jdbc.sql("""
                        SELECT DISTINCT m.GROUP_ID FROM TT_ORGANIZATION o
                        JOIN TT_GROUP_USER_MAPPING m ON m.GROUP_ID = o.GROUP_ID
                        WHERE m.USER_ID = ? AND m.GROUP_ID > 0 ORDER BY m.GROUP_ID""")
                .param(userId).query(Integer.class).list();
    }

    /** Group ids of every agency, inactive ones too, of the branches (legacy {@code GET_ALL_AGENCIES_BY_BRANCH_ID}). */
    public List<Integer> findAgenciesOf(List<Integer> branchIds) {
        return jdbc.sql("SELECT DISTINCT g.GROUP_ID FROM TT_USER_GROUP g JOIN TT_ORGANIZATION o ON o.GROUP_ID = g.GROUP_ID"
                        + " WHERE o.ORGANIZATION_TYPE = 3 AND g.PARENT_GROUP IN ("
                        + String.join(", ", Collections.nCopies(branchIds.size(), "?")) + ")")
                .params(List.copyOf(branchIds)).query(Integer.class).list();
    }

    /** Organization codes of the groups of the given type (2 branch, 3 agency), ordered. */
    public List<String> findOrganizationCodes(List<Integer> groupIds, int organizationType) {
        if (groupIds.isEmpty()) {
            return List.of();
        }
        List<Object> params = new ArrayList<>(groupIds);
        params.add(organizationType);
        return jdbc.sql("SELECT ORGANIZATION_ID FROM TT_ORGANIZATION WHERE GROUP_ID IN ("
                        + String.join(", ", groupIds.stream().map(id -> "?").toList())
                        + ") AND ORGANIZATION_TYPE = ? ORDER BY ORGANIZATION_ID")
                .params(params).query(String.class).list();
    }
}
