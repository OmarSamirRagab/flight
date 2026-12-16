package com.odeysys.common.flight.repository;

import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.service.CredentialCipher;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Read-only view of the supplier credentials an agency searches flights with: port of legacy
 * {@code OrganizationService.getServiceConfigCredential} for an agency ({@code orgType = "Agency"}), limited to the
 * flight product and to search PCCs, without the settlement card fields legacy also loaded.
 * <p>
 * A supplier counts when it is active and approved, offers the flight product, and is mapped for that product to
 * both the agency and its branch ({@code TT_ORG_PRODUCTS_SUPPLIER_MAP}). Its credentials are the agency's search
 * PCCs ({@code TT_ORG_PCC_MAP.PCC_CODE_TYPE = 0}) whose credential is active.
 */
@Slf4j
@Repository
public class SupplierAccountRepository {

    /** {@code TT_PRODUCT.PRODUCT_ID} of flights. */
    public static final int FLIGHT_PRODUCT_ID = 1;
    private static final int SEARCH_PCC = 0;

    private final JdbcClient jdbc;
    private final CredentialCipher cipher;
    private final int defaultConnectTimeoutMs;
    private final int defaultReadTimeoutMs;

    public SupplierAccountRepository(JdbcClient jdbc, CredentialCipher cipher,
                                     @Value("${odeysys.flight.supplier.connect-timeout-ms:10000}") int connectMs,
                                     @Value("${odeysys.flight.supplier.read-timeout-ms:60000}") int readMs) {
        this.jdbc = jdbc;
        this.cipher = cipher;
        this.defaultConnectTimeoutMs = connectMs;
        this.defaultReadTimeoutMs = readMs;
    }

    private record SupplierRow(int supplierId, String supplierName, Integer supplierType) {
    }

    private record PccRow(int credentialId, String credentialName, String currency, Integer searchLimit,
                          String connectTimeout, String readTimeout, Integer pccClassification,
                          Integer fareConfirmConnectTimeout, Integer fareConfirmReadTimeout) {
    }

    /**
     * @param agencyGroupId agency {@code TT_USER_GROUP.GROUP_ID} (legacy {@code agentId})
     * @param branchGroupId its branch group (legacy {@code branchId})
     */
    public List<SupplierAccount> findSearchAccounts(int agencyGroupId, int branchGroupId) {
        List<SupplierAccount> accounts = new ArrayList<>();
        for (SupplierRow supplier : findSuppliers(agencyGroupId, branchGroupId)) {
            for (PccRow pcc : findSearchPccs(agencyGroupId, supplier.supplierId())) {
                Map<String, String> credentials = loadCredentials(pcc.credentialId());
                if (credentials == null) {
                    continue;
                }
                accounts.add(new SupplierAccount(supplier.supplierId(), supplier.supplierName(),
                        supplier.supplierType(), pcc.credentialId(), pcc.credentialName(), pcc.currency(),
                        pcc.searchLimit() == null ? 0 : pcc.searchLimit(),
                        timeout(pcc.connectTimeout(), defaultConnectTimeoutMs),
                        timeout(pcc.readTimeout(), defaultReadTimeoutMs), credentials, pcc.pccClassification(),
                        timeout(pcc.fareConfirmConnectTimeout(), defaultConnectTimeoutMs),
                        timeout(pcc.fareConfirmReadTimeout(), defaultReadTimeoutMs)));
            }
        }
        return accounts;
    }

    /**
     * The credentials of one supplier assigned to an agency, for searching or for ticketing: what may still be done
     * with a booking needs the credential it was made with.
     */
    public List<Integer> findAssignedCredentials(String organizationId, String supplierName) {
        return jdbc.sql("""
                        SELECT c.CREDENTIAL_ID FROM TT_TS_SUPPLIER_CREDENTIAL c
                        JOIN TT_TS_SUPPLIER s ON s.SUPPLIER_ID = c.SUPPLIER_ID AND s.STATUS = 1 AND s.APPROVAL_STATUS = 1
                        WHERE s.SUPPLIER_NAME = :supplier AND c.STATUS = 1
                          AND (EXISTS (SELECT 1 FROM TT_ORG_PCC_MAP p
                                       WHERE p.ORGANIZATION_ID = :org AND p.CREDENTIAL_ID = c.CREDENTIAL_ID)
                            OR EXISTS (SELECT 1 FROM TT_ORG_TICKET_PCC_MAP t
                                       WHERE t.ORGANIZATION_ID = :org AND t.CREDENTIAL_ID = c.CREDENTIAL_ID))
                        ORDER BY c.CREDENTIAL_ID""")
                .param("supplier", supplierName).param("org", organizationId)
                .query(Integer.class).list();
    }

    /** One active credential with its decrypted fields, whoever it is assigned to; empty when it cannot be read. */
    public Optional<SupplierAccount> findAccount(int credentialId) {
        Map<String, String> credentials = loadCredentials(credentialId);
        if (credentials == null || credentials.isEmpty()) {
            return Optional.empty();
        }
        return jdbc.sql("""
                        SELECT s.SUPPLIER_ID, s.SUPPLIER_NAME, s.SUPPLIER_TYPE, c.CREDENTIAL_NAME, c.CONNECTION_TIMEOUT,
                               c.READ_TIMEOUT
                        FROM TT_TS_SUPPLIER_CREDENTIAL c JOIN TT_TS_SUPPLIER s ON s.SUPPLIER_ID = c.SUPPLIER_ID
                        WHERE c.CREDENTIAL_ID = ? AND c.STATUS = 1""")
                .param(credentialId)
                .query((rs, n) -> new SupplierAccount(rs.getInt(1), rs.getString(2), (Integer) rs.getObject(3),
                        credentialId, rs.getString(4), null, 0, timeout(rs.getString(5), defaultConnectTimeoutMs),
                        timeout(rs.getString(6), defaultReadTimeoutMs), credentials))
                .optional();
    }

