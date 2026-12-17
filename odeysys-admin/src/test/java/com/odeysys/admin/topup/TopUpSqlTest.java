package com.odeysys.admin.topup;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.common.repository.EnumValueRepository;
import com.odeysys.admin.topup.dto.TopUpActionRequest;
import com.odeysys.admin.topup.dto.TopUpRow;
import com.odeysys.admin.topup.dto.TopUpSearchRequest;
import com.odeysys.admin.topup.repository.TopUpApprovalRepository;
import com.odeysys.admin.topup.repository.TopUpSearchRepository;
import com.odeysys.admin.topup.service.TopUpApprovalService;
import com.odeysys.admin.topup.service.TopUpSearchService;
import com.odeysys.common.bookingpayment.repository.WalletRepository;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.exception.NotFoundException;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The top-up search and approval with their SQL, run for real against an in-memory copy of the tables. */
class TopUpSqlTest {

    private static final AdminSessionUser SUPER_ADMIN = AdminSessionUser.builder().userId(1).userType(1).userAlias("root").build();
    /** Assigned to branch 10. */
    private static final AdminSessionUser BRANCH_ADMIN = AdminSessionUser.builder().userId(6).userType(6).userAlias("cairo").build();
    private static final AdminSessionUser OTHER_ADMIN = AdminSessionUser.builder().userId(7).userType(6).userAlias("giza").build();
    private static final String DAY = "01/31/2026";

    private EmbeddedDatabase database;
    private JdbcClient jdbc;
    private TopUpSearchService search;
    private TopUpApprovalService approval;

