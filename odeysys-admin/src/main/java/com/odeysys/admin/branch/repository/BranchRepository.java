package com.odeysys.admin.branch.repository;

import com.odeysys.admin.branch.dto.BranchOption;
import com.odeysys.admin.common.dto.IdName;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Organizations of type 2 ({@code TT_ORGANIZATION}) with their group; its parent is the operating country. */
@Repository
@RequiredArgsConstructor
public class BranchRepository {

    private static final String FROM = " FROM TT_ORGANIZATION o JOIN TT_USER_GROUP g ON g.GROUP_ID = o.GROUP_ID"
            + " WHERE o.ORGANIZATION_TYPE = 2";

    private final JdbcClient jdbc;

    /**
     * @param status -1 means any
     * @param userId only branches this user is assigned to; null for all
     */
    public List<BranchOption> findOptions(int status, Integer userId) {
        List<Object> params = new ArrayList<>();
        String sql = "SELECT g.GROUP_NAME, o.ORGANIZATION_ID, g.GROUP_ID" + FROM;
        if (status != -1) {
            sql += " AND o.STATUS = ?";
            params.add(status);
        }
        if (userId != null) {
            sql += " AND EXISTS (SELECT 1 FROM TT_GROUP_USER_MAPPING m WHERE m.GROUP_ID = g.GROUP_ID AND m.USER_ID = ?)";
            params.add(userId);
        }
        return jdbc.sql(sql + " ORDER BY g.GROUP_NAME, g.GROUP_ID").params(params)
                .query((rs, i) -> new BranchOption(rs.getString(1), rs.getString(2), rs.getInt(3)))
                .list();
    }

    /** Active and approved branches, by name. */
    public List<IdName> findUsableByCountries(List<Integer> countryIds) {
        return jdbc.sql("SELECT g.GROUP_ID, g.GROUP_NAME" + FROM
                        + " AND o.STATUS = 1 AND o.APPROVAL_STATUS = 1 AND g.PARENT_GROUP IN ("
                        + String.join(", ", Collections.nCopies(countryIds.size(), "?")) + ") ORDER BY g.GROUP_NAME, g.GROUP_ID")
                .params(countryIds)
                .query((rs, i) -> new IdName(rs.getInt(1), rs.getString(2)))
                .list();
    }
}
