package com.odeysys.admin.agency.repository;

import com.odeysys.admin.agency.dto.AgencyFinance.TargetDate;
import com.odeysys.admin.agency.dto.AgencyRequest;
import com.odeysys.admin.agency.dto.AgencyRequest.BankAccount;
import com.odeysys.admin.agency.dto.AgencyRequest.Payment;
import com.odeysys.admin.agency.model.AgencyForm;
import com.odeysys.admin.agency.model.AgencyForm.Contact;
import com.odeysys.admin.agency.model.AgencyForm.PaymentOption;
import com.odeysys.admin.agency.model.AgencyForm.Pcc;
import com.odeysys.admin.agency.model.AgencyForm.StoredFile;
import com.odeysys.admin.agency.model.AgencyForm.SupplierLink;
import com.odeysys.admin.agency.model.AgencyScope;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** What adding or changing an agency writes; {@code code} is its organization id, {@code id} its group. */
@Repository
@RequiredArgsConstructor
public class AgencyFormRepository {

    private static final int FLIGHT = 1;
    private static final int CONTRACT = 0;
    private static final int DEFAULT_THRESHOLD = 5;
    private static final int MAX_FILE_NAME = 150;
    /** {@code TT_ORG_FIN_DETAIL.LAST_TRANSACTION_TYPE} of a change made on the form. */
    private static final int FORM_CHANGE = 6;

    private final JdbcClient jdbc;

    /** An account ("credential") of a supplier. */
    public record Account(int id, int supplierId, String supplierName, boolean active) {
    }

    public record Wallet(BigDecimal creditBalance, BigDecimal walletAmount, LocalDateTime termsDate) {
    }

    public record StoredWallet(BigDecimal creditLimit, BigDecimal creditBalance, BigDecimal topUpBalance,
                               BigDecimal walletAmount, BigDecimal outstanding, int terms, LocalDateTime termsDate) {
    }

    /** {@code approver}: who has to decide, set only while {@code decision} is 0 (pending). */
    public record Approval(int decision, int status, String remarks, Integer approver) {
    }

    // ---------------------------------------------------------------- read

    public Optional<String> findBranchName(int branchId, AgencyScope scope) {
        List<Object> params = new ArrayList<>(List.of(branchId));
        String sql = "SELECT g.GROUP_NAME FROM TT_USER_GROUP g JOIN TT_ORGANIZATION o ON o.GROUP_ID = g.GROUP_ID"
                + " WHERE o.ORGANIZATION_TYPE = 2 AND g.GROUP_ID = ?";
        if (scope.branchesOfUserId() != null) {
            sql += " AND g.GROUP_ID IN (SELECT own.GROUP_ID FROM TT_GROUP_USER_MAPPING own WHERE own.USER_ID = ?)";
            params.add(scope.branchesOfUserId());
        }
        return jdbc.sql(sql).params(params).query(String.class).optional();
    }

    public List<Account> findAccounts(Collection<Integer> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return jdbc.sql("SELECT c.CREDENTIAL_ID, c.SUPPLIER_ID, s.SUPPLIER_NAME, c.STATUS FROM TT_TS_SUPPLIER_CREDENTIAL c"
                        + " JOIN TT_TS_SUPPLIER s ON s.SUPPLIER_ID = c.SUPPLIER_ID WHERE c.CREDENTIAL_ID IN ("
                        + String.join(", ", Collections.nCopies(ids.size(), "?")) + ")")
                .params(List.copyOf(ids))
                .query((rs, i) -> new Account(rs.getInt(1), rs.getInt(2), rs.getString(3), rs.getInt(4) == 1))
                .list();
    }

    public Set<Integer> findGdsSupplierIds() {
        return new HashSet<>(jdbc.sql("SELECT SUPPLIER_ID FROM TT_TS_SUPPLIER WHERE IS_GDS = 1").query(Integer.class).list());
    }

    /** Whether someone other than {@code userId} already logs in to the agency with the e-mail. */
    public boolean loginTaken(String code, String email, int userId) {
        return jdbc.sql("SELECT COUNT(*) FROM TT_USER WHERE USER_ALIAS = ? AND USER_ID <> ?")
                .param(login(code, email)).param(userId).query(Long.class).single() > 0;
    }

    private static String login(String code, String email) {
        return code + ":" + email;
    }

    // ---------------------------------------------------------------- agency