    @BeforeEach
    void createTables() {
        database = new EmbeddedDatabaseBuilder()
                .setName(UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_UPPER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE;NON_KEYWORDS=VALUE")
                .setType(EmbeddedDatabaseType.H2).build();
        jdbc = JdbcClient.create(database);
        List.of("""
                        CREATE TABLE ODEYSYS_AGENCY_ADVANCE_CREDIT (RECEIPT_NO VARCHAR(50) PRIMARY KEY, CUSTOMER_CODE VARCHAR(50),
                            AMOUNT DECIMAL(20,3), PAYMENT_MODE VARCHAR(1), PAYMENT_TYPE VARCHAR(50), BANK_REF_NO VARCHAR(500),
                            CREATED_BY VARCHAR(50), APPROVED_BY VARCHAR(50), APPROVED_DATE DATETIME, VERIFIED VARCHAR(1),
                            ODEYSYS_STATUS INT, CREATION_DATE DATETIME)""",
                """
                        CREATE TABLE TT_TS_AGENCY_TOPUP (ID INT AUTO_INCREMENT PRIMARY KEY, TP_REF_NO VARCHAR(45), ORDER_ID VARCHAR(45),
                            AGENCY_ID VARCHAR(45), BRANCH_ID VARCHAR(45), AGENT_ID INT, CREATED_BY INT, CURRENCY_CODE VARCHAR(10),
                            APPROVAL_STATUS VARCHAR(5), REMARK VARCHAR(1000), TOP_UP_REMARK VARCHAR(1000))""",
                """
                        CREATE TABLE TT_TS_TRANSACTION (ID INT PRIMARY KEY, ORDER_ID VARCHAR(45), TRANSACTION_ID VARCHAR(45),
                            PAYMENT_GATEWAY_ID INT, DOCUMENT_PATH VARCHAR(200))""",
                "CREATE TABLE TT_ORGANIZATION (ORGANIZATION_ID VARCHAR(50), GROUP_ID INT)",
                "CREATE TABLE TT_USER_GROUP (GROUP_ID INT, GROUP_NAME VARCHAR(100), PARENT_GROUP INT)",
                "CREATE TABLE TT_USER (USER_ID INT, FIRST_NAME VARCHAR(100))",
                "CREATE TABLE TT_GROUP_USER_MAPPING (GROUP_ID INT, USER_ID INT)",
                "CREATE TABLE TT_ENUM_VALUES (TYPE_NAME VARCHAR(100), INT_CODE INT, VALUE VARCHAR(100))",
                """
                        CREATE TABLE TT_ORG_FIN_DETAIL (ORGANIZATION_ID VARCHAR(50) PRIMARY KEY, WALLET_AMOUNT DECIMAL(20,3),
                            TOPUP_BALANCE DECIMAL(20,3), CREDIT_LIMIT_BALANCE DECIMAL(20,3), CREDIT_LIMIT DECIMAL(20,3),
                            ODEYSYS_OS DECIMAL(20,3), TOPUP_REVERSE DECIMAL(20,3), CREDIT_AGENCY INT, IS_BLOCKED INT,
                            CREDIT_TERMS INT, CREDIT_TERMS_DATE DATETIME, ODEYSYS_OS_THRESHOLD INT, LAST_UPDATED_BY INT,
                            LAST_MOD_TIME VARCHAR(45), LAST_TRANSACTION_ID VARCHAR(50), LAST_TRANSACTION_TYPE INT)""",
                """
                        CREATE TABLE SETTLEMENT_DETAILS (ID INT AUTO_INCREMENT PRIMARY KEY, REF_NO VARCHAR(45), AGENCY_CODE VARCHAR(45),
                            TOTAL_AMOUNT DECIMAL(11,3), SETTLEMENT_AMOUNT DECIMAL(11,3), TOPUP_AMOUNT DECIMAL(11,3),
                            CREATION_TIME DATETIME, LAST_MOD_TIME DATETIME, SETTLEMENT_TYPE INT)""",
                """
                        CREATE TABLE TT_ORG_WALLET_TRANSACTION_AUDIT (ORGANIZATION_ID VARCHAR(50), TXN_SEQ INT, PAYMENT_MODE INT,
                            TXN_DATE_TME DATETIME, TXN_MODE INT, TRANSACTION_AMOUNT DECIMAL(20,3), TRANSACTION_TYPE INT,
                            CURRENCY VARCHAR(20), CREDIT_LIMIT DECIMAL(20,3), WALLET_BALANCE DECIMAL(20,3),
                            TOPUP_BALANCE DECIMAL(20,3), CREDIT_LIMIT_BALANCE DECIMAL(20,3), TRANSACTION_ID VARCHAR(30),
                            TXN_DONE_BY_USER_TYPE INT, TXN_DONE_BY INT, LAST_MOD_TIME DATETIME, LAST_MODIFIED_BY INT,
                            PRODUCT_NAME VARCHAR(20), ENTRY_COUNT INT, PRIMARY KEY (ORGANIZATION_ID, TXN_SEQ))""",
                "INSERT INTO TT_USER_GROUP VALUES (1, 'Company', 0), (10, 'Cairo', 1), (11, 'Giza', 1), (20, 'Nile', 10), (21, 'Delta', 11)",
                "INSERT INTO TT_ORGANIZATION VALUES ('BRN10', 10), ('AGN20', 20), ('AGN21', 21)",
                "INSERT INTO TT_USER VALUES (100, 'Adam'), (101, 'Mona')",
                "INSERT INTO TT_GROUP_USER_MAPPING VALUES (10, 6), (11, 7)",
                "INSERT INTO TT_ENUM_VALUES VALUES ('TOP_UP_STATUS', 0, 'Pending'), ('TOP_UP_STATUS', 6, 'Payment Pending')",
                """
                        INSERT INTO TT_ORG_FIN_DETAIL (ORGANIZATION_ID, WALLET_AMOUNT, TOPUP_BALANCE, CREDIT_LIMIT_BALANCE, CREDIT_LIMIT,
                            ODEYSYS_OS, IS_BLOCKED, ODEYSYS_OS_THRESHOLD)
                        VALUES ('AGN20', 780, 30, 750, 1000, 250, 1, 5), ('BRN10', 0, 0, 0, 0, 0, 1, 5)""")
                .forEach(sql -> jdbc.sql(sql).update());
        topUp("T1", "AGN20", "AGN20", 10, 100, "C", "bankTransfer", 0, "P", "2026-01-31 00:00:00", 0, "P");
        topUp("T2", "BRN10", "null", 10, 50.5, "C", "BANK_TRANSFER", 0, "P", "2026-01-31 23:59:59", 0, "P");
        topUp("T3", "AGN21", "AGN21", 11, 70, "A", null, 0, "P", "2026-01-31 12:00:00", 14, "P");
        topUp("T4", "AGN20", "AGN20", 10, 900, "A", "Fawry", 6, "P", "2026-01-31 13:00:00", 0, null);
        topUp("T5", "AGN20", "AGN20", 10, 5, "C", "Refund", 1, "Y", "2026-02-01 00:00:00", 0, "Y");
        JdbcTransactionManager manager = new JdbcTransactionManager(database);
        search = new TopUpSearchService(new TopUpSearchRepository(jdbc), new EnumValueRepository(jdbc));
        approval = new TopUpApprovalService(new TopUpApprovalRepository(jdbc), new WalletRepository(jdbc), new TransactionTemplate(manager));
    }

    private void topUp(String ref, String organization, String agency, int branch, double amount, String mode, String type, int status,
                       String verified, String created, int gateway, String approvalStatus) {
        int id = Integer.parseInt(ref.substring(1));
        jdbc.sql("INSERT INTO ODEYSYS_AGENCY_ADVANCE_CREDIT VALUES (?, ?, ?, ?, ?, ?, '100', NULL, NULL, ?, ?, ?)")
                .params(Arrays.asList(ref, organization, amount, mode, type, "R-" + ref, verified, status, created)).update();
        jdbc.sql("""
                        INSERT INTO TT_TS_AGENCY_TOPUP (TP_REF_NO, ORDER_ID, AGENCY_ID, BRANCH_ID, AGENT_ID, CREATED_BY, CURRENCY_CODE,
                            APPROVAL_STATUS) VALUES (?, ?, ?, ?, 100, 101, 'EGP', ?)""")
                .params(Arrays.asList(ref, "O-" + ref, agency, String.valueOf(branch), approvalStatus)).update();
        // An earlier try of the same order must not repeat the top-up.
        jdbc.sql("INSERT INTO TT_TS_TRANSACTION VALUES (?, ?, ?, ?, ?), (?, ?, ?, 0, 'old')")
                .params(Arrays.asList(id * 10, "O-" + ref, "TR-" + ref, gateway, "doc/" + ref, id, "O-" + ref, "OLD-" + ref)).update();
    }

    @AfterEach
    void dropTables() {
        database.shutdown();
    }

    private static TopUpSearchRequest on(String day, int status) {
        return new TopUpSearchRequest(null, day, day, status, null, null, null, null);
    }

    private List<String> refs(AdminSessionUser user, TopUpSearchRequest request) {
        return search.search(user, request, null, null).payload().stream().map(TopUpRow::bankRefNo).toList();
    }

    @Test
    void searches() {
        assertThat(refs(SUPER_ADMIN, on(DAY, 5))).as("the whole day, newest first").containsExactly("T2", "T4", "T3", "T1");
        assertThat(refs(SUPER_ADMIN, on(DAY, 0))).containsExactly("T2", "T3", "T1");
        assertThat(refs(SUPER_ADMIN, on(DAY, 6))).containsExactly("T4");
        assertThat(refs(SUPER_ADMIN, on("02/01/2026", 3))).as("approved by finance").containsExactly("T5");
        assertThat(refs(SUPER_ADMIN, on("02/01/2026", 1))).isEmpty();
        assertThat(refs(SUPER_ADMIN, on("02/01/2026", -1))).containsExactly("T5");
        assertThat(refs(BRANCH_ADMIN, on(DAY, 0))).containsExactly("T2", "T1");
        assertThat(refs(OTHER_ADMIN, on(DAY, 0))).containsExactly("T3");
        assertThat(refs(SUPER_ADMIN, new TopUpSearchRequest(List.of("AGN20", "AGN21"), DAY, DAY, 0, null, null, null, null)))
                .containsExactly("T3", "T1");
        assertThat(refs(SUPER_ADMIN, new TopUpSearchRequest(List.of(), DAY, DAY, 0, 0, " ", "", "c"))).as("both spellings of the type")
                .containsExactly("T2", "T1");
        assertThat(refs(SUPER_ADMIN, new TopUpSearchRequest(null, DAY, DAY, 0, null, " T1 ", "R-T1", "C"))).containsExactly("T1");
        assertThat(search.search(SUPER_ADMIN, on(DAY, 0), 2, 2)).satisfies(page -> {
            assertThat(page.total()).isEqualTo(3);
            assertThat(page.payload()).containsExactly(new TopUpRow("AGN20 / Cairo", "Nile/Adam", "C", "bankTransfer", "NA", null, null,
                    "R-T1", "T1", "doc/T1", new BigDecimal("100.000"), 0, "2026-01-31T00:00:00", "100", "AGN20", null));
        });
        assertThat(search.search(SUPER_ADMIN, on(DAY, 0), 2, 1).payload().getFirst().paymentType()).isEqualTo("Credit Card");
    }

    @Test
    void withoutDatesTheLastDays() {
        topUp("T6", "AGN20", "AGN20", 10, 5, "C", "Refund", 0, "P", LocalDate.now().minusDays(14) + " 00:00:00", 0, "P");
        topUp("T7", "AGN20", "AGN20", 10, 5, "C", "Refund", 0, "P", LocalDate.now().minusDays(15) + " 23:59:59", 0, "P");
        assertThat(refs(SUPER_ADMIN, on(null, 0))).containsExactly("T6");
        assertThat(refs(SUPER_ADMIN, on("", 0))).containsExactly("T6");
    }

    @Test
    void refusesWrongFilters() {
        for (TopUpSearchRequest request : List.of(on(null, 5), on("2026-01-31", 0), on("02/30/2026", 0),
                new TopUpSearchRequest(null, DAY, "02/01/2026", 5, null, null, null, null),
                new TopUpSearchRequest(null, DAY, null, 0, null, null, null, null),
                new TopUpSearchRequest(null, "02/01/2026", DAY, 0, null, null, null, null),
                new TopUpSearchRequest(null, DAY, DAY, 0, 9, null, null, null),
                new TopUpSearchRequest(null, DAY, DAY, 0, null, null, null, "X"))) {
            assertThatThrownBy(() -> refs(SUPER_ADMIN, request)).isInstanceOf(BadRequestException.class);
        }
    }

    @Test
    void writesTheExcel() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        search.excel(BRANCH_ADMIN, on(DAY, 5)).writeTo(response, "x.xls");
        try (HSSFWorkbook workbook = new HSSFWorkbook(new ByteArrayInputStream(response.getContentAsByteArray()))) {
            Sheet sheet = workbook.getSheetAt(0);
            assertThat(sheet.getLastRowNum()).isEqualTo(5);
            assertThat(sheet.getRow(2).getCell(0).getStringCellValue()).isEqualTo("customerName");
            Row fawry = sheet.getRow(4);
            assertThat(List.of(0, 1, 2, 4, 5, 6, 8, 9)).extracting(i -> fawry.getCell(i).getStringCellValue()).containsExactly(
                    "AGN20 / Cairo", "Nile/Adam", "Online", "900.000", "Payment Pending", "2026-01-31T13:00:00", "R-T4", "Fawry");
        }
    }

