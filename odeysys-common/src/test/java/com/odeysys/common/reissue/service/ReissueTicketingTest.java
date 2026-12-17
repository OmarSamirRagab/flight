package com.odeysys.common.reissue.service;

import com.odeysys.common.bookingdetails.repository.BookingActionsRepository;
import com.odeysys.common.bookingpayment.model.PendingBankPayment;
import com.odeysys.common.flight.model.TicketOutcome;
import com.odeysys.common.flight.repository.SupplierAccountRepository;
import com.odeysys.common.reissue.ReissueFixtures;
import com.odeysys.common.reissue.ReissueMessages;
import com.odeysys.common.reissue.ReissueServer;
import com.odeysys.common.reissue.ReissueServer.Reply;
import com.odeysys.common.reissue.client.CoreServiceReissueClient;
import com.odeysys.common.reissue.repository.ReissueLockStore;
import com.odeysys.common.reissue.repository.ReissueRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

import static com.odeysys.common.reissue.ReissueFixtures.REF;
import static com.odeysys.common.reissue.service.ReissueEligibilityServiceTest.JSON;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The exchange: called once, its outcome classified, the lock and the records handled for each outcome. */
class ReissueTicketingTest {

    private final ReissueRepository repository = mock(ReissueRepository.class);
    private final BookingActionsRepository actions = mock(BookingActionsRepository.class);
    private final SupplierAccountRepository accounts = mock(SupplierAccountRepository.class);
    private final ReissueLockStore locks = mock(ReissueLockStore.class);
    private final ReissueCompletion completion = mock(ReissueCompletion.class);
    private final ReissueTicketing ticketing = new ReissueTicketing(repository, actions, accounts, locks,
            new CoreServiceReissueClient(JSON), completion, JSON);
    private final ReissueLockStore.Owner owner = new ReissueLockStore.Owner("55", "H1", false);
    private ReissueServer server;

    static ReissueTicketing.Order order() {
        return new ReissueTicketing.Order(REF, "NEW-1", 900, "AGN1", "TravelportNdc", 12, "55", "H1", "R-3", "O1-R",
                List.of(new ReissueTicketing.Traveller(1, "Ali", "Hassan", "1990-01-01", "P1"),
                        new ReissueTicketing.Traveller(2, "Baby", "Hassan", "2025-01-01", null),
                        new ReissueTicketing.Traveller(3, "Sara", "Hassan", "1992-01-01", null)),
                "{\"offers\":{}}", true, List.of("h1", "h2", "h3"), 55, "corr-1");
    }

    @BeforeEach
    void start() throws IOException {
        server = new ReissueServer();
        when(repository.book(REF)).thenReturn(Optional.of(ReissueFixtures.book("TravelportNdc")));
        when(accounts.findAssignedCredentials("AGN1", "TravelportNdc")).thenReturn(List.of(12));
        when(accounts.findAccount(12)).thenReturn(Optional.of(ReissueFixtures.account("TravelportNdc", server.url())));
        when(locks.holdCommitting(REF, owner)).thenReturn(true);
    }

    @AfterEach
    void stop() {
        server.close();
    }

    private void reply(int status, String body) {
        server.replies.put(CoreServiceReissueClient.EXCHANGE_PATH, new Reply(status, body));
    }

    @Test
    void aConfirmedExchangeIsRecordedWithItsTicketsAndTheLockIsReleased() {
        reply(200, """
                {"supplier":"TRAVELPORT_NDC","pnr":"AIR1","gdsPNR":"GDS1","bookingToken":"BT",
                 "tickets":{"a":{"ticketNumber":"077-1","carrierCode":"MS"},"b":{"ticketNumber":"077-2"},
                            "c":{"ticketNumber":"077-3"},"d":{"ticketNumber":"077-4"}},
                 "passengersList":{"a":{"name":{"first":"x","last":"y"},"travelDocument":{"documentNumber":"p1"}},
                   "b":{"name":{"first":"BABY","last":"hassan"},"birthDate":"2025-01-01T00:00:00"},
                   "c":{"name":{"first":"Sara","last":"Hassan"}},
                   "d":{"name":{"first":"Nobody","last":"Else"}}}}""");

        TicketOutcome outcome = ticketing.issue(order());

        assertThat(server.requests).containsExactly(CoreServiceReissueClient.EXCHANGE_PATH
                + " {\"supplier\":\"TRAVELPORT_NDC\",\"credential\":\"EG\",\"responseId\":\"R-3\",\"offerId\":\"O1-R\"}");
        assertThat(outcome.status()).isEqualTo(TicketOutcome.Status.BOOKED);
        assertThat(outcome.pnr()).isEqualTo("AIR1");
        assertThat(outcome.gdsPnr()).isEqualTo("GDS1");
        assertThat(outcome.bookingToken()).isEqualTo("BT");
        assertThat(outcome.tickets()).containsExactlyInAnyOrder(new TicketOutcome.Ticket(1, "077-1", "MS"),
                new TicketOutcome.Ticket(2, "077-2", null), new TicketOutcome.Ticket(3, "077-3", null));
        verify(completion).complete(order());
        verify(locks).release(REF, owner);
        verify(locks, never()).keepCommitting(any(), any());
    }