    /** The counter of legacy's {@code GET_SEQ_VALUE} procedure, which commits and does not lock. */
    public String nextCode() {
        long last = jdbc.sql("SELECT SEQ_VALUE FROM TAB_SEQUENCE_MANAGER WHERE SEQ_NAME = 'AGN' FOR UPDATE")
                .query(Long.class).single();
        jdbc.sql("UPDATE TAB_SEQUENCE_MANAGER SET SEQ_VALUE = ? WHERE SEQ_NAME = 'AGN'").param(last + 1).update();
        return "AGN" + (last + 1);
    }

    public int insertGroup(AgencyRequest request, int siteId, int userId) {
        GeneratedKeyHolder key = new GeneratedKeyHolder();
        jdbc.sql("""
                        INSERT INTO TT_USER_GROUP (SITE_ID, GROUP_NAME, GROUP_LEVEL, PARENT_GROUP, STATUS, CREATION_TIME,
                            CREATED_BY, LAST_UPDATED_BY)
                        VALUES (?, ?, 3, ?, 0, ?, ?, ?)""")
                .param(siteId).param(request.name().trim()).param(request.branchId()).param(LocalDateTime.now())
                .param(userId).param(userId)
                .update(key, "GROUP_ID");
        return Objects.requireNonNull(key.getKey()).intValue();
    }

    public void updateGroup(int id, AgencyRequest request, int userId) {
        jdbc.sql("UPDATE TT_USER_GROUP SET GROUP_NAME = ?, PARENT_GROUP = ?, LAST_UPDATED_BY = ? WHERE GROUP_ID = ?")
                .param(request.name().trim()).param(request.branchId()).param(userId).param(id)
                .update();
    }

    /** A new agency is closed and waits for approval. */
    public void insertOrganization(String code, int id, AgencyForm form, Integer approver, int userId) {
        LocalDateTime now = LocalDateTime.now();
        List<Object> params = new ArrayList<>();
        Collections.addAll(params, code, id);
        params.addAll(formColumns(form.request()));
        Collections.addAll(params, approver, userId, userId, now, now);
        jdbc.sql("""
                        INSERT INTO TT_ORGANIZATION (ORGANIZATION_ID, GROUP_ID, COUNTRY_ID, STATE_ID, CITY_ID, ADDRESS1,
                            ADDRESS2, ZIP, PHONE, FAX, WEB, IS_IATA_AGENCY, IMPORT_PNR, TRANSFER_PNR, AUTO_REISSUE_ENABLED,
                            SEARCH_RESULT_LIMIT_IS_ENABLED, NATIVE_COMMAND_CONSOLE_IS_ENABLED, REFUND_ALLOWED,
                            AGENCY_LEGAL_TYPE, ORGANIZATION_TYPE, STATUS, APPROVAL_STATUS, APPROVAL_BY, NOTIFICATION_TYPE,
                            PI_SEARCH, APPROVAL_USER_ID, CREATED_BY, LAST_UPDATED_BY, CREATION_TIME, LAST_MOD_TIME)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 3, 0, 0, 0, -1, 0, ?, ?, ?, ?, ?)""")
                .params(params)
                .update();
    }

    /** Columns that are not on the form keep their values. */
    public void updateOrganization(String code, AgencyForm form, Approval approval, int userId) {
        LocalDateTime now = LocalDateTime.now();
        boolean pending = approval.decision() == 0;
        List<Object> params = new ArrayList<>(formColumns(form.request()));
        Collections.addAll(params, approval.status(), approval.decision(), approval.remarks(), pending ? null : now,
                pending ? 0 : userId, pending ? 1 : 0, approval.approver(), userId, now, System.currentTimeMillis(), code);
        jdbc.sql("""
                        UPDATE TT_ORGANIZATION SET COUNTRY_ID = ?, STATE_ID = ?, CITY_ID = ?, ADDRESS1 = ?, ADDRESS2 = ?,
                            ZIP = ?, PHONE = ?, FAX = ?, WEB = ?, IS_IATA_AGENCY = ?, IMPORT_PNR = ?, TRANSFER_PNR = ?,
                            AUTO_REISSUE_ENABLED = ?, SEARCH_RESULT_LIMIT_IS_ENABLED = ?,
                            NATIVE_COMMAND_CONSOLE_IS_ENABLED = ?, REFUND_ALLOWED = ?, AGENCY_LEGAL_TYPE = ?, STATUS = ?,
                            APPROVAL_STATUS = ?, APPROVAL_REMARKS = ?, APPROVAL_DATE = ?, APPROVAL_BY = ?,
                            APPROVAL_USER_ID = CASE WHEN ? = 1 THEN ? ELSE APPROVAL_USER_ID END, LAST_UPDATED_BY = ?,
                            LAST_MOD_TIME = ?, TRANSACTION_ID = ?, POS_OBJECT_ID = ORGANIZATION_ID
                        WHERE ORGANIZATION_ID = ?""")
                .params(params)
                .update();
    }

