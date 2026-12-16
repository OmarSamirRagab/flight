package com.odeysys.common.bookingdetails.repository;

import com.odeysys.common.bookingdetails.model.ChargeRule;
import com.odeysys.common.bookingdetails.model.RefundAction;
import com.odeysys.common.bookingdetails.model.RefundAmounts;
import com.odeysys.common.bookingdetails.model.RefundAmounts.Share;
import com.odeysys.common.bookingdetails.model.RefundBooking;
import com.odeysys.common.bookingdetails.model.RefundRequest;
import com.odeysys.common.bookingdetails.service.RefundBookingService;
import com.odeysys.common.bookingdetails.service.RefundCreditService;
import com.odeysys.common.bookingdetails.service.RefundFixtures;
import com.odeysys.common.bookingdetails.service.RefundIds;
import com.odeysys.common.bookingdetails.service.RefundRequestService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;

import static com.odeysys.common.bookingdetails.service.RefundFixtures.amount;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The refund SQL and its transactions, run for real against an in-memory copy of the tables. */
public class RefundSqlTest {

    private EmbeddedDatabase database;
    private JdbcClient jdbc;
    private TransactionTemplate transaction;
    private RefundBookingRepository bookingRows;
    private RefundRequestRepository requestRows;
    private RefundBookingService bookings;
    private RefundRequestService requests;
    private RefundCreditService credits;
    private final RefundBooking booking = RefundFixtures.booking("AJet");

    /** Alias for H2, which has no {@code FIND_IN_SET}. */
    public static int findInSet(String value, String list) {
        return list == null ? 0 : Arrays.asList(list.split(",")).indexOf(value) + 1;
    }

    @BeforeEach
    void createTables() throws Exception {
        database = new EmbeddedDatabaseBuilder()
                .setName(UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_UPPER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE"
                        + ";LOCK_TIMEOUT=5000")
                .setType(EmbeddedDatabaseType.H2).build();
        try (Connection connection = database.getConnection()) {
            ScriptUtils.executeSqlScript(connection, new ClassPathResource("bookingdetails/refund-schema.sql"));
        }
        jdbc = JdbcClient.create(database);
        transaction = new TransactionTemplate(new DataSourceTransactionManager(database));
        bookingRows = new RefundBookingRepository(jdbc);
        requestRows = new RefundRequestRepository(jdbc);
        BookingDetailsRepository details = new BookingDetailsRepository(jdbc);
        bookings = new RefundBookingService(bookingRows, details, new OrderWorkflowRepository(jdbc));
        requests = new RefundRequestService(requestRows, JsonMapper.builder().build());
        credits = new RefundCreditService(new RefundCreditRepository(jdbc), requestRows, details, new RefundIds("W"));
    }

    @AfterEach
    void dropTables() {
        database.shutdown();
    }

    @Test
    void readsTheBookingAndTheChargeRuleOfItsCountry() {
        RefundBookingRepository.Header header = bookingRows.header(5).orElseThrow();
        assertThat(header.bookingRef()).isEqualTo("R1");
        assertThat(header.money().total()).isEqualByComparingTo("1800");
        assertThat(header.money().supplierOrderId()).isEqualTo("SUP-ORDER");
        assertThat(bookingRows.header(6)).isEmpty();
        assertThat(bookingRows.tickets(5)).hasSize(6).first()
                .satisfies(t -> assertThat(t.fare()).isEqualByComparingTo("1000"));

        ChargeRule refund = bookingRows.chargeRule(7, RefundAction.REFUND).orElseThrow();
        assertThat(refund.leviedBy()).isEqualTo(2);
        assertThat(refund.infant()).isNull();
        assertThat(bookingRows.chargeRule(8, RefundAction.VOID).orElseThrow().adult()).isEqualByComparingTo("60");
        assertThat(bookingRows.chargeRule(7, RefundAction.VOID)).isEmpty();
    }