    @Test
    void approvingPaysTheOutstandingCreditAndAddsTheRest() {
        audit("AGN20", 1, "TR-OTHER");
        audit("AGN20", 2, "TR-T1");
        assertThat(approval.decide(BRANCH_ADMIN, new TopUpActionRequest("T1", "ok", 1)).message()).isEqualTo("Top Up Approved");

        Map<String, Object> wallet = row("SELECT * FROM TT_ORG_FIN_DETAIL WHERE ORGANIZATION_ID = 'AGN20'");
        assertThat(List.of(wallet.get("WALLET_AMOUNT"), wallet.get("TOPUP_BALANCE"), wallet.get("CREDIT_LIMIT_BALANCE"), wallet.get("ODEYSYS_OS")))
                .containsExactly(new BigDecimal("880.000"), new BigDecimal("0.000"), new BigDecimal("880.000"), new BigDecimal("120.000"));
        assertThat(wallet).containsEntry("IS_BLOCKED", 1).containsEntry("LAST_UPDATED_BY", 6)
                .containsEntry("LAST_TRANSACTION_ID", "TR-T1").containsEntry("LAST_TRANSACTION_TYPE", 2);
        assertThat(row("SELECT * FROM ODEYSYS_AGENCY_ADVANCE_CREDIT WHERE RECEIPT_NO = 'T1'"))
                .containsEntry("ODEYSYS_STATUS", 1).containsEntry("APPROVED_BY", "cairo").doesNotContainEntry("APPROVED_DATE", null);
        assertThat(row("SELECT * FROM TT_TS_AGENCY_TOPUP WHERE TP_REF_NO = 'T1'")).containsEntry("APPROVAL_STATUS", "Y").containsEntry("REMARK", "ok");
        assertThat(row("SELECT * FROM SETTLEMENT_DETAILS")).containsEntry("REF_NO", "T1").containsEntry("AGENCY_CODE", "AGN20")
                .containsEntry("TOTAL_AMOUNT", new BigDecimal("100.000")).containsEntry("SETTLEMENT_AMOUNT", new BigDecimal("130.000"))
                .containsEntry("TOPUP_AMOUNT", new BigDecimal("0.000"));
        assertThat(count("TT_ORG_WALLET_TRANSACTION_AUDIT")).as("the entry of the request is completed").isEqualTo(2);
        assertThat(row("SELECT * FROM TT_ORG_WALLET_TRANSACTION_AUDIT WHERE TXN_SEQ = 2")).containsEntry("WALLET_BALANCE", new BigDecimal("880.000"))
                .containsEntry("TOPUP_BALANCE", new BigDecimal("0.000")).containsEntry("CREDIT_LIMIT", new BigDecimal("1000.000"))
                .containsEntry("LAST_MODIFIED_BY", 6);
        assertThat(row("SELECT * FROM TT_ORG_WALLET_TRANSACTION_AUDIT WHERE TXN_SEQ = 1")).containsEntry("WALLET_BALANCE", null);
    }

