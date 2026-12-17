package com.odeysys.common.flight.client.ndc;

import com.odeysys.common.flight.model.SelectedExtras;
import com.odeysys.common.flight.client.HoldConnector;
import com.odeysys.common.flight.model.PassengerInput;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.SupplierOfferState;
import com.odeysys.common.flight.model.TicketOutcome;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;

import java.net.ConnectException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NdcBookConnectorTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String V2_SUPPLIER = NdcShoppingConnector.V2_SUPPLIERS.iterator().next();

    private NdcIntegrationClient client;
    private NdcBookConnector connector;

    @BeforeEach
    void setUp() {
        client = mock(NdcIntegrationClient.class);
        connector = new NdcBookConnector(mock(NdcSupplierCatalog.class), client, JSON, Duration.ofSeconds(180));
    }

    private static SupplierAccount account(String supplier) {
        return new SupplierAccount(5, supplier, 2, 42, "X", "EGP", 0, 1000, 2000,
                Map.of("NDC_URL", "https://ndc.example/", "X_API_KEY", "k", "CLIENT_ID", "c"), 2, 3000, 4000);
    }

    private static PassengerInput passenger(int sequence, String first, String last) {
        return new PassengerInput(sequence, 1, 0, null, first, last, LocalDate.of(1990, 5, 1), "j@x.com", "20", "100",
                new PassengerInput.Document(1, "A123", LocalDate.of(2030, 1, 1)), "EG");
    }

    private static HoldConnector.HoldCall call() {
        return new HoldConnector.HoldCall(new SupplierOfferState("ndc", "Svc", "EGY", "search-resp", "OFF-C",
                List.of("J1")), "resp-2", "OFF-2", List.of(passenger(1, "John", "Doe"), passenger(2, "Jane", "Doe")),
                null, true, "corr-1", SelectedExtras.NONE);
    }

    private TicketOutcome answer(String json) {
        when(client.post(any(), any(), any(), eq(NdcBookApi.BookResponse.class), eq("corr-1")))
                .thenReturn(JSON.readValue(json, NdcBookApi.BookResponse.class));
        return connector.book(account("V1Svc"), call());
    }

    private TicketOutcome failure(int status, String body, Throwable cause) {
        doThrow(new NdcIntegrationClient.NdcCallException(status, body, "call failed", cause)).when(client)
                .post(any(), any(), any(), any(), any());
        return connector.book(account("V1Svc"), call());
    }

    @Test
    void aTicketedAnswerGivesEachPassengerTheirTicketByName() {
        TicketOutcome outcome = answer("""
                {"PNR":"ABC123","gdsPNR":"GDS9","bookingToken":"tok",
                 "tickets":{"P1":{"ticketNumber":"077-1","carrierCode":"MS"},"P2":{"ticketNumber":"077-2"}},
                 "passengersList":{"P1":{"name":{"first":"JANE","last":"DOE"}},"P2":{"name":{"first":"john ","last":"Doe"}}}}
                """);
        assertThat(outcome.booked()).isTrue();
        assertThat(outcome.pnr()).isEqualTo("ABC123");
        assertThat(outcome.gdsPnr()).isEqualTo("GDS9");
        assertThat(outcome.bookingToken()).isEqualTo("tok");
        assertThat(outcome.tickets()).containsExactly(new TicketOutcome.Ticket(1, "077-2", null),
                new TicketOutcome.Ticket(2, "077-1", "MS"));
    }

    @Test
    void aPnrWithoutTicketNumbersIsStillBookedAsLegacy() {
        assertThat(answer("{\"PNR\":\"ABC123\"}").booked()).isTrue();
    }

    @Test
    void anAnswerWithoutPnrAndTicketsIsUnknown() {
        assertThat(answer("{}").status()).isEqualTo(TicketOutcome.Status.UNKNOWN);
    }

    @Test
    void aRefusalWithAReasonIsAFailure() {
        TicketOutcome outcome = failure(409, "{\"errorCode\":\"NDC-1\",\"errorMessage\":\"Fare expired\"}", null);
        assertThat(outcome.status()).isEqualTo(TicketOutcome.Status.FAILED);
        assertThat(outcome.errorCode()).isEqualTo("NDC-1");
        assertThat(outcome.message()).isEqualTo("Fare expired");
    }

    @Test
    void onlyAConnectionThatWasNeverMadeIsAFailureWithoutAnAnswer() {
        assertThat(failure(0, null, new ConnectException("refused")).status()).isEqualTo(TicketOutcome.Status.FAILED);
        assertThat(failure(0, null, new SocketTimeoutException("Connect timed out")).status())
                .isEqualTo(TicketOutcome.Status.FAILED);
    }

    @Test
    void anUnansweredOrBrokenCallIsUnknown() {
        assertThat(failure(0, null, new SocketTimeoutException("Read timed out")).status())
                .isEqualTo(TicketOutcome.Status.UNKNOWN);
        assertThat(failure(0, null, new SocketException("Connection reset")).status())
                .isEqualTo(TicketOutcome.Status.UNKNOWN);
        assertThat(failure(200, "", null).status()).isEqualTo(TicketOutcome.Status.UNKNOWN);
        assertThat(failure(504, "<html>gateway</html>", null).status()).isEqualTo(TicketOutcome.Status.UNKNOWN);
        assertThat(failure(400, "", null).status()).isEqualTo(TicketOutcome.Status.FAILED);
    }

    @Test
    void v1SendsThePassengersAndWaitsLongerThanASearch() {
        answer("{\"PNR\":\"ABC123\"}");
        ArgumentCaptor<NdcIntegrationClient.Endpoint> endpoint = ArgumentCaptor.forClass(
                NdcIntegrationClient.Endpoint.class);
        ArgumentCaptor<Object> request = ArgumentCaptor.forClass(Object.class);
        verify(client).post(endpoint.capture(), eq("/api/FlightBooking/Book"), request.capture(), any(), any());
        assertThat(endpoint.getValue().readTimeoutMs()).isEqualTo(180_000);
        assertThat(JSON.writeValueAsString(request.getValue())).contains("\"passengersList\":{\"0\":")
                .endsWith("\"selectedBundles\":[],\"selectedOfferId\":\"OFF-2\",\"bspCommissionType\":null}");
    }

    @Test
    void v2SuppliersUseTheV2Path() {
        when(client.post(any(), any(), any(), eq(NdcBookApi.BookResponse.class), any()))
                .thenReturn(new NdcBookApi.BookResponse("P", null, null, null, null));
        connector.book(account(V2_SUPPLIER), call());
        verify(client).post(any(), eq("/api/v2/FlightBooking/Book"), any(NdcHoldApi.HoldV2Request.class), any(),
                any());
    }
}