    @Test
    void cancelsOnePassengerThenTheRest() {
        cancel(1);
        assertThat(bookings.cancelledPassengers(5)).containsExactly(1);
        assertThat(status("TT_TS_FLIGHT_BOOK", "BOOKING_STATUS")).isEqualTo(9);
        assertThat(status("TT_TS_AGENT_ORDER_PRODUCT_REF", "AGENT_BOOKING_STATUS")).isEqualTo(16);
        assertThat(numbers("SELECT BOOKING_STATUS FROM TT_TS_FB_SEGMENT_DETAIL")).containsExactly(2, 2);
        assertThat(numbers("SELECT STATUS FROM TT_TS_AGENT_ORDER_LOG_NOTES ORDER BY LOG_SEQ")).containsExactly(4, 0, 0);
        assertThat(status("TT_TS_FB_PASSENGER_SSR", "BOOKING_STATUS")).isEqualTo(8);

        cancel(2, 3);
        assertThat(status("TT_TS_FLIGHT_BOOK", "BOOKING_STATUS")).isEqualTo(8);
        assertThat(status("TT_TS_AGENT_ORDER_PRODUCT_REF", "AGENT_BOOKING_STATUS")).isEqualTo(9);
        assertThat(status("TT_TS_AGENT_ORDER", "ORDER_STATUS")).isEqualTo(9);
        assertThat(numbers("SELECT BOOKING_STATUS FROM TT_TS_FB_SEGMENT_DETAIL")).containsExactly(9, 9);
        assertThat(numbers("SELECT AGENT_BOOKING_STATUS FROM TT_TS_BOOKING_QUEUE_HISTORY ORDER BY QUEUE_SEQ"))
                .containsExactly(2, 16, 9);
    }

    @Test
    void marksVoidedOnlyWithTheFlagAndWithoutAnOnlineRefund() {
        cancel(1, 2, 3);
        bookings.markVoided("R1", 9);
        assertThat(status("TT_TS_FLIGHT_BOOK", "BOOKING_STATUS")).isEqualTo(8);

        bookings.setVoidFlag("R1");
        int refund = transaction.execute(t -> requests.save(request("W-REFN1", RefundAction.REFUND, 6, 1)));
        bookings.markVoided("R1", 9);
        assertThat(status("TT_TS_FLIGHT_BOOK", "BOOKING_STATUS")).isEqualTo(8);

        jdbc.sql("DELETE FROM AUTOMATIC_REFUND_REQUESTS WHERE AUTO_REFUND_ID = ?").param(refund).update();
        bookings.markVoided("R1", 9);
        assertThat(status("TT_TS_FLIGHT_BOOK", "BOOKING_STATUS")).isEqualTo(12);
        assertThat(status("TT_TS_AGENT_ORDER_PRODUCT_REF", "AGENT_BOOKING_STATUS")).isEqualTo(8);
    }

    @Test
    void aPartlyCancelledVoidBecomesPartiallyVoided() {
        cancel(1);
        bookings.setVoidFlag("R1");
        bookings.markVoided("R1", 9);
        assertThat(status("TT_TS_FLIGHT_BOOK", "BOOKING_STATUS")).isEqualTo(30);
        assertThat(status("TT_TS_AGENT_ORDER_PRODUCT_REF", "AGENT_BOOKING_STATUS")).isEqualTo(30);
    }

    @Test
    void savesTheRequestWithItsPassengersAndFindsAVoidInProgress() {
        int id = requests.save(request("W-VOID1", RefundAction.VOID, RefundRequest.PENDING_APPROVAL, 1, 2));
        assertThat(jdbc.sql("SELECT * FROM AUTOMATIC_REFUND_REQUESTS").query().singleRow())
                .containsEntry("REFUND_ID", "W-VOID1").containsEntry("ACTION_TYPE", 1)
                .containsEntry("TOTAL_REFUND_AMOUNT", amount("900.00")).containsEntry("STATUS", 6);
        assertThat(numbers("SELECT PASSENGER_NO FROM AUTOMATIC_REFUND_REQUEST_PAX_DETAILS WHERE PARENT_AUTO_REFUND_ID = "
                + id)).containsExactly(1, 2);
        assertThat(requestRows.passengersWithVoidInProgress("R1", List.of(2, 3))).containsExactly(2);
        requestRows.moveStatus(id, RefundRequest.PENDING_APPROVAL, RefundRequest.REJECTED, null,
                new Timestamp(0));
        assertThat(requestRows.passengersWithVoidInProgress("R1", List.of(2, 3))).isEmpty();
    }