    @ParameterizedTest
    @CsvSource({
            "409, EXCHANGE_NOT_APPLIED, FAILED",
            "409, FORM_OF_PAYMENT_UNAVAILABLE, FAILED",
            "422, SUPPLIER_REJECTED_EXCHANGE, FAILED",
            "404, BOOKING_NOT_FOUND, FAILED",
            "400, '', FAILED",
            "409, EXCHANGE_ALREADY_COMPLETED, UNKNOWN",
            "409, EXCHANGE_PARTIALLY_APPLIED, UNKNOWN",
            "504, EXCHANGE_OUTCOME_INDETERMINATE, UNKNOWN",
            "502, PROVIDER_UNAVAILABLE, UNKNOWN",
            "500, '', UNKNOWN",
            "503, '', UNKNOWN"})
    void aRefusalFreesTheBookingAndAnUnknownOutcomeKeepsItLocked(int status, String code, String expected) {
        reply(status, code.isEmpty() ? "" : "{\"errorCode\":\"" + code + "\",\"errorMessage\":\"said no\"}");

        TicketOutcome outcome = ticketing.issue(order());

        assertThat(outcome.status()).isEqualTo(TicketOutcome.Status.valueOf(expected));
        assertThat(server.requests).hasSize(1);
        verify(completion, never()).complete(any());
        if (outcome.status() == TicketOutcome.Status.FAILED) {
            verify(locks).release(REF, owner);
        } else {
            verify(locks).keepCommitting(REF, owner);
            verify(locks, never()).release(any(), any());
        }
    }

    @Test
    void anAnswerThatCannotBeReadIsUnknownAndANeverOpenedConnectionFailed() {
        reply(200, "{not json");
        assertThat(ticketing.issue(order()).status()).isEqualTo(TicketOutcome.Status.UNKNOWN);
        reply(200, "");
        assertThat(ticketing.issue(order()).status()).isEqualTo(TicketOutcome.Status.UNKNOWN);
        verify(completion, never()).complete(any());

        server.close();
        assertThat(ticketing.issue(order()).status()).isEqualTo(TicketOutcome.Status.FAILED);
    }

    @Test
    void theBookingIsCheckedAgainBeforeTheExchange() {
        when(repository.book(REF)).thenReturn(Optional.of(new ReissueRepository.BookRow(7, REF, "O", "AGN1", "BR1",
                7, 0, "TravelportNdc", 2, "EGP", null)));
        assertThat(ticketing.issue(order()).message()).isEqualTo("Only a booked booking can be reissued.");

        when(repository.book(REF)).thenReturn(Optional.of(ReissueFixtures.book("TravelportNdc")));
        when(actions.isAutoReissued(REF)).thenReturn(true);
        assertThat(ticketing.issue(order()).status()).isEqualTo(TicketOutcome.Status.FAILED);

        when(actions.isAutoReissued(REF)).thenReturn(false);
        when(locks.holdCommitting(REF, owner)).thenReturn(false);
        assertThat(ticketing.issue(order()).message()).isEqualTo(ReissueMessages.BOOKING_LOCKED_BY_ANOTHER_USER);

        when(locks.holdCommitting(REF, owner)).thenReturn(true);
        when(accounts.findAssignedCredentials("AGN1", "TravelportNdc")).thenReturn(List.of(99));
        assertThat(ticketing.issue(order()).message())
                .isEqualTo(ReissueMessages.NO_SUPPLIER_CREDENTIAL_FOR_ORGANISATION);
        verify(locks).release(eq(REF), eq(owner));
        assertThat(server.requests).isEmpty();
    }

    @Test
    void aBankPaymentCarriesTheOrderAndExchangesWhenConfirmed() {
        reply(200, "{\"pnr\":\"AIR1\"}");
        PendingBankPayment pending = new PendingBankPayment(ReissueTicketing.FLOW, ticketing.payload(order()), null,
                null, List.of(), null);
        assertThat(ticketing.flow()).isEqualTo("REISSUE");
        assertThat(ticketing.issue(pending).booked()).isTrue();
        verify(completion).complete(order());
    }
}
