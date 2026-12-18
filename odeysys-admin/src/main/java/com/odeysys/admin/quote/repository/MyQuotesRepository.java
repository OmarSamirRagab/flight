package com.odeysys.admin.quote.repository;

import com.odeysys.admin.agency.model.AgencyScope;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/** Changes of the saved quotes ({@code TT_TS_QUOTATION}); they are read by {@code QuotationReportRepository}. */
@Repository
@RequiredArgsConstructor
public class MyQuotesRepository {

    private final JdbcClient jdbc;

    /** False when there is no such quote in the branches of the scope. */
    public boolean updateStatus(String quotationId, int status, String remark, AgencyScope scope) {
        List<Object> params = new ArrayList<>(List.of(status, remark, LocalDateTime.now(), quotationId));
        String sql = "UPDATE TT_TS_QUOTATION SET STATUS = ?, REMARK = ?, LAST_MOD_TIME = ? WHERE QUOTATION_ID = ?";
        if (scope.branchesOfUserId() != null) {
            sql += " AND BRANCH_ID IN (SELECT m.GROUP_ID FROM TT_GROUP_USER_MAPPING m WHERE m.USER_ID = ?)";
            params.add(scope.branchesOfUserId());
        }
        return jdbc.sql(sql).params(params).update() > 0;
    }
}
