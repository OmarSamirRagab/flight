package com.odeysys.admin.topup.repository;

import com.odeysys.admin.common.repository.Page;
import com.odeysys.admin.topup.dto.TopUpRow;
import com.odeysys.admin.topup.model.TopUpPaymentType;
import com.odeysys.common.web.PaginatedResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** The top-ups ({@code ODEYSYS_AGENCY_ADVANCE_CREDIT} with {@code TT_TS_AGENCY_TOPUP}) of agencies and branches. */
@Repository
@RequiredArgsConstructor
public class TopUpSearchRepository {

    private static final int ALL = 5;
    private static final int APPROVED_BY_FINANCE = 3;
    private static final int REJECTED_BY_FINANCE = 4;
    private static final int LAST_STATUS = 7;
    /** Ids of the card gateways in {@code TT_TS_TRANSACTION}; such a top-up has no payment type. */
    private static final List<Integer> CARD_GATEWAYS = List.of(14, 16);

    private static final String FROM = """
             FROM ODEYSYS_AGENCY_ADVANCE_CREDIT ob
            JOIN TT_TS_AGENCY_TOPUP ta ON ta.TP_REF_NO = ob.RECEIPT_NO
            JOIN TT_ORGANIZATION o ON o.ORGANIZATION_ID = ob.CUSTOMER_CODE
            JOIN TT_USER_GROUP g ON g.GROUP_ID = o.GROUP_ID
            JOIN TT_USER_GROUP parent ON parent.GROUP_ID = g.PARENT_GROUP
            JOIN TT_TS_TRANSACTION t ON t.ID = (SELECT MAX(last.ID) FROM TT_TS_TRANSACTION last WHERE last.ORDER_ID = ta.ORDER_ID)
            LEFT JOIN TT_USER agent ON agent.USER_ID = ta.AGENT_ID
            LEFT JOIN TT_USER creator ON creator.USER_ID = ta.CREATED_BY""";
    private static final String COLUMNS = """
            SELECT CONCAT(ob.CUSTOMER_CODE, ' / ', parent.GROUP_NAME),
                CONCAT(g.GROUP_NAME, '/', COALESCE(agent.FIRST_NAME, creator.FIRST_NAME, '')),
                ob.PAYMENT_MODE, ob.PAYMENT_TYPE, COALESCE(ta.TOP_UP_REMARK, 'NA'), ta.REMARK, ob.APPROVED_BY, ob.BANK_REF_NO,
                ob.RECEIPT_NO, t.DOCUMENT_PATH, ob.AMOUNT, ob.ODEYSYS_STATUS, ob.CREATION_DATE, ob.CREATED_BY, ob.CUSTOMER_CODE,
                ob.APPROVED_DATE, t.PAYMENT_GATEWAY_ID""";

    private final JdbcClient jdbc;

    /**
     * Null means no filter, also an empty list of agencies.
     *
     * @param status           outside 0 to 7 means any
     * @param branchesOfUserId only top-ups of the branches this user is assigned to; null for any
     */
    public record Filter(int status, LocalDate from, LocalDate to, List<String> agencyCodes, String refNo, String receiptNo,
                         String paymentMode, TopUpPaymentType paymentType, Integer branchesOfUserId) {
    }

    /** Newest first. */
    public PaginatedResponse<TopUpRow> search(Filter filter, Page page) {
        List<Object> params = new ArrayList<>();
        String from = FROM + where(filter, params);
        long total = jdbc.sql("SELECT COUNT(*)" + from).params(params).query(Long.class).single();
        String sql = page.limit(COLUMNS + from + " ORDER BY ob.CREATION_DATE DESC, ob.RECEIPT_NO", params);
        return new PaginatedResponse<>(jdbc.sql(sql).params(params).query(TopUpSearchRepository::row).list(), total);
    }

    private static String where(Filter filter, List<Object> params) {
        StringBuilder where = new StringBuilder(" WHERE ob.CREATION_DATE >= ? AND ob.CREATION_DATE < ?");
        params.add(filter.from().atStartOfDay());
        params.add(filter.to().plusDays(1).atStartOfDay());
        appendStatus(where, filter.status(), params);
        if (filter.agencyCodes() != null && !filter.agencyCodes().isEmpty()) {
            where.append(" AND ta.AGENCY_ID IN (").append(String.join(", ", Collections.nCopies(filter.agencyCodes().size(), "?"))).append(")");
            params.addAll(filter.agencyCodes());
        }
        equal(where, params, "ob.RECEIPT_NO", filter.refNo());
        equal(where, params, "ob.BANK_REF_NO", filter.receiptNo());
        equal(where, params, "ob.PAYMENT_MODE", filter.paymentMode());
        if (filter.paymentType() != null) {
            where.append(" AND ob.PAYMENT_TYPE IN (?, ?)");
            params.addAll(filter.paymentType().getStoredValues());
        }
        if (filter.branchesOfUserId() != null) {
            where.append(" AND ta.BRANCH_ID IN (SELECT own.GROUP_ID FROM TT_GROUP_USER_MAPPING own WHERE own.USER_ID = ?)");
            params.add(filter.branchesOfUserId());
        }
        return where.toString();
    }

    /** Finance decides by {@code VERIFIED}: Y or N on a top-up that was approved here. */
    private static void appendStatus(StringBuilder where, int status, List<Object> params) {
        if (status < 0 || status > LAST_STATUS) {
            return;
        }
        if (status == ALL) {
            where.append(" AND ob.ODEYSYS_STATUS IN (0, 1, 2, 3, 4, 6, 7) AND ob.VERIFIED IN ('P', 'Y', 'N')");
            return;
        }
        where.append(" AND ob.ODEYSYS_STATUS = ? AND ob.VERIFIED = ?");
        params.add(status == APPROVED_BY_FINANCE || status == REJECTED_BY_FINANCE ? 1 : status);
        params.add(status == APPROVED_BY_FINANCE ? "Y" : status == REJECTED_BY_FINANCE ? "N" : "P");
    }

    private static void equal(StringBuilder where, List<Object> params, String column, String value) {
        if (value != null) {
            where.append(" AND ").append(column).append(" = ?");
            params.add(value);
        }
    }

    private static TopUpRow row(ResultSet rs, int index) throws SQLException {
        String type = rs.getString(4);
        if ((type == null || type.isBlank())) {
            type = CARD_GATEWAYS.contains(rs.getInt(17)) ? "Credit Card" : null;
        }
        return new TopUpRow(rs.getString(1), rs.getString(2), rs.getString(3), type, rs.getString(5), rs.getString(6),
                rs.getString(7), rs.getString(8), rs.getString(9), rs.getString(10), rs.getBigDecimal(11),
                rs.getObject(12, Integer.class), time(rs.getTimestamp(13)), rs.getString(14), rs.getString(15),
                time(rs.getTimestamp(16)));
    }

    private static String time(Timestamp value) {
        return value == null ? null : value.toLocalDateTime().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
    }
}
