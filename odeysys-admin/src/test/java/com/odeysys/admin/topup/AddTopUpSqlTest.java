package com.odeysys.admin.topup;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.config.AdminProperties;
import com.odeysys.admin.topup.dto.AddTopUpRequest;
import com.odeysys.admin.topup.dto.TopUpActionRequest;
import com.odeysys.admin.topup.repository.TopUpApprovalRepository;
import com.odeysys.admin.topup.repository.TopUpOwnerRepository;
import com.odeysys.admin.topup.service.AddTopUpService;
import com.odeysys.admin.topup.service.TopUpApprovalService;
import com.odeysys.common.bookingpayment.repository.WalletRepository;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.exception.ForbiddenException;
import com.odeysys.common.file.AttachmentStore;
import com.odeysys.common.topup.repository.TopUpLedgerRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Adding a top-up, with its SQL run for real against an in-memory copy of the tables, then approving it. */
class AddTopUpSqlTest {

    private static final AdminSessionUser SUPER_ADMIN = AdminSessionUser.builder().userId(1).userType(1).userAlias("root").build();
    /** Assigned to branch 10. */
    private static final AdminSessionUser BRANCH_ADMIN = AdminSessionUser.builder().userId(6).userType(6).userAlias("cairo").build();
    private static final String DOC = "0b6f5c1e-8d43-4a43-9d7a-3f1f2c9a1b20";

    private EmbeddedDatabase database;
    private JdbcClient jdbc;
    private final AttachmentStore attachments = mock(AttachmentStore.class);
    private AddTopUpService service;
    private TopUpApprovalService approval;