    /** From COUNTRY_ID to AGENCY_LEGAL_TYPE, in the order of both statements above. */
    private static List<Object> formColumns(AgencyRequest request) {
        List<Object> values = new ArrayList<>();
        Collections.addAll(values, request.countryId(), request.stateId(), request.cityId(), request.address1(),
                request.address2(), request.postOffice(), request.phoneNumber(), request.faxNumber(), request.companyUrl(),
                Boolean.TRUE.equals(request.iata()), flag(request.importPNROption()), flag(request.transferPnrOption()),
                flag(request.autoReissueEnabled()), flag(request.searchResultLimitIsEnabled()),
                flag(request.nativeCommandEnabled()), flag(request.refundAllowed()),
                Integer.valueOf(1).equals(request.agencyLegalType()) ? 1 : 0);
        return values;
    }

    public void insertSearchLimit(String code, boolean enabled) {
        jdbc.sql("INSERT INTO AGENCY_SEARCH_RESULT_LIMITS (AGENCY_ID, CATEGORY, IS_ENABLED) VALUES (?, 'A', ?)")
                .param(code).param(flag(enabled)).update();
    }

    public void updateSearchLimit(String code, boolean enabled) {
        jdbc.sql("UPDATE AGENCY_SEARCH_RESULT_LIMITS SET IS_ENABLED = ? WHERE AGENCY_ID = ?")
                .param(flag(enabled)).param(code).update();
    }

    // ---------------------------------------------------------------- wallet

    public void insertFinance(String code, AgencyRequest request, Wallet wallet, int userId) {
        Payment payment = request.paymentSetting();
        LocalDateTime now = LocalDateTime.now();
        jdbc.sql("""
                        INSERT INTO TT_ORG_FIN_DETAIL (ORGANIZATION_ID, IATA_NUMBER, INVOICE_GEN_FREQUENCY, CREDIT_LIMIT,
                            TOPUP_AMOUNT_LIMIT, CREDIT_TERMS, REACHING_PERCENTAGE, WARNING_PROMT, CREDIT_AGENCY,
                            ODEYSYS_OS_THRESHOLD, CREDIT_LIMIT_BALANCE, WALLET_AMOUNT, CREDIT_TERMS_DATE, TOPUP_BALANCE,
                            ODEYSYS_OS, TOPUP_REVERSE, IS_BLOCKED, CREATED_BY, LAST_UPDATED_BY, CREATION_TIME, LAST_MOD_TIME)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, 0, 0, 0, ?, ?, ?, ?)""")
                .param(code).param(request.iataNumber()).param(payment.invoiceGeneration()).param(payment.creditLimit())
                .param(plain(payment.topUpLimit())).param(payment.creditTerm()).param(payment.reachingPercentage())
                .param(payment.warningPrompt()).param(flag(payment.creditAgency()))
                .param(payment.outstandingThreshold() == null ? DEFAULT_THRESHOLD : payment.outstandingThreshold())
                .param(wallet.creditBalance()).param(wallet.walletAmount()).param(wallet.termsDate())
                .param(userId).param(userId).param(now).param(now.toString())
                .update();
    }

    /** Empty when the agency has no wallet; missing amounts are 0. */
    public Optional<StoredWallet> lockWallet(String code) {
        return jdbc.sql("""
                        SELECT COALESCE(CREDIT_LIMIT, 0), COALESCE(CREDIT_LIMIT_BALANCE, 0), COALESCE(TOPUP_BALANCE, 0),
                            COALESCE(WALLET_AMOUNT, 0), COALESCE(ODEYSYS_OS, 0), COALESCE(CREDIT_TERMS, 0), CREDIT_TERMS_DATE
                        FROM TT_ORG_FIN_DETAIL WHERE ORGANIZATION_ID = ? FOR UPDATE""")
                .param(code)
                .query((rs, i) -> new StoredWallet(rs.getBigDecimal(1), rs.getBigDecimal(2), rs.getBigDecimal(3),
                        rs.getBigDecimal(4), rs.getBigDecimal(5), rs.getInt(6), rs.getObject(7, LocalDateTime.class)))
                .optional();
    }