    private List<SupplierRow> findSuppliers(int agencyGroupId, int branchGroupId) {
        String mappedToGroup = """
                SELECT DISTINCT s.SUPPLIER_ID
                FROM TT_TS_SUPPLIER s
                JOIN TT_TS_SUPPLIER_PRODUCTS sp ON sp.SUPPLIER_ID = s.SUPPLIER_ID
                JOIN TT_ORG_PRODUCTS_MAP op ON op.PRODUCT_ID = sp.PRODUCT_ID
                JOIN TT_ORGANIZATION om ON om.ORGANIZATION_ID = op.ORGANIZATION_ID
                JOIN TT_ORG_PRODUCTS_SUPPLIER_MAP ps ON ps.PRODUCT_ID = sp.PRODUCT_ID AND ps.SUPPLIER_ID = s.SUPPLIER_ID
                     AND ps.ORGANIZATION_ID = om.ORGANIZATION_ID
                WHERE om.GROUP_ID = ? AND sp.PRODUCT_ID = ? AND s.STATUS = 1 AND s.APPROVAL_STATUS = 1""";
        return jdbc.sql("""
                        SELECT s.SUPPLIER_ID, s.SUPPLIER_NAME, s.SUPPLIER_TYPE
                        FROM TT_TS_SUPPLIER s
                        WHERE s.SUPPLIER_ID IN (%s) AND s.SUPPLIER_ID IN (%s)
                        ORDER BY s.SUPPLIER_ID""".formatted(mappedToGroup, mappedToGroup))
                .params(agencyGroupId, FLIGHT_PRODUCT_ID, branchGroupId, FLIGHT_PRODUCT_ID)
                .query((rs, n) -> new SupplierRow(rs.getInt(1), rs.getString(2), (Integer) rs.getObject(3)))
                .list();
    }

    private List<PccRow> findSearchPccs(int agencyGroupId, int supplierId) {
        return jdbc.sql("""
                        SELECT opm.CREDENTIAL_ID, scm.CREDENTIAL_NAME, cur.CURRENCY_CODE, scm.SEARCH_LIMIT,
                               scm.CONNECTION_TIMEOUT, scm.READ_TIMEOUT, scm.PCC_CLASSIFICATION,
                               scm.FARE_CONFIRM_AFTER_SEARCH_CONNECTION_TIMEOUT, scm.FARE_CONFIRM_AFTER_SEARCH_READ_TIMEOUT
                        FROM TT_ORG_PCC_MAP opm
                        JOIN TT_ORGANIZATION om ON om.ORGANIZATION_ID = opm.ORGANIZATION_ID
                        JOIN TT_TS_SUPPLIER_CREDENTIAL scm ON scm.CREDENTIAL_ID = opm.CREDENTIAL_ID
                        LEFT JOIN TT_CURRENCY cur ON cur.CURRENCY_ID = scm.CURRENCY_ID
                        WHERE om.GROUP_ID = ? AND opm.SUPPLIER_ID = ? AND scm.STATUS = 1 AND opm.PCC_CODE_TYPE = ?
                        ORDER BY opm.CREDENTIAL_ID""")
                .params(agencyGroupId, supplierId, SEARCH_PCC)
                .query((rs, n) -> new PccRow(rs.getInt(1), rs.getString(2), rs.getString(3),
                        (Integer) rs.getObject(4), rs.getString(5), rs.getString(6),
                        rs.getObject(7) == null ? null : rs.getInt(7),
                        rs.getObject(8) == null ? null : rs.getInt(8), rs.getObject(9) == null ? null : rs.getInt(9)))
                .list();
    }

    /** Decrypted fields of an active credential; {@code null} (credential skipped) when a value cannot be read. */
    private Map<String, String> loadCredentials(int credentialId) {
        List<String[]> rows = jdbc.sql("""
                        SELECT f.CREDENTIAL_FIELD_NAME, v.VALUE
                        FROM TT_TS_SUPPLIER_CREDENTIAL_VALUES v
                        JOIN TT_TS_SUPPLIER_CREDENTIAL_FIELDS f ON f.CREDENTIAL_FIELD_ID = v.CREDENTIAL_FIELD_ID
                        JOIN TT_TS_SUPPLIER_CREDENTIAL scm ON scm.CREDENTIAL_ID = v.CREDENTIAL_ID
                        WHERE v.CREDENTIAL_ID = ? AND scm.STATUS = 1""")
                .param(credentialId)
                .query((rs, n) -> new String[]{rs.getString(1), rs.getString(2)})
                .list();
        Map<String, String> credentials = new HashMap<>();
        try {
            for (String[] row : rows) {
                if (row[0] != null && row[1] != null) {
                    credentials.put(row[0], cipher.decrypt(row[1]));
                }
            }
        } catch (IllegalStateException e) {
            log.error("[SupplierAccountRepository][loadCredentials] credential {} skipped: {}", credentialId,
                    e.getMessage());
            return null;
        }
        return credentials;
    }

    /** Legacy turned a null fare-confirm timeout into "0" (no timeout); null and 0 now mean the default. */
    private static int timeout(Integer value, int fallback) {
        return value != null && value > 0 ? value : fallback;
    }

    private static int timeout(String value, int fallback) {
        try {
            int parsed = value == null ? 0 : Integer.parseInt(value.trim());
            // Legacy turned a missing value into 0, which disabled the timeout; 0 now means the default.
            return parsed > 0 ? parsed : fallback;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