    @Test
    void approvingForABranchWithoutAnAuditEntry() {
        audit("BRN10", 4, "TR-OTHER");
        approval.decide(SUPER_ADMIN, new TopUpActionRequest("T2", "", 1));
        assertThat(row("SELECT * FROM TT_ORG_FIN_DETAIL WHERE ORGANIZATION_ID = 'BRN10'")).containsEntry("WALLET_AMOUNT", new BigDecimal("50.500"))
                .containsEntry("TOPUP_BALANCE", new BigDecimal("50.500")).containsEntry("IS_BLOCKED", 0);
        assertThat(row("SELECT * FROM TT_ORG_WALLET_TRANSACTION_AUDIT WHERE TXN_SEQ = 5")).containsEntry("TRANSACTION_ID", "TR-T2")
                .containsEntry("TRANSACTION_AMOUNT", new BigDecimal("50.500")).containsEntry("TOPUP_BALANCE", new BigDecimal("50.500"))
                .containsEntry("CREDIT_LIMIT_BALANCE", new BigDecimal("0.000")).containsEntry("TXN_DONE_BY_USER_TYPE", 2)
                .containsEntry("CURRENCY", "EGP");
    }

    @Test
    void rejectingLeavesTheWalletAlone() {
        assertThat(approval.decide(BRANCH_ADMIN, new TopUpActionRequest("T1", "no money", 2)).message()).isEqualTo("Top Up Rejected");
        assertThat(row("SELECT * FROM ODEYSYS_AGENCY_ADVANCE_CREDIT WHERE RECEIPT_NO = 'T1'")).containsEntry("ODEYSYS_STATUS", 2);
        assertThat(row("SELECT * FROM TT_TS_AGENCY_TOPUP WHERE TP_REF_NO = 'T1'")).containsEntry("APPROVAL_STATUS", "N").containsEntry("REMARK", "no money");
        assertNothingCredited();
    }

