package com.odeysys.admin.agency.repository;

import com.odeysys.admin.agency.dto.AgencyDetails.BankAccount;
import com.odeysys.admin.agency.dto.AgencyFinance.TargetDate;
import com.odeysys.admin.agency.model.AgencyScope;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Reads one agency; {@code code} is an organization id, of the agency or of its branch. */
@Repository
@RequiredArgsConstructor
public class AgencyDetailsRepository {

    private static final int FLIGHT = 1;

    private final JdbcClient jdbc;

    public record Organization(String name, String code, Integer branchId, String branchName, String branchCode,
                               Integer countryId, String countryName, Integer stateId, String stateName, Integer cityId,
                               String cityName, boolean iata, String zip, String web, String fax, String phone,
                               String address1, String address2, boolean searchResultLimit, boolean nativeCommand,
                               boolean autoReissue, boolean importPnr, boolean transferPnr, Integer status,
                               Integer approvalStatus, String approvalRemarks, Integer legalType, boolean refundAllowed,
                               String category) {
    }

    public record Finance(String iataNumber, Integer invoiceFrequency, BigDecimal creditLimit, BigDecimal topUpLimit,
                          Integer creditTerms, Double reachingPercentage, Integer warningPrompt, Integer threshold,
                          boolean creditAgency) {
    }

    /** {@code owner} is null when it is not known whether the contact is the owner. */
    public record Contact(String name, String email, String phone, Boolean owner) {
    }

    /** {@code type}: 0 contract, 1 logo. */
    public record StoredDocument(int type, String path, LocalDateTime start, LocalDateTime end) {
    }

    /** {@code usage}: 1 booking, 2 top-up, 3 or null both. */
    public record PaymentOption(Integer id, Integer usage, Double surcharge) {
    }

    /** {@code credential} is null for a supplier whose accounts are PCCs. */
    public record SupplierLink(Integer supplierId, String supplierName, Integer supplierStatus, String description,
                               Integer credentialId, String credentialName, Integer credentialStatus) {
    }

    /** {@code codeType}: 0 search, 1 ticketing. */
    public record Pcc(Integer supplierId, Integer credentialId, String credentialName, Integer credentialStatus,
                      Integer codeType, String managerName, String description) {
    }

    public record ReissueAccount(Integer credentialId, String supplierName) {
    }

    public Optional<Organization> find(int agencyId, AgencyScope scope) {
        List<Object> params = new ArrayList<>(List.of(agencyId));
        String sql = """
                SELECT g.GROUP_NAME, o.ORGANIZATION_ID, g.PARENT_GROUP, b.GROUP_NAME AS BRANCH_NAME,
                    bo.ORGANIZATION_ID AS BRANCH_CODE, o.COUNTRY_ID, c.COUNTRY_NAME, o.STATE_ID, s.STATE_NAME, o.CITY_ID,
                    t.CITY_NAME, o.IS_IATA_AGENCY, o.ZIP, o.WEB, o.FAX, o.PHONE, o.ADDRESS1, o.ADDRESS2,
                    o.SEARCH_RESULT_LIMIT_IS_ENABLED, o.NATIVE_COMMAND_CONSOLE_IS_ENABLED, o.AUTO_REISSUE_ENABLED,
                    o.IMPORT_PNR, o.TRANSFER_PNR, o.STATUS, o.APPROVAL_STATUS, o.APPROVAL_REMARKS, o.AGENCY_LEGAL_TYPE,
                    o.REFUND_ALLOWED, l.CATEGORY
                FROM TT_ORGANIZATION o JOIN TT_USER_GROUP g ON g.GROUP_ID = o.GROUP_ID
                LEFT JOIN TT_USER_GROUP b ON b.GROUP_ID = g.PARENT_GROUP
                LEFT JOIN TT_ORGANIZATION bo ON bo.GROUP_ID = g.PARENT_GROUP
                LEFT JOIN TT_COUNTRY c ON c.COUNTRY_ID = o.COUNTRY_ID
                LEFT JOIN TT_STATE s ON s.STATE_ID = o.STATE_ID
                LEFT JOIN TT_CITY t ON t.CITY_ID = o.CITY_ID
                LEFT JOIN AGENCY_SEARCH_RESULT_LIMITS l ON l.AGENCY_ID = o.ORGANIZATION_ID
                WHERE o.ORGANIZATION_TYPE = 3 AND g.GROUP_ID = ?""";
        StringBuilder where = new StringBuilder(sql);
        AgencyRepository.appendScope(where, scope, params);
        return jdbc.sql(where.toString()).params(params)
                .query((rs, i) -> new Organization(rs.getString("GROUP_NAME"), rs.getString("ORGANIZATION_ID"),
                        integer(rs, "PARENT_GROUP"), rs.getString("BRANCH_NAME"), rs.getString("BRANCH_CODE"),
                        integer(rs, "COUNTRY_ID"), rs.getString("COUNTRY_NAME"), integer(rs, "STATE_ID"),
                        rs.getString("STATE_NAME"), integer(rs, "CITY_ID"), rs.getString("CITY_NAME"),
                        rs.getBoolean("IS_IATA_AGENCY"), rs.getString("ZIP"), rs.getString("WEB"), rs.getString("FAX"),
                        rs.getString("PHONE"), rs.getString("ADDRESS1"), rs.getString("ADDRESS2"),
                        rs.getBoolean("SEARCH_RESULT_LIMIT_IS_ENABLED"), rs.getBoolean("NATIVE_COMMAND_CONSOLE_IS_ENABLED"),
                        rs.getInt("AUTO_REISSUE_ENABLED") == 1, rs.getInt("IMPORT_PNR") == 1, rs.getInt("TRANSFER_PNR") == 1,
                        integer(rs, "STATUS"), integer(rs, "APPROVAL_STATUS"), rs.getString("APPROVAL_REMARKS"),
                        integer(rs, "AGENCY_LEGAL_TYPE"), rs.getInt("REFUND_ALLOWED") == 1, rs.getString("CATEGORY")))
                .optional();
    }