    /** Also blocks the wallet when too much is owed after the terms, or opens it when that is no longer so. */
    public void updateFinance(String code, AgencyRequest request, Wallet wallet, int userId) {
        Payment payment = request.paymentSetting();
        LocalDateTime now = LocalDateTime.now();
        jdbc.sql("""
                        UPDATE TT_ORG_FIN_DETAIL SET IATA_NUMBER = ?, INVOICE_GEN_FREQUENCY = ?, CREDIT_LIMIT = ?,
                            TOPUP_AMOUNT_LIMIT = ?, CREDIT_TERMS = ?, REACHING_PERCENTAGE = ?, WARNING_PROMT = ?,
                            CREDIT_AGENCY = ?, ODEYSYS_OS_THRESHOLD = COALESCE(?, ODEYSYS_OS_THRESHOLD),
                            CREDIT_LIMIT_BALANCE = ?, WALLET_AMOUNT = ?, CREDIT_TERMS_DATE = ?, LAST_TRANSACTION_TYPE = ?,
                            LAST_TRANSACTION_ID = ?, LAST_UPDATED_BY = ?, LAST_MOD_TIME = ?
                        WHERE ORGANIZATION_ID = ?""")
                .param(request.iataNumber()).param(payment.invoiceGeneration()).param(payment.creditLimit())
                .param(plain(payment.topUpLimit())).param(payment.creditTerm()).param(payment.reachingPercentage())
                .param(payment.warningPrompt()).param(flag(payment.creditAgency())).param(payment.outstandingThreshold())
                .param(wallet.creditBalance()).param(wallet.walletAmount()).param(wallet.termsDate()).param(FORM_CHANGE)
                .param(UUID.randomUUID().toString().replace("-", "").substring(0, 10)).param(userId)
                .param(now.toString()).param(code)
                .update();
        jdbc.sql("""
                        UPDATE TT_ORG_FIN_DETAIL SET IS_BLOCKED = CASE
                            WHEN IS_BLOCKED = 0 AND ODEYSYS_OS > ODEYSYS_OS_THRESHOLD AND CREDIT_TERMS_DATE < ? THEN 1
                            WHEN IS_BLOCKED = 1 AND (ODEYSYS_OS <= ODEYSYS_OS_THRESHOLD OR CREDIT_TERMS_DATE > ?) THEN 0
                            ELSE IS_BLOCKED END
                        WHERE ORGANIZATION_ID = ?""")
                .param(now).param(now).param(code)
                .update();
    }

    private static String plain(BigDecimal amount) {
        return amount == null ? null : amount.toPlainString();
    }

    // ---------------------------------------------------------------- lists

    /** PCCs for given airlines or routes go too, as in legacy: the form does not have them. */
    public void deleteLists(String code) {
        for (String table : List.of("TT_ORG_CONTACTS", "TT_ORG_DOCUMENTS", "TT_ORG_SETTLEMENT_ACCOUNTS",
                "TT_ORG_CREDIT_LIMIT_SETTINGS", "TT_ORG_PAYMENT_OPTION", "TT_ORG_PRODUCTS_MAP",
                "TT_ORG_PRODUCTS_SUPPLIER_MAP", "TT_ORG_PCC_MAP", "TT_ORG_TICKET_PCC_MAP", "TT_ORG_TKT_AIRLINE_MAP",
                "TT_ORG_TKT_AIRPORT_MAP", "TT_ORG_BLUE_SCREEN_CREDENTIALS", "TT_ORG_AUTO_REISSUE_CREDENTIALS")) {
            jdbc.sql("DELETE FROM " + table + " WHERE ORGANIZATION_ID = ?").param(code).update();
        }
    }

