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
        TopUpTables.create(jdbc);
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