    public Optional<Finance> findFinance(String code) {
        return jdbc.sql("""
                        SELECT IATA_NUMBER, INVOICE_GEN_FREQUENCY, CREDIT_LIMIT, TOPUP_AMOUNT_LIMIT, CREDIT_TERMS,
                            REACHING_PERCENTAGE, WARNING_PROMT, ODEYSYS_OS_THRESHOLD, CREDIT_AGENCY
                        FROM TT_ORG_FIN_DETAIL WHERE ORGANIZATION_ID = ?""")
                .param(code)
                .query((rs, i) -> {
                    BigDecimal reaching = rs.getBigDecimal("REACHING_PERCENTAGE");
                    return new Finance(rs.getString("IATA_NUMBER"), integer(rs, "INVOICE_GEN_FREQUENCY"),
                            rs.getBigDecimal("CREDIT_LIMIT"), rs.getBigDecimal("TOPUP_AMOUNT_LIMIT"),
                            integer(rs, "CREDIT_TERMS"), reaching == null ? null : reaching.doubleValue(),
                            integer(rs, "WARNING_PROMT"), integer(rs, "ODEYSYS_OS_THRESHOLD"),
                            rs.getInt("CREDIT_AGENCY") == 1);
                })
                .optional();
    }

    public List<Contact> findContacts(String code) {
        return jdbc.sql("SELECT NAME, EMAIL, PHONE, IS_AGENCY_OWNER FROM TT_ORG_CONTACTS WHERE ORGANIZATION_ID = ? ORDER BY SEQUENCE")
                .param(code)
                .query((rs, i) -> {
                    Integer owner = integer(rs, "IS_AGENCY_OWNER");
                    return new Contact(rs.getString("NAME"), rs.getString("EMAIL"), rs.getString("PHONE"),
                            owner == null ? null : owner == 1);
                })
                .list();
    }

    public List<StoredDocument> findDocuments(String code) {
        return jdbc.sql("""
                        SELECT DOCUMENT_TYPE, PATH, CONTRACT_START_DATE, CONTRACT_END_DATE FROM TT_ORG_DOCUMENTS
                        WHERE ORGANIZATION_ID = ? ORDER BY SEQUENCE""")
                .param(code)
                .query((rs, i) -> new StoredDocument(rs.getInt(1), rs.getString(2), rs.getObject(3, LocalDateTime.class),
                        rs.getObject(4, LocalDateTime.class)))
                .list();
    }

    public List<BankAccount> findBankAccounts(String code) {
        return jdbc.sql("""
                        SELECT ACCOUNT_NO, ACCOUNT_TYPE, ACCOUNT_ENTITY_NAME FROM TT_ORG_SETTLEMENT_ACCOUNTS
                        WHERE ORGANIZATION_ID = ? ORDER BY SEQUENCE""")
                .param(code)
                .query((rs, i) -> new BankAccount(rs.getString(1), rs.getInt(2), rs.getString(3)))
                .list();
    }

    /** The sales targets per month; a month that is not a number is null. */
    public List<TargetDate> findTargets(String code) {
        return jdbc.sql("""
                        SELECT AMOUNT, MONTH, YEAR FROM TT_ORG_CREDIT_LIMIT_SETTINGS
                        WHERE ORGANIZATION_ID = ? ORDER BY YEAR, MONTH""")
                .param(code)
                .query((rs, i) -> {
                    String month = rs.getString(2);
                    return new TargetDate(rs.getObject(1, Long.class),
                            month != null && month.matches("\\d+") ? Integer.valueOf(month) : null,
                            rs.getObject(3, Integer.class));
                })
                .list();
    }

    public List<PaymentOption> findPaymentOptions(String code) {
        return jdbc.sql("""
                        SELECT PAYMENT_OPTION, USAGE_SCOPE, SURCHARGE_PERCENT FROM TT_ORG_PAYMENT_OPTION
                        WHERE ORGANIZATION_ID = ? ORDER BY SEQUENCE""")
                .param(code)
                .query((rs, i) -> {
                    BigDecimal surcharge = rs.getBigDecimal(3);
                    return new PaymentOption(rs.getObject(1, Integer.class), rs.getObject(2, Integer.class),
                            surcharge == null ? null : surcharge.doubleValue());
                })
                .list();
    }