    public void insertLists(String code, AgencyForm form, List<StoredFile> files, int userId) {
        LocalDateTime now = LocalDateTime.now();
        insertContacts(code, form.contacts(), userId, now);
        insertDocuments(code, files, userId, now);
        insertBankAccounts(code, form.bankAccounts(), userId, now);
        int sequence = 0;
        for (TargetDate target : form.targets()) {
            jdbc.sql("INSERT INTO TT_ORG_CREDIT_LIMIT_SETTINGS (ORGANIZATION_ID, SEQUENCE, MONTH, YEAR, AMOUNT) VALUES (?, ?, ?, ?, ?)")
                    .param(code).param(String.valueOf(sequence++)).param(target.month() == null ? null : target.month().toString())
                    .param(target.year()).param(target.target())
                    .update();
        }
        sequence = 1;
        for (PaymentOption option : form.paymentOptions()) {
            jdbc.sql("""
                            INSERT INTO TT_ORG_PAYMENT_OPTION (ORGANIZATION_ID, SEQUENCE, PAYMENT_OPTION, USAGE_SCOPE, SURCHARGE_PERCENT)
                            VALUES (?, ?, ?, ?, ?)""")
                    .param(code).param(sequence++).param(option.id()).param(option.usage()).param(option.surcharge())
                    .update();
        }
        insertProducts(code, form, userId, now);
        for (int id : form.blueScreenCredentialIds()) {
            jdbc.sql("""
                            INSERT INTO TT_ORG_BLUE_SCREEN_CREDENTIALS (ORGANIZATION_ID, CREDENTIAL_ID, CREATED_BY,
                                LAST_UPDATED_BY, CREATION_TIME, LAST_MOD_TIME)
                            VALUES (?, ?, ?, ?, ?, ?)""")
                    .param(code).param(id).param(userId).param(userId).param(now).param(now)
                    .update();
        }
        for (int id : form.reissueCredentialIds()) {
            jdbc.sql("""
                            INSERT INTO TT_ORG_AUTO_REISSUE_CREDENTIALS (ORGANIZATION_ID, CREDENTIAL_ID, CREATED_BY, CREATION_TIME)
                            VALUES (?, ?, ?, ?)""")
                    .param(code).param(id).param(userId).param(now)
                    .update();
        }
    }

