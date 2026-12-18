package com.odeysys.admin.topup;

import com.odeysys.admin.auth.model.AdminSessionUser;
import com.odeysys.admin.topup.dto.CheckPaymentRequest;
import com.odeysys.admin.topup.dto.PaymentStatus;
import com.odeysys.admin.topup.dto.TopUpActionRequest;
import com.odeysys.admin.topup.repository.TopUpApprovalRepository;
import com.odeysys.admin.topup.service.TopUpApprovalService;
import com.odeysys.admin.topup.service.TopUpPaymentCheckService;
import com.odeysys.common.bookingpayment.repository.WalletRepository;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.exception.NotFoundException;
import com.odeysys.common.topup.client.FawryClient;
import com.odeysys.common.topup.model.FawryPayment;
import com.odeysys.common.topup.repository.FawryPaymentRepository;
import com.odeysys.common.topup.repository.TopUpLedgerRepository;
import com.odeysys.common.topup.service.FawryPaymentService;
import com.odeysys.common.topup.service.FawryPaymentService.Settlement;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Checking a Fawry payment, with the SQL run for real against an in-memory copy of the tables. */
class TopUpPaymentCheckSqlTest {

    private static final AdminSessionUser SUPER_ADMIN = AdminSessionUser.builder().userId(1).userType(1).userAlias("root").build();
    private static final AdminSessionUser BRANCH_ADMIN = AdminSessionUser.builder().userId(6).userType(6).userAlias("cairo").build();
    private static final CheckPaymentRequest REQUEST = new CheckPaymentRequest("T20", "0");

    private final FawryClient fawry = mock(FawryClient.class);
    private EmbeddedDatabase database;
    private JdbcClient jdbc;
    private FawryPaymentService payments;
    private TopUpPaymentCheckService service;
    private TopUpApprovalService approval;