    @Test
    void aSecondSaveOfTheSameRequestChangesTheFirst() {
        RefundRequest request = request("W-VOID1", RefundAction.VOID, RefundRequest.INITIATED, 1);
        int id = requests.save(request);
        assertThat(requests.saveFailed(request.failed("why"))).isEqualTo(id);
        assertThat(jdbc.sql("SELECT STATUS, APPROVAL_REMARKS FROM AUTOMATIC_REFUND_REQUESTS").query().listOfRows())
                .singleElement().satisfies(row -> assertThat(row).containsEntry("STATUS", 8)
                        .containsEntry("APPROVAL_REMARKS", "why"));
    }

    @Test
    void creditsOnceAndRecordsEverything() {
        cancel(1, 2, 3);
        RefundRequest request = request("W-VOID1", RefundAction.VOID, RefundRequest.INITIATED, 1, 2, 3);
        int id = requests.save(request);

        credit(id, request);

        // 900 pays 1000 outstanding together with 100 of the 300 top-up balance.
        assertWallet("6200", "200", "6000", "0");
        assertThat(status("TT_ORG_FIN_DETAIL", "IS_BLOCKED")).isZero();
        assertThat(requestRows.status(id)).isEqualTo(RefundRequest.REFUNDED);
        assertThat(jdbc.sql("SELECT * FROM REFUND_DETAILS").query().singleRow()).containsEntry("REFUND_ID", "W-VOID1")
                .containsEntry("REFUND_STATUS", 2).containsEntry("REFUND_AMOUNT", amount("960.000"))
                .containsEntry("TOTAL_CANCELLATION_AMOUNT", amount("60.000"))
                .containsEntry("TOTAL_REFUND_AMOUNT", amount("900.000")).containsEntry("TRANSACTION_ID", "TXN1");
        assertThat(jdbc.sql("SELECT TOTAL_REFUND_AMOUNT FROM CANCELLATION_DETAILS ORDER BY PASSENGER_NO")
                .query(BigDecimal.class).list()).containsExactly(amount("900.000"), amount("0.000"), amount("0.000"));
        assertThat(jdbc.sql("SELECT TXN_SEQ, ENTRY_COUNT, WALLET_BALANCE, TRANSACTION_AMOUNT "
                + "FROM TT_ORG_WALLET_TRANSACTION_AUDIT WHERE TXN_SEQ > 41 ORDER BY TXN_SEQ").query().listOfRows())
                .extracting(r -> r.values().toString())
                .containsExactly("[42, 0, 5300.000, 900.000]", "[43, 1, 6200.000, 900.000]");
        assertThat(jdbc.sql("SELECT SETTLEMENT_AMOUNT FROM SETTLEMENT_DETAILS").query(BigDecimal.class).single())
                .isEqualByComparingTo("1100");

        assertThatThrownBy(() -> credit(id, request)).hasMessageContaining("already processed");
        assertWallet("6200", "200", "6000", "0");
        assertThat(requests.creditFailed(id, "late")).isEqualTo(RefundRequest.REFUNDED);
    }