    private void insertContacts(String code, List<Contact> contacts, int userId, LocalDateTime now) {
        int sequence = 1;
        for (Contact contact : contacts) {
            boolean owner = sequence == 1;
            jdbc.sql("""
                            INSERT INTO TT_ORG_CONTACTS (ORGANIZATION_ID, SEQUENCE, NAME, DESIGNATION, EMAIL, PHONE,
                                IS_AGENCY_OWNER, CREATED_BY, LAST_UPDATED_BY, CREATION_TIME, LAST_MOD_TIME)
                            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                    .param(code).param(sequence++).param(contact.name()).param(owner ? null : 0).param(contact.email())
                    .param(contact.phone()).param(flag(owner)).param(userId).param(userId).param(now).param(now.toString())
                    .update();
        }
    }

    private void insertDocuments(String code, List<StoredFile> files, int userId, LocalDateTime now) {
        int sequence = 1;
        for (StoredFile file : files) {
            String name = file.path().substring(file.path().lastIndexOf('/') + 1);
            jdbc.sql("""
                            INSERT INTO TT_ORG_DOCUMENTS (ORGANIZATION_ID, SEQUENCE, AGENT_ID, NAME, DOCUMENT_TYPE, DESCRIPTION,
                                PATH, CONTRACT_START_DATE, CONTRACT_END_DATE, CREATED_BY, LAST_UPDATED_BY, CREATION_TIME,
                                LAST_MOD_TIME)
                            VALUES (?, ?, 0, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                    .param(code).param(sequence++).param(name.substring(0, Math.min(name.length(), MAX_FILE_NAME)))
                    .param(file.type()).param(file.type() == CONTRACT ? "DOC" : "LOGO").param(file.path())
                    .param(startOfDay(file.start())).param(startOfDay(file.end())).param(userId).param(userId)
                    .param(now).param(now)
                    .update();
        }
    }

    private static LocalDateTime startOfDay(LocalDate date) {
        return date == null ? null : date.atStartOfDay();
    }

    private void insertBankAccounts(String code, List<BankAccount> accounts, int userId, LocalDateTime now) {
        int sequence = 1;
        for (BankAccount account : accounts) {
            jdbc.sql("""
                            INSERT INTO TT_ORG_SETTLEMENT_ACCOUNTS (ORGANIZATION_ID, SEQUENCE, ACCOUNT_NO, ACCOUNT_TYPE,
                                ACCOUNT_ENTITY_NAME, CREATED_BY, LAST_UPDATED_BY, CREATION_TIME, LAST_MOD_TIME)
                            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                    .param(code).param(sequence++).param(account.accountNumber()).param(account.accountType())
                    .param(account.bankName()).param(userId).param(userId).param(now).param(now.toString())
                    .update();
        }
    }

    private void insertProducts(String code, AgencyForm form, int userId, LocalDateTime now) {
        int sequence = 1;
        for (int product : form.productIds()) {
            jdbc.sql("""
                            INSERT INTO TT_ORG_PRODUCTS_MAP (ORGANIZATION_ID, SEQUENCE, PRODUCT_ID, CREATED_BY, LAST_UPDATED_BY,
                                CREATION_TIME, LAST_MOD_TIME)
                            VALUES (?, ?, ?, ?, ?, ?, ?)""")
                    .param(code).param(sequence++).param(product).param(userId).param(userId).param(now).param(now.toString())
                    .update();
        }
        sequence = 1;
        for (SupplierLink supplier : form.suppliers()) {
            jdbc.sql("""
                            INSERT INTO TT_ORG_PRODUCTS_SUPPLIER_MAP (ORGANIZATION_ID, SEQUENCE, PRODUCT_ID, SUPPLIER_ID,
                                DESCRIPTION, CREDENTIAL_ID, CREATED_BY, LAST_UPDATED_BY, CREATION_TIME, LAST_MOD_TIME)
                            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                    .param(code).param(sequence++).param(FLIGHT).param(supplier.supplierId()).param(supplier.description())
                    .param(supplier.credentialId()).param(userId).param(userId).param(now).param(now)
                    .update();
        }
        sequence = 1;
        for (Pcc pcc : form.pccs()) {
            jdbc.sql("""
                            INSERT INTO TT_ORG_PCC_MAP (ORGANIZATION_ID, SEQUENCE, PCC_CODE_TYPE, CREDENTIAL_ID, MANAGER_NAME,
                                DESCRIPTION, SUPPLIER_ID)
                            VALUES (?, ?, ?, ?, ?, ?, ?)""")
                    .param(code).param(sequence++).param(pcc.codeType()).param(pcc.credentialId()).param(pcc.managerName())
                    .param(pcc.description()).param(pcc.supplierId())
                    .update();
        }
    }

    // ---------------------------------------------------------------- login of the owner

    /** The owner cannot log in until the agency is approved. Returns the user id. */
    public int insertOwner(String code, int agencyId, Contact owner, String passwordHash, Integer approver) {
        LocalDateTime now = LocalDateTime.now();
        GeneratedKeyHolder key = new GeneratedKeyHolder();
        jdbc.sql("""
                        INSERT INTO TT_USER (USER_ALIAS, PASSWORD, TITLE, FIRST_NAME, MOBILE_NUMBER, EMAIL, GENDER,
                            MARITAL_STATUS, USER_TYPE, APPROVAL_ID, CREATION_TIME, LAST_MOD_TIME, LAST_MODIFIED_PASS_TIME,
                            USER_STATUS, DISABLE_SIGNIN, IMPORT_PNR, TRANSFER_PNR, USER_SCOPE_TYPE)
                        VALUES (?, ?, 0, ?, ?, ?, 0, 0, 3, ?, ?, ?, ?, 0, 0, 1, 1, 0)""")
                .param(login(code, owner.email())).param(passwordHash).param(owner.name()).param(owner.phone())
                .param(owner.email()).param(approver).param(now).param(now).param(now)
                .update(key, "USER_ID");
        int userId = Objects.requireNonNull(key.getKey()).intValue();
        jdbc.sql("INSERT INTO TT_GROUP_USER_MAPPING (USER_ID, GROUP_ID) VALUES (?, ?)").param(userId).param(agencyId).update();
        return userId;
    }

    /** {@code DISABLE_SIGNIN} and {@code USER_STATUS} are 1 for a user who can log in. */
    public void updateOwner(int userId, String code, Contact owner, int status) {
        jdbc.sql("""
                        UPDATE TT_USER SET USER_ALIAS = ?, EMAIL = ?, FIRST_NAME = ?, MOBILE_NUMBER = ?, USER_STATUS = ?,
                            DISABLE_SIGNIN = ?, USER_SCOPE_TYPE = 0, LAST_MOD_TIME = ?
                        WHERE USER_ID = ?""")
                .param(login(code, owner.email())).param(owner.email()).param(owner.name()).param(owner.phone())
                .param(status).param(status).param(LocalDateTime.now()).param(userId)
                .update();
    }

    private static int flag(boolean value) {
        return value ? 1 : 0;
    }
}