    @BeforeEach
    void createTables() {
        database = new EmbeddedDatabaseBuilder()
                .setName(UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_UPPER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE")
                .setType(EmbeddedDatabaseType.H2).build();
        jdbc = JdbcClient.create(database);
        List.of("""
                        CREATE TABLE TT_TS_AGENT_ORDER (ID INT AUTO_INCREMENT PRIMARY KEY, ORDER_ID VARCHAR(45), AGENCY_ID VARCHAR(45),
                            BRANCH_ID VARCHAR(45), ORDER_TYPE INT, ORDER_STATUS INT, ORDER_TOTAL DECIMAL(20,3), ORDER_CURRENCY VARCHAR(10),
                            CREATION_TIME DATETIME, CREATED_BY INT, LAST_UPDATED_BY INT, LAST_MOD_TIME DATETIME, AGENT_BOOKING_STATUS INT,
                            PLACED_IN_QUEUE INT, ODEYSYS_BOOKING_STATUS INT, LOCKED_STATUS INT, LAST_LOCK_ACQUIRED_BY INT,
                            AGENT_OR_MANAGER_ID INT)""",
                """
                        CREATE TABLE TT_TS_AGENT_ORDER_PRODUCT_REF (ID INT, SEQUENCE INT, ORDER_TYPE INT, PRODUCT_TYPE INT,
                            BOOKED_FROM INT, CREATION_TIME DATETIME, CREATED_BY INT, AGENT_BOOKING_STATUS INT, TTHREE_BOOKING_STATUS INT,
                            BOOKING_REF_NO VARCHAR(45), TRANSACTION_ID VARCHAR(45), LAST_MOD_TIME DATETIME, LAST_UPDATED_BY INT)""",
                """
                        CREATE TABLE TT_TS_AGENCY_TOPUP (ID INT AUTO_INCREMENT PRIMARY KEY, TP_REF_NO VARCHAR(45), ORDER_ID VARCHAR(45),
                            AGENCY_ID VARCHAR(45), BRANCH_ID VARCHAR(45), AGENT_ID INT, CURRENCY_CODE VARCHAR(10), AMOUNT DECIMAL(18,2),
                            STATUS INT, TRANSACTION_STATUS INT, CREATION_TIME DATETIME, LAST_MOD_TIME DATETIME, CREATED_BY INT,
                            LAST_UPDATED_BY INT, TOP_UP_REMARK VARCHAR(1000), RECIEPT_NUMBER VARCHAR(20), APPROVAL_STATUS VARCHAR(5),
                            TRANSACTION_ID VARCHAR(20), REMARK VARCHAR(1000))""",
                """
                        CREATE TABLE TT_TS_AGENCY_TOPUP_INVOICE (ID INT, TP_REF_NO VARCHAR(45), TOPUP_AMOUNT DECIMAL(18,2),
                            TXN_AMOUNT DECIMAL(18,2), AGENCY_INVOICE_AMOUNT DECIMAL(18,2), TRANSACTION_ID VARCHAR(45), CURRENCY VARCHAR(10),
                            STATUS INT, CREATION_TIME DATETIME, LAST_MOD_TIME DATETIME, CREATED_BY INT, LAST_UPDATED_BY INT)""",
                """
                        CREATE TABLE TT_TS_TRANSACTION (ID INT AUTO_INCREMENT PRIMARY KEY, ORDER_ID VARCHAR(45), TRANSACTION_ID VARCHAR(45),
                            PAYMENT_MODE INT, PAYMENT_GATEWAY_ID INT, PRODUCT_TYPE INT, USER_ID INT, BOOKING_AMOUNT DECIMAL(20,3),
                            PG_PAYMENT_AMOUNT DECIMAL(20,3), PG_SERVICE_CHARGE DECIMAL(20,3), TOTAL_AMOUNT DECIMAL(20,3),
                            ADJUSTMENT_AMOUNT DECIMAL(20,3), PAYMENT_CURRENCY VARCHAR(10), CURRENT_PAYMENT_STATUS INT,
                            PAYMENT_RESPONSE_CODE VARCHAR(45), PAYMENT_RESPONSE_DESC VARCHAR(45), SETTELEMENT_ID VARCHAR(45),
                            TRANS_TOKEN VARCHAR(45), DOC_REFERENCE_NO VARCHAR(45), TRANSACTION_REMARK VARCHAR(45), JSESSION_ID VARCHAR(100),
                            BOOKER_ID INT, CREATED_BY INT, LAST_UPDATED_BY INT, CREATION_TIME DATETIME, LAST_MOD_TIME DATETIME,
                            FOP_SUPPLIER INT, FOP_CUSTOMER INT, BATCH_NUMBER INT, CROSSSELLING_DISCOUNT INT, STATUS INT,
                            RECONCILE_WITH_PG INT, SETTLEMENT_TYPE INT, REQUEST_ORIGIN INT, WALLET_PAYMENT_TYPE INT, FOP_SUPPLIER2 INT,
                            CUSTOMER_AMOUNT INT, DOCUMENT_PATH VARCHAR(200), PG_SERVICE_CHARGE_PERCENT DECIMAL(10,3), PG_PAYMENT_STATUS INT)""",
                """
                        CREATE TABLE TT_TS_TRANSACTION_DETAILS (ID INT, PRODUCT_BOOKING_REF VARCHAR(45), CURRENT_BOOKING_STATUS INT,
                            CURRENT_REFUND_STATUS INT, LAST_MOD_TIME DATETIME, LAST_UPDATED_BY INT, FOP_SUPPLIER INT, FOP_CUSTOMER INT,
                            FOP_SUPPLIER2 INT)""",
                "CREATE TABLE TAB_SEQUENCE_MANAGER (SEQ_NAME VARCHAR(45), SEQ_VALUE VARCHAR(45))",
                """
                        CREATE TABLE ODEYSYS_AGENCY_ADVANCE_CREDIT (RECEIPT_NO VARCHAR(50) PRIMARY KEY, CUSTOMER_CODE VARCHAR(50),
                            AMOUNT DECIMAL(20,3), CREATION_DATE DATETIME, CREATED_BY VARCHAR(50), REVERSE_AMOUNT DECIMAL(20,3),
                            PAYMENT_MODE VARCHAR(1), BANK_REF_NO VARCHAR(500), PAYMENT_TYPE VARCHAR(50), ODEYSYS_STATUS INT,
                            VERIFIED VARCHAR(1), SYNC_WITH_NTT_STATUS INT, APPROVED_BY VARCHAR(50), APPROVED_DATE DATETIME)""",
                """
                        CREATE TABLE TT_ORG_FIN_DETAIL (ORGANIZATION_ID VARCHAR(50) PRIMARY KEY, WALLET_AMOUNT DECIMAL(20,3),
                            TOPUP_BALANCE DECIMAL(20,3), CREDIT_LIMIT_BALANCE DECIMAL(20,3), CREDIT_LIMIT DECIMAL(20,3),
                            ODEYSYS_OS DECIMAL(20,3), TOPUP_REVERSE DECIMAL(20,3), CREDIT_AGENCY INT, IS_BLOCKED INT,
                            CREDIT_TERMS INT, CREDIT_TERMS_DATE DATETIME, ODEYSYS_OS_THRESHOLD INT, LAST_UPDATED_BY INT,
                            LAST_MOD_TIME VARCHAR(45), LAST_TRANSACTION_ID VARCHAR(50), LAST_TRANSACTION_TYPE INT,
                            TOPUP_AMOUNT_LIMIT VARCHAR(45))""",
                """
                        CREATE TABLE TT_ORG_WALLET_TRANSACTION_AUDIT (ORGANIZATION_ID VARCHAR(50), TXN_SEQ INT, PAYMENT_MODE INT,
                            TXN_DATE_TME DATETIME, TXN_MODE INT, TRANSACTION_AMOUNT DECIMAL(20,3), TRANSACTION_TYPE INT,
                            CURRENCY VARCHAR(20), CREDIT_LIMIT DECIMAL(20,3), WALLET_BALANCE DECIMAL(20,3),
                            TOPUP_BALANCE DECIMAL(20,3), CREDIT_LIMIT_BALANCE DECIMAL(20,3), TRANSACTION_ID VARCHAR(30),
                            TXN_DONE_BY_USER_TYPE INT, TXN_DONE_BY INT, LAST_MOD_TIME DATETIME, LAST_MODIFIED_BY INT,
                            PRODUCT_NAME VARCHAR(20), ENTRY_COUNT INT, PRIMARY KEY (ORGANIZATION_ID, TXN_SEQ))""",
                """
                        CREATE TABLE SETTLEMENT_DETAILS (ID INT AUTO_INCREMENT PRIMARY KEY, REF_NO VARCHAR(45), AGENCY_CODE VARCHAR(45),
                            TOTAL_AMOUNT DECIMAL(11,3), SETTLEMENT_AMOUNT DECIMAL(11,3), TOPUP_AMOUNT DECIMAL(11,3),
                            CREATION_TIME DATETIME, LAST_MOD_TIME DATETIME, SETTLEMENT_TYPE INT)""",
                "CREATE TABLE TT_ORGANIZATION (ORGANIZATION_ID VARCHAR(50), GROUP_ID INT, COUNTRY_ID INT)",
                "CREATE TABLE TT_COUNTRY (COUNTRY_ID INT, CURRENCY_CODE VARCHAR(10))",
                "CREATE TABLE TT_USER_GROUP (GROUP_ID INT, GROUP_NAME VARCHAR(100), PARENT_GROUP INT)",
                "CREATE TABLE TT_GROUP_USER_MAPPING (GROUP_ID INT, USER_ID INT)",
                "INSERT INTO TAB_SEQUENCE_MANAGER VALUES ('BatchNumber', '77')",
                "INSERT INTO TT_COUNTRY VALUES (63, 'EGP')",
                "INSERT INTO TT_USER_GROUP VALUES (1, 'Egypt', 0), (10, 'Cairo', 1), (11, 'Giza', 1), (20, 'Nile', 10), (21, 'Delta', 11)",
                "INSERT INTO TT_ORGANIZATION VALUES ('BRN10', 10, 63), ('BRN11', 11, 63), ('AGN20', 20, 63), ('AGN21', 21, 63)",
                "INSERT INTO TT_GROUP_USER_MAPPING VALUES (10, 6)",
                """
                        INSERT INTO TT_ORG_FIN_DETAIL (ORGANIZATION_ID, WALLET_AMOUNT, TOPUP_BALANCE, CREDIT_LIMIT_BALANCE, CREDIT_LIMIT,
                            ODEYSYS_OS, IS_BLOCKED, ODEYSYS_OS_THRESHOLD, TOPUP_AMOUNT_LIMIT)
                        VALUES ('AGN20', 780, 30, 750, 1000, 250, 1, 5, '500.0'), ('BRN10', 0, 0, 0, 0, 0, 0, 5, NULL)""",
                "INSERT INTO TT_ORG_WALLET_TRANSACTION_AUDIT (ORGANIZATION_ID, TXN_SEQ, TRANSACTION_ID) VALUES ('AGN20', 3, 'OLD')")
                .forEach(sql -> jdbc.sql(sql).update());
        when(attachments.store(eq(DOC), eq("TopUp"), anyString())).thenAnswer(call -> "/fstore/org/TopUp/" + call.getArgument(2) + "/r.pdf");
        TransactionTemplate transaction = new TransactionTemplate(new JdbcTransactionManager(database));
        AdminProperties properties = new AdminProperties(null, null, null, "NDCEG");
        service = new AddTopUpService(new TopUpOwnerRepository(jdbc), new TopUpLedgerRepository(jdbc), attachments, properties, transaction);
        approval = new TopUpApprovalService(new TopUpApprovalRepository(jdbc), new WalletRepository(jdbc), transaction);
    }

    @AfterEach
    void dropTables() {
        database.shutdown();
    }

    private static AddTopUpRequest request(long branch, String agency, double amount, String receipt) {
        return new AddTopUpRequest(branch, agency, amount, DOC, receipt, "hello", 0);
    }

    @Test
    void addsATopUpForAnAgencyThatWaitsForApproval() {
        assertThat(service.add(BRANCH_ADMIN, request(10, "AGN20", 400, "Admin-11111"), "S1").message())
                .isEqualTo("Your Top up has been processed successfully and send for approval!!");

        Map<String, Object> topUp = row("SELECT * FROM TT_TS_AGENCY_TOPUP");
        String ref = (String) topUp.get("TP_REF_NO");
        String orderId = (String) topUp.get("ORDER_ID");
        assertThat(ref).matches("NDCEG-TOP-F\\d{6}[A-Za-z0-9]{6}");
        assertThat(orderId).matches("AGN20ORD\\d{6}[A-Z0-9]{6}");
        assertThat(topUp).containsEntry("AGENCY_ID", "AGN20").containsEntry("BRANCH_ID", "10").containsEntry("AGENT_ID", 6)
                .containsEntry("CURRENCY_CODE", "EGP").containsEntry("STATUS", 2).containsEntry("APPROVAL_STATUS", "P")
                .containsEntry("RECIEPT_NUMBER", "Admin-11111").containsEntry("TOP_UP_REMARK", "hello");
        assertThat(row("SELECT * FROM TT_TS_AGENT_ORDER")).containsEntry("ORDER_ID", orderId).containsEntry("AGENCY_ID", "AGN20")
                .containsEntry("BRANCH_ID", "BRN10").containsEntry("ORDER_STATUS", 2).containsEntry("CREATED_BY", 6);
        Map<String, Object> transaction = row("SELECT * FROM TT_TS_TRANSACTION");
        assertThat(transaction).containsEntry("PAYMENT_MODE", 1).containsEntry("PAYMENT_GATEWAY_ID", 0).containsEntry("USER_ID", 6)
                .containsEntry("CURRENT_PAYMENT_STATUS", 5).containsEntry("JSESSION_ID", "S1").containsEntry("BATCH_NUMBER", 77)
                .containsEntry("DOCUMENT_PATH", "/fstore/org/TopUp/" + orderId + "/r.pdf");
        assertThat(row("SELECT * FROM ODEYSYS_AGENCY_ADVANCE_CREDIT")).containsEntry("RECEIPT_NO", ref).containsEntry("CUSTOMER_CODE", "AGN20")
                .containsEntry("AMOUNT", new BigDecimal("400.000")).containsEntry("CREATED_BY", "6").containsEntry("PAYMENT_MODE", "C")
                .containsEntry("BANK_REF_NO", "Admin-11111").containsEntry("PAYMENT_TYPE", "bankTransfer").containsEntry("ODEYSYS_STATUS", 0)
                .containsEntry("VERIFIED", "P");
        assertThat(row("SELECT * FROM TT_ORG_WALLET_TRANSACTION_AUDIT WHERE TXN_SEQ = 4")).containsEntry("PAYMENT_MODE", 1)
                .containsEntry("TRANSACTION_ID", transaction.get("TRANSACTION_ID")).containsEntry("WALLET_BALANCE", new BigDecimal("1180.000"))
                .containsEntry("TXN_DONE_BY_USER_TYPE", 6).containsEntry("TXN_DONE_BY", 6);
        assertThat(row("SELECT WALLET_AMOUNT FROM TT_ORG_FIN_DETAIL WHERE ORGANIZATION_ID = 'AGN20'"))
                .as("only an approval moves money").containsEntry("WALLET_AMOUNT", new BigDecimal("780.000"));

        approval.decide(SUPER_ADMIN, new TopUpActionRequest(ref, "ok", 1));
        assertThat(row("SELECT * FROM TT_ORG_FIN_DETAIL WHERE ORGANIZATION_ID = 'AGN20'")).containsEntry("WALLET_AMOUNT", new BigDecimal("1180.000"))
                .containsEntry("ODEYSYS_OS", new BigDecimal("0.000")).containsEntry("TOPUP_BALANCE", new BigDecimal("180.000"))
                .containsEntry("IS_BLOCKED", 0);
        assertThat(count("TT_ORG_WALLET_TRANSACTION_AUDIT")).as("the entry of the request is completed").isEqualTo(2);
    }

    @Test
    void addsATopUpForTheBranchItself() {
        service.add(SUPER_ADMIN, request(11, " ", 50, "Admin-22222"), "S1");
        assertThat(row("SELECT * FROM TT_TS_AGENCY_TOPUP")).containsEntry("AGENCY_ID", "null").containsEntry("BRANCH_ID", "11");
        assertThat(row("SELECT * FROM TT_TS_AGENT_ORDER")).containsEntry("AGENCY_ID", "null").containsEntry("BRANCH_ID", "BRN11");
        assertThat((String) row("SELECT ORDER_ID FROM TT_TS_AGENT_ORDER").get("ORDER_ID")).startsWith("BRN11ORD");
        assertThat(row("SELECT * FROM ODEYSYS_AGENCY_ADVANCE_CREDIT")).containsEntry("CUSTOMER_CODE", "BRN11");
        assertThat(row("SELECT * FROM TT_ORG_WALLET_TRANSACTION_AUDIT WHERE ORGANIZATION_ID = 'BRN11'")).containsEntry("TXN_SEQ", 1)
                .containsEntry("WALLET_BALANCE", new BigDecimal("50.000"));
    }

    @Test
    void onlyForTheUsersBranchesAndTheirAgencies() {
        for (AddTopUpRequest request : List.of(request(11, null, 50, "Admin-1"), request(11, "AGN21", 50, "Admin-1"),
                request(10, "AGN21", 50, "Admin-1"), request(20, null, 50, "Admin-1"), request(99, null, 50, "Admin-1"))) {
            assertThatThrownBy(() -> service.add(BRANCH_ADMIN, request, "S")).isInstanceOf(ForbiddenException.class);
        }
        assertThatThrownBy(() -> service.add(SUPER_ADMIN, request(10, "AGN21", 50, "Admin-1"), "S")).isInstanceOf(ForbiddenException.class);
        verify(attachments, never()).store(anyString(), anyString(), anyString());
        assertThat(count("TT_TS_AGENCY_TOPUP")).isZero();
    }

    @Test
    void refusesWrongValuesTheLimitAndTheSameReceiptTwice() {
        for (AddTopUpRequest request : List.of(request(10, "AGN20", 0, "Admin-1"), request(10, "AGN20", -5, "Admin-1"),
                request(10, "AGN20", Double.NaN, "Admin-1"), new AddTopUpRequest(10L, "AGN20", 5.0, DOC, "Admin-1", null, 7),
                new AddTopUpRequest(10L, "AGN20", 5.0, DOC, "Admin-1", null, 9))) {
            assertThatThrownBy(() -> service.add(SUPER_ADMIN, request, "S")).isInstanceOf(BadRequestException.class);
        }
        assertThatThrownBy(() -> service.add(SUPER_ADMIN, request(10, "AGN20", 500.01, "Admin-1"), "S"))
                .isInstanceOf(ConflictException.class).hasMessage("Amount should not be more than topup limit amount.");
        service.add(SUPER_ADMIN, request(10, "AGN20", 500, "Admin-1"), "S");
        assertThatThrownBy(() -> service.add(SUPER_ADMIN, request(10, "AGN20", 500, "Admin-1"), "S")).isInstanceOf(ConflictException.class);
        String ref = (String) row("SELECT TP_REF_NO FROM TT_TS_AGENCY_TOPUP").get("TP_REF_NO");
        approval.decide(SUPER_ADMIN, new TopUpActionRequest(ref, "no", 2));
        service.add(SUPER_ADMIN, request(10, "AGN20", 500, "Admin-1"), "S");
        assertThat(count("TT_TS_AGENCY_TOPUP")).as("again after the first was rejected").isEqualTo(2);
    }

    private long count(String table) {
        return jdbc.sql("SELECT COUNT(*) FROM " + table).query(Long.class).single();
    }

    private Map<String, Object> row(String sql) {
        return jdbc.sql(sql).query().singleRow();
    }
}