    @BeforeEach
    void createTables() {
        database = new EmbeddedDatabaseBuilder()
                .setName(UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_UPPER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE")
                .setType(EmbeddedDatabaseType.H2).build();
        jdbc = JdbcClient.create(database);
        TopUpTables.create(jdbc);
        List.of("""
                        CREATE TABLE ONLINE_PAYMENT_DETAILS (ID INT AUTO_INCREMENT PRIMARY KEY, UUID VARCHAR(255), CREATED_BY INT,
                            ORGANIZATION_ID VARCHAR(255), TRABSACTION_ID VARCHAR(255), TP_REF_NO VARCHAR(255), ORDER_ID VARCHAR(255),
                            AMOUNT DOUBLE, CURRENCY VARCHAR(10), PAYMENT_ACTION VARCHAR(255), PAYMENT_GATEWAY VARCHAR(255),
                            PAYMENT_STATUS VARCHAR(255), CREATION_TIME TIMESTAMP, LAST_MOD_TIME TIMESTAMP)""",
                """
                        CREATE TABLE FAWRY_PAYMENT_DETAILS (ID INT AUTO_INCREMENT PRIMARY KEY, ONLINE_PAYMENT_DETAILS_ID INT,
                            REFERENCE_NUMBER VARCHAR(100))""")
                .forEach(sql -> jdbc.sql(sql).update());
        startedTopUp("20");
        startedTopUp("21");
        TransactionTemplate transaction = new TransactionTemplate(new JdbcTransactionManager(database));
        payments = new FawryPaymentService(new FawryPaymentRepository(jdbc), new TopUpLedgerRepository(jdbc), transaction);
        TopUpApprovalRepository topUps = new TopUpApprovalRepository(jdbc);
        service = new TopUpPaymentCheckService(payments, fawry, topUps);
        approval = new TopUpApprovalService(topUps, new WalletRepository(jdbc), transaction);
    }

    /** A Fawry top-up of 400 as the portal leaves it until the customer pays. */
    private void startedTopUp(String agency) {
        List.of("INSERT INTO TT_TS_AGENT_ORDER (ORDER_ID, AGENCY_ID, ORDER_TYPE, ORDER_STATUS) VALUES ('O%s', 'AGN%s', 28, 0)",
                "INSERT INTO TT_TS_AGENCY_TOPUP (TP_REF_NO, ORDER_ID, AGENCY_ID, CURRENCY_CODE, AMOUNT, STATUS)"
                        + " VALUES ('T%s', 'O%s', 'AGN%s', 'EGP', 400, 0)",
                "INSERT INTO TT_TS_TRANSACTION (ORDER_ID, TRANSACTION_ID, PAYMENT_GATEWAY_ID, BOOKING_AMOUNT, PG_SERVICE_CHARGE,"
                        + " PAYMENT_CURRENCY, CURRENT_PAYMENT_STATUS, USER_ID) VALUES ('O%s', 'TR%s', 0, 400, 0, 'EGP', 4, 77)",
                "INSERT INTO ODEYSYS_AGENCY_ADVANCE_CREDIT (RECEIPT_NO, CUSTOMER_CODE, AMOUNT, PAYMENT_TYPE, ODEYSYS_STATUS)"
                        + " VALUES ('T%s', 'AGN%s', 400, 'Fawry', 6)",
                "INSERT INTO ONLINE_PAYMENT_DETAILS (UUID, CREATED_BY, ORGANIZATION_ID, TRABSACTION_ID, TP_REF_NO, AMOUNT,"
                        + " PAYMENT_GATEWAY, PAYMENT_STATUS) VALUES ('U%s==', 77, 'AGN%s', 'TR%s', 'T%s', 400, 'FAWRY', 'PAYMENT_PENDING')",
                "INSERT INTO FAWRY_PAYMENT_DETAILS (ONLINE_PAYMENT_DETAILS_ID, REFERENCE_NUMBER)"
                        + " SELECT ID, '963%s' FROM ONLINE_PAYMENT_DETAILS WHERE TP_REF_NO = 'T%s'")
                .forEach(sql -> jdbc.sql(sql.replace("%s", agency)).update());
    }

    @AfterEach
    void dropTables() {
        database.shutdown();
    }

    private void fawrySays(String status, String amount) {
        when(fawry.status("U20==")).thenReturn(new FawryClient.Status(true, status, new BigDecimal(amount), "96320", null));
    }

    private Object value(String sql) {
        return jdbc.sql(sql).query().singleValue();
    }

    private Object credit() {
        return value("SELECT ODEYSYS_STATUS FROM ODEYSYS_AGENCY_ADVANCE_CREDIT WHERE RECEIPT_NO = 'T20'");
    }

    @Test
    void aPaidTopUpWaitsForApproval() {
        fawrySays("PAID", "400.00");
        assertThat(service.check(BRANCH_ADMIN, REQUEST)).isEqualTo(new PaymentStatus("PAID", "96320", null, "U20==", true));

        assertThat(credit()).isEqualTo(0);
        assertThat(value("SELECT PAYMENT_STATUS FROM ONLINE_PAYMENT_DETAILS WHERE TP_REF_NO = 'T20'")).isEqualTo("PAID");
        assertThat(value("SELECT CURRENT_PAYMENT_STATUS FROM TT_TS_TRANSACTION WHERE TRANSACTION_ID = 'TR20'")).isEqualTo(5);
        assertThat(value("SELECT ORDER_STATUS FROM TT_TS_AGENT_ORDER WHERE ORDER_ID = 'O20'")).isEqualTo(2);
        Map<String, Object> topUp = jdbc.sql("SELECT * FROM TT_TS_AGENCY_TOPUP WHERE TP_REF_NO = 'T20'").query().singleRow();
        assertThat(topUp).containsEntry("STATUS", 2).containsEntry("APPROVAL_STATUS", "P").containsEntry("TRANSACTION_ID", "TR20")
                .containsEntry("LAST_UPDATED_BY", 77);
        Map<String, Object> audit = jdbc.sql("SELECT * FROM TT_ORG_WALLET_TRANSACTION_AUDIT WHERE TRANSACTION_ID = 'TR20'").query().singleRow();
        assertThat(audit).containsEntry("TXN_SEQ", 4).containsEntry("PAYMENT_MODE", 0).containsEntry("TXN_DONE_BY", 77)
                .containsEntry("TXN_DONE_BY_USER_TYPE", 3).containsEntry("TRANSACTION_AMOUNT", new BigDecimal("400.000"))
                .containsEntry("WALLET_BALANCE", new BigDecimal("1180.000")).containsEntry("TOPUP_BALANCE", new BigDecimal("430.000"));
        assertThat(value("SELECT WALLET_AMOUNT FROM TT_ORG_FIN_DETAIL WHERE ORGANIZATION_ID = 'AGN20'"))
                .as("only an approval moves money").isEqualTo(new BigDecimal("780.000"));
        assertThat(value("SELECT ODEYSYS_STATUS FROM ODEYSYS_AGENCY_ADVANCE_CREDIT WHERE RECEIPT_NO = 'T21'")).isEqualTo(6);

        approval.decide(BRANCH_ADMIN, new TopUpActionRequest("T20", "ok", 1));
        assertThat(value("SELECT WALLET_AMOUNT FROM TT_ORG_FIN_DETAIL WHERE ORGANIZATION_ID = 'AGN20'"))
                .isEqualTo(new BigDecimal("1180.000"));
        assertThat(service.check(BRANCH_ADMIN, REQUEST).statusChanged()).as("checked again after the approval").isFalse();
        assertThat(credit()).isEqualTo(1);
    }

    @Test
    void aPaymentIsRecordedOnce() {
        fawrySays("PAID", "400.00");
        FawryPayment seenByBoth = payments.findByTopUp("T20").orElseThrow();
        FawryClient.Status paid = fawry.status("U20==");
        assertThat(payments.settle(seenByBoth, paid)).isEqualTo(Settlement.SETTLED);
        assertThat(payments.settle(seenByBoth, paid)).as("the callback came at the same time").isEqualTo(Settlement.ALREADY_SETTLED);
        assertThat(value("SELECT COUNT(*) FROM TT_ORG_WALLET_TRANSACTION_AUDIT WHERE TRANSACTION_ID = 'TR20'")).isEqualTo(1L);
    }

    @Test
    void anExpiredPaymentExpiresTheTopUp() {
        fawrySays("EXPIRED", "400.00");
        assertThat(service.check(SUPER_ADMIN, REQUEST).statusChanged()).isTrue();
        assertThat(credit()).isEqualTo(7);
        assertThat(service.check(SUPER_ADMIN, REQUEST).statusChanged()).isFalse();
        assertThatThrownBy(() -> approval.decide(SUPER_ADMIN, new TopUpActionRequest("T20", "", 1))).isInstanceOf(ConflictException.class);
    }

    @Test
    void anUnpaidOneStaysPending() {
        fawrySays("UNPAID", "400.00");
        assertThat(service.check(SUPER_ADMIN, REQUEST)).isEqualTo(new PaymentStatus("UNPAID", "96320", null, "U20==", false));
        assertThat(credit()).isEqualTo(6);
    }

    @Test
    void refusesWhatItCannotRecord() {
        fawrySays("PAID", "40.00");
        assertThatThrownBy(() -> service.check(SUPER_ADMIN, REQUEST)).isInstanceOf(ConflictException.class)
                .hasMessageContaining("another amount");
        fawrySays("PAID", "400.00");
        jdbc.sql("UPDATE TT_TS_TRANSACTION SET CURRENT_PAYMENT_STATUS = 6 WHERE TRANSACTION_ID = 'TR20'").update();
        assertThatThrownBy(() -> service.check(SUPER_ADMIN, REQUEST)).isInstanceOf(ConflictException.class)
                .hasMessageContaining("could not be recorded");
        when(fawry.status("U20==")).thenReturn(new FawryClient.Status(false, null, null, null, "Order not found"));
        assertThatThrownBy(() -> service.check(SUPER_ADMIN, REQUEST)).isInstanceOf(BadRequestException.class)
                .hasMessage("Order not found");
        assertThat(credit()).isEqualTo(6);
    }

    @Test
    void anotherBranchsOrAnUnknownTopUpIsNotFound() {
        for (String ref : List.of("T21", "T99")) {
            assertThatThrownBy(() -> service.check(BRANCH_ADMIN, new CheckPaymentRequest(ref, "0"))).isInstanceOf(NotFoundException.class);
        }
        verify(fawry, never()).status(any());
    }
}