    @Test
    void decidesOnlyPendingTopUpsOfTheUsersBranches() {
        for (int action : new int[]{1, 2}) {
            assertThatThrownBy(() -> approval.decide(SUPER_ADMIN, new TopUpActionRequest("T4", "", action)))
                    .as("not paid yet; legacy credited it even when it was rejected").isInstanceOf(ConflictException.class);
            assertThatThrownBy(() -> approval.decide(SUPER_ADMIN, new TopUpActionRequest("T5", "", action))).isInstanceOf(ConflictException.class);
            assertThatThrownBy(() -> approval.decide(OTHER_ADMIN, new TopUpActionRequest("T1", "", action))).isInstanceOf(NotFoundException.class);
            assertThatThrownBy(() -> approval.decide(SUPER_ADMIN, new TopUpActionRequest("T9", "", action))).isInstanceOf(NotFoundException.class);
        }
        assertNothingCredited();
        assertThatThrownBy(() -> approval.decide(SUPER_ADMIN, new TopUpActionRequest("T3", "", 1))).as("no wallet").isInstanceOf(ConflictException.class);
        assertThat(row("SELECT * FROM ODEYSYS_AGENCY_ADVANCE_CREDIT WHERE RECEIPT_NO = 'T3'")).containsEntry("ODEYSYS_STATUS", 0);
    }

