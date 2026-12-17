package com.odeysys.admin.report.repository;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Whose rows an admin report shows, as legacy {@code ReportService.getUserSessionBean} and the report SQL decide: every
 * agency of the branches (agency id {@link #ALL_AGENCIES}), the agencies chosen, or with no agency the branches' own
 * rows. Built already limited to the user's scope by {@code ReportScopeService}.
 *
 * @param branchIds group ids of the branches
 * @param agencyIds group ids of the agencies
 */
public record ReportOwners(List<Integer> branchIds, List<Integer> agencyIds) {

    public static final int ALL_AGENCIES = -11;

    public static ReportOwners of(List<Integer> branchIds, List<Integer> agencyIds) {
        return new ReportOwners(branchIds == null ? List.of() : branchIds.stream().filter(Objects::nonNull).toList(),
                agencyIds == null ? List.of() : agencyIds.stream().filter(Objects::nonNull).toList());
    }

    /**
     * Appends {@code AND <organization column> IN (...)}; false when nothing can match (no branch and no agency).
     *
     * @param agencyColumn the agency's organization id
     * @param branchColumn the branch's organization id, for the branches' own rows
     * @param branchOwn    a condition added before the branch one (such as "no agency"), or ""
     */
    public boolean append(StringBuilder sql, List<Object> params, String agencyColumn, String branchColumn,
                          String branchOwn) {
        List<Integer> agencies = agencyIds.stream().filter(id -> id != ALL_AGENCIES).toList();
        if (agencyIds.contains(ALL_AGENCIES)) {
            if (branchIds.isEmpty()) {
                return false;
            }
            sql.append(" AND ").append(agencyColumn).append(" IN (SELECT org.ORGANIZATION_ID FROM TT_USER_GROUP gm")
                    .append(" JOIN TT_ORGANIZATION org ON org.GROUP_ID = gm.GROUP_ID")
                    .append(" WHERE org.ORGANIZATION_TYPE = 3 AND org.APPROVAL_STATUS = 1 AND org.STATUS = 1");
            in(sql, params, "gm.PARENT_GROUP", branchIds);
        } else if (!agencies.isEmpty()) {
            sql.append(" AND ").append(agencyColumn)
                    .append(" IN (SELECT org.ORGANIZATION_ID FROM TT_ORGANIZATION org WHERE org.ORGANIZATION_TYPE = 3");
            in(sql, params, "org.GROUP_ID", agencies);
        } else if (!branchIds.isEmpty()) {
            sql.append(branchOwn).append(" AND ").append(branchColumn)
                    .append(" IN (SELECT org.ORGANIZATION_ID FROM TT_ORGANIZATION org WHERE org.ORGANIZATION_TYPE = 2");
            in(sql, params, "org.GROUP_ID", branchIds);
        } else {
            return false;
        }
        sql.append(')');
        return true;
    }

    private static void in(StringBuilder sql, List<Object> params, String column, List<Integer> ids) {
        sql.append(" AND ").append(column).append(" IN (").append(String.join(", ", Collections.nCopies(ids.size(), "?")))
                .append(')');
        params.addAll(ids);
    }
}
