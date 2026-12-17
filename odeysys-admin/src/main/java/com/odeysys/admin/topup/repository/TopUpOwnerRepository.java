package com.odeysys.admin.topup.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Whose wallet a top-up of the admin goes to, and what is known of it. */
@Repository
@RequiredArgsConstructor
public class TopUpOwnerRepository {

    private final JdbcClient jdbc;

    /** @param code organization code, e.g. BRN10; {@code currency} of its country */
    public record Branch(String code, String currency) {
    }

    /** @param branchesOfUserId only a branch this user is assigned to; null for any */
    public Optional<Branch> findBranch(long branchId, Integer branchesOfUserId) {
        List<Object> params = new ArrayList<>(List.of(branchId));
        String sql = """
                SELECT o.ORGANIZATION_ID, c.CURRENCY_CODE FROM TT_ORGANIZATION o
                JOIN TT_COUNTRY c ON c.COUNTRY_ID = o.COUNTRY_ID
                WHERE o.GROUP_ID = ? AND o.ORGANIZATION_ID LIKE 'BRN%'""";
        if (branchesOfUserId != null) {
            sql += " AND EXISTS (SELECT 1 FROM TT_GROUP_USER_MAPPING own WHERE own.GROUP_ID = o.GROUP_ID AND own.USER_ID = ?)";
            params.add(branchesOfUserId);
        }
        return jdbc.sql(sql + " LIMIT 1").params(params)
                .query((rs, i) -> new Branch(rs.getString(1), rs.getString(2))).optional();
    }

    public boolean isAgencyOfBranch(String agencyCode, long branchId) {
        return jdbc.sql("""
                        SELECT COUNT(*) FROM TT_ORGANIZATION o JOIN TT_USER_GROUP g ON g.GROUP_ID = o.GROUP_ID
                        WHERE o.ORGANIZATION_ID = ? AND g.PARENT_GROUP = ?""")
                .param(agencyCode).param(branchId).query(Long.class).single() > 0;
    }

    /** {@code TOPUP_AMOUNT_LIMIT} (a text column), locked until the transaction ends; empty when there is no wallet. */
    public Optional<String> lockTopUpLimit(String organization) {
        return jdbc.sql("SELECT COALESCE(TOPUP_AMOUNT_LIMIT, '') FROM TT_ORG_FIN_DETAIL WHERE ORGANIZATION_ID = ? FOR UPDATE")
                .param(organization).query(String.class).optional();
    }

    /** A top-up with this receipt number for the organization that is not rejected. */
    public boolean hasOpenTopUp(String organization, String receiptNumber) {
        return jdbc.sql("""
                        SELECT COUNT(*) FROM TT_TS_AGENCY_TOPUP ta JOIN ODEYSYS_AGENCY_ADVANCE_CREDIT ob ON ob.RECEIPT_NO = ta.TP_REF_NO
                        WHERE ob.CUSTOMER_CODE = ? AND ta.RECIEPT_NUMBER = ? AND ob.ODEYSYS_STATUS <> 2""")
                .param(organization).param(receiptNumber).query(Long.class).single() > 0;
    }
}