    @Test
    void twoApprovalsAtOnceCreditOnce() throws Exception {
        Callable<Boolean> approve = () -> {
            try {
                approval.decide(SUPER_ADMIN, new TopUpActionRequest("T1", "", 1));
                return true;
            } catch (ConflictException e) {
                return false;
            }
        };
        ExecutorService threads = Executors.newFixedThreadPool(2);
        try {
            List<Future<Boolean>> results = threads.invokeAll(List.of(approve, approve));
            assertThat(List.of(results.get(0).get(), results.get(1).get())).containsExactlyInAnyOrder(true, false);
        } finally {
            threads.shutdownNow();
        }
        assertThat(row("SELECT WALLET_AMOUNT FROM TT_ORG_FIN_DETAIL WHERE ORGANIZATION_ID = 'AGN20'")).containsEntry("WALLET_AMOUNT", new BigDecimal("880.000"));
        assertThat(count("SETTLEMENT_DETAILS")).isEqualTo(1);
    }

    private void assertNothingCredited() {
        assertThat(row("SELECT WALLET_AMOUNT FROM TT_ORG_FIN_DETAIL WHERE ORGANIZATION_ID = 'AGN20'")).containsEntry("WALLET_AMOUNT", new BigDecimal("780.000"));
        assertThat(count("SETTLEMENT_DETAILS") + count("TT_ORG_WALLET_TRANSACTION_AUDIT")).isZero();
    }

    private void audit(String organization, int sequence, String transactionId) {
        jdbc.sql("INSERT INTO TT_ORG_WALLET_TRANSACTION_AUDIT (ORGANIZATION_ID, TXN_SEQ, TRANSACTION_ID) VALUES (?, ?, ?)")
                .param(organization).param(sequence).param(transactionId).update();
    }

    private long count(String table) {
        return jdbc.sql("SELECT COUNT(*) FROM " + table).query(Long.class).single();
    }

    private Map<String, Object> row(String sql) {
        return jdbc.sql(sql).query().singleRow();
    }
}