    public List<Integer> findProductIds(String code) {
        return jdbc.sql("SELECT PRODUCT_ID FROM TT_ORG_PRODUCTS_MAP WHERE ORGANIZATION_ID = ? ORDER BY SEQUENCE")
                .param(code).query(Integer.class).list();
    }

    public List<Integer> findBlueScreenCredentialIds(String code) {
        return jdbc.sql("SELECT CREDENTIAL_ID FROM TT_ORG_BLUE_SCREEN_CREDENTIALS WHERE ORGANIZATION_ID = ? ORDER BY ID")
                .param(code).query(Integer.class).list();
    }

    /** Selected accounts that are active and still given to the agency. */
    public List<ReissueAccount> findReissueAccounts(String code) {
        return jdbc.sql("""
                        SELECT DISTINCT sc.CREDENTIAL_ID, s.SUPPLIER_NAME FROM TT_ORG_AUTO_REISSUE_CREDENTIALS rc
                        JOIN TT_TS_SUPPLIER_CREDENTIAL sc ON sc.CREDENTIAL_ID = rc.CREDENTIAL_ID AND sc.STATUS = 1
                        JOIN TT_TS_SUPPLIER s ON s.SUPPLIER_ID = sc.SUPPLIER_ID
                        WHERE rc.ORGANIZATION_ID = ? AND (
                            EXISTS (SELECT 1 FROM TT_ORG_PRODUCTS_SUPPLIER_MAP ps WHERE ps.ORGANIZATION_ID = rc.ORGANIZATION_ID
                                AND ps.SUPPLIER_ID = sc.SUPPLIER_ID AND ps.CREDENTIAL_ID = sc.CREDENTIAL_ID)
                            OR EXISTS (SELECT 1 FROM TT_ORG_PCC_MAP p WHERE p.ORGANIZATION_ID = rc.ORGANIZATION_ID
                                AND p.SUPPLIER_ID = sc.SUPPLIER_ID AND p.CREDENTIAL_ID = sc.CREDENTIAL_ID))
                        ORDER BY sc.CREDENTIAL_ID""")
                .param(code)
                .query((rs, i) -> new ReissueAccount(rs.getInt(1), rs.getString(2)))
                .list();
    }

    public List<SupplierLink> findFlightSuppliers(String code) {
        return jdbc.sql("""
                        SELECT m.SUPPLIER_ID, s.SUPPLIER_NAME, s.STATUS, m.DESCRIPTION, NULLIF(m.CREDENTIAL_ID, 0),
                            c.CREDENTIAL_NAME, c.STATUS
                        FROM TT_ORG_PRODUCTS_SUPPLIER_MAP m
                        LEFT JOIN TT_TS_SUPPLIER s ON s.SUPPLIER_ID = m.SUPPLIER_ID
                        LEFT JOIN TT_TS_SUPPLIER_CREDENTIAL c ON c.CREDENTIAL_ID = m.CREDENTIAL_ID
                        WHERE m.ORGANIZATION_ID = ? AND m.PRODUCT_ID = ? ORDER BY m.SEQUENCE""")
                .param(code).param(FLIGHT)
                .query((rs, i) -> new SupplierLink(rs.getObject(1, Integer.class), rs.getString(2),
                        rs.getObject(3, Integer.class), rs.getString(4), rs.getObject(5, Integer.class), rs.getString(6),
                        rs.getObject(7, Integer.class)))
                .list();
    }

    public List<Pcc> findPccs(String code) {
        return pccs("SELECT p.SUPPLIER_ID, p.CREDENTIAL_ID, c.CREDENTIAL_NAME, c.STATUS, p.PCC_CODE_TYPE + 0,"
                + " p.MANAGER_NAME, p.DESCRIPTION FROM TT_ORG_PCC_MAP p", code);
    }

    /** PCCs that only ticket given airlines or routes. */
    public List<Pcc> findRoutePccs(String code) {
        return pccs("SELECT p.SUPPLIER_ID, p.CREDENTIAL_ID, c.CREDENTIAL_NAME, c.STATUS, 1, NULL, NULL"
                + " FROM TT_ORG_TICKET_PCC_MAP p", code);
    }

    private List<Pcc> pccs(String select, String code) {
        return jdbc.sql(select + " LEFT JOIN TT_TS_SUPPLIER_CREDENTIAL c ON c.CREDENTIAL_ID = p.CREDENTIAL_ID"
                        + " WHERE p.ORGANIZATION_ID = ? AND p.CREDENTIAL_ID IS NOT NULL ORDER BY p.SEQUENCE")
                .param(code)
                .query((rs, i) -> new Pcc(rs.getObject(1, Integer.class), rs.getObject(2, Integer.class), rs.getString(3),
                        rs.getObject(4, Integer.class), rs.getInt(5), rs.getString(6), rs.getString(7)))
                .list();
    }

    private static Integer integer(ResultSet rs, String column) throws SQLException {
        int value = rs.getInt(column);
        return rs.wasNull() ? null : value;
    }
}