    @Test
    void parallelCreditsOfOneRequestCreditOnce() throws Exception {
        cancel(1, 2, 3);
        RefundRequest request = request("W-VOID1", RefundAction.VOID, RefundRequest.INITIATED, 1, 2, 3);
        int id = requests.save(request);
        int done = 0;
        try (ExecutorService pool = Executors.newFixedThreadPool(4)) {
            List<Future<?>> calls = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                calls.add(pool.submit(() -> credit(id, request)));
            }
            for (Future<?> call : calls) {
                try {
                    call.get();
                    done++;
                } catch (ExecutionException e) {
                    assertThat(e.getCause()).isInstanceOf(RuntimeException.class);
                }
            }
        }
        assertThat(done).isEqualTo(1);
        assertWallet("6200", "200", "6000", "0");
    }

    @Test
    void aFailedCreditChangesNothingAndTheRequestGoesToAnAdmin() {
        RefundRequest request = request("W-REFN1", RefundAction.REFUND, RefundRequest.INITIATED, 1);
        int id = requests.save(request);
        assertNotCredited(id, request, "is not refundable");
        cancel(2);
        assertNotCredited(id, request, "are not all cancelled");
        cancel(1);
        assertNotCredited(id, withGross(request, "2050.02"), "more than the passengers were sold for");
        jdbc.sql("DELETE FROM TT_ORG_FIN_DETAIL").update();
        assertNotCredited(id, request, "No wallet");

        assertThat(numbers("SELECT COUNT(*) FROM REFUND_DETAILS")).containsExactly(0);
        assertThat(requests.creditFailed(id, "why")).isEqualTo(RefundRequest.SYSTEM_FAILED);
    }

    @Test
    void aLaterRefundAddsToTheRecordAndNeverRepeatsAPassenger() {
        cancel(1);
        RefundRequest first = request("W-REFN1", RefundAction.REFUND, RefundRequest.INITIATED, 1);
        credit(requests.save(first), first);
        assertThat(status("REFUND_DETAILS", "REFUND_STATUS")).isEqualTo(RefundRequest.PARTIALLY_REFUNDED);

        RefundRequest again = request("W-REFN2", RefundAction.REFUND, RefundRequest.INITIATED, 1);
        assertNotCredited(requests.save(again), again, "already refunded");

        cancel(2, 3);
        RefundRequest rest = request("W-REFN3", RefundAction.REFUND, RefundRequest.INITIATED, 2, 3);
        RefundRequest small = withGross(rest, "760");
        credit(requests.save(small), small);
        assertThat(jdbc.sql("SELECT REFUND_ID, REFUND_STATUS, REFUND_AMOUNT, TOTAL_REFUND_AMOUNT FROM REFUND_DETAILS")
                .query().singleRow().values()).containsExactly("W-REFN1", 2, amount("1720.000"), amount("1600.000"));
        assertThat(jdbc.sql("SELECT DISTINCT PARENT_REFUND_ID FROM REFUND_DETAILS_HISTORY").query(String.class).list())
                .containsExactly("W-REFN1");
    }

    // ---------------------------------------------------------------- helpers

    private void cancel(Integer... passengerNos) {
        List<Integer> selected = List.of(passengerNos);
        transaction.executeWithoutResult(t -> bookings.cancelLocally(booking, booking.tickets().stream()
                .filter(ticket -> selected.contains(ticket.passengerNo())).toList(), 9));
    }

    private void credit(int id, RefundRequest request) {
        transaction.executeWithoutResult(t -> credits.credit(id, request, booking, "TXN1"));
    }

    private void assertNotCredited(int id, RefundRequest request, String reason) {
        assertThatThrownBy(() -> credit(id, request)).hasMessageContaining(reason);
        assertThat(requestRows.status(id)).isEqualTo(RefundRequest.INITIATED);
    }

    /** Gross 960, charge 60, refund 900. */
    private static RefundRequest request(String id, RefundAction action, int status, int... passengerNos) {
        List<Share> shares = IntStream.of(passengerNos).mapToObj(no -> new Share(no, 0, BigDecimal.ONE, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ONE)).toList();
        return new RefundRequest(id, "R1", action, status == 1, passengerNos.length < 3, status, new RefundAmounts(
                amount("1000"), amount("40"), BigDecimal.ZERO, amount("60"), amount("900"), amount("960"), shares), 9,
                null);
    }

    private static RefundRequest withGross(RefundRequest r, String gross) {
        RefundAmounts a = r.amounts();
        return new RefundRequest(r.refundId(), r.bookingRef(), r.action(), r.automatic(), r.partial(), r.status(),
                new RefundAmounts(a.booking(), a.discount(), a.penalty(), a.charge(), a.refund(), amount(gross),
                        a.shares()), r.userId(), r.remarks());
    }

    private void assertWallet(String... expected) {
        assertThat(jdbc.sql("SELECT WALLET_AMOUNT, TOPUP_BALANCE, CREDIT_LIMIT_BALANCE, ODEYSYS_OS FROM TT_ORG_FIN_DETAIL")
                .query().singleRow().values()).extracting(v -> ((BigDecimal) v).stripTrailingZeros().toPlainString())
                .containsExactly(expected);
    }

    private int status(String table, String column) {
        return jdbc.sql("SELECT " + column + " FROM " + table).query(Integer.class).single();
    }

    private List<Integer> numbers(String sql) {
        return jdbc.sql(sql).query(Integer.class).list();
    }
}
