package com.odeysys.common.flight.client.ndc;

import com.odeysys.common.flight.client.PayAfterHoldConnector;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.TicketOutcome;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NdcPayAfterHoldConnectorTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final PayAfterHoldConnector.Call CALL = new PayAfterHoldConnector.Call("APNR", "GPNR", "btok",
            "Samir", true, List.of(new PayAfterHoldConnector.Passenger(1, "Omar", "Samir")), "corr");

    private static SupplierAccount account(String supplier) {
        return new SupplierAccount(5, supplier, 2, 42, "X", "EGP", 0, 1000, 2000,
                Map.of("NDC_URL", "https://ndc.example/", "X_API_KEY", "k", "CLIENT_ID", "c"), 2, 3000, 4000);
    }

    private static String v1Supplier() {
        return "IndgoNDC";
    }

    private NdcPayAfterHoldConnector connector(NdcIntegrationClient client) {
        NdcSupplierCatalog catalog = new NdcSupplierCatalog();
        return new NdcPayAfterHoldConnector(catalog, client, new NdcBookConnector(catalog, client, JSON,
                Duration.ofSeconds(180)), Duration.ofSeconds(180));
    }

    @Test
    void v1SendsTheHoldReferencesAndPlacesTheTickets() {
        NdcIntegrationClient client = mock(NdcIntegrationClient.class);
        when(client.post(any(), any(), any(), eq(NdcBookApi.BookResponse.class), eq("corr"))).thenReturn(
                JSON.readValue("{\"tickets\":{\"P1\":{\"ticketNumber\":\"077-1\"}},\"passengersList\":{\"P1\":"
                        + "{\"name\":{\"first\":\"OMAR\",\"last\":\"samir\"}}}}", NdcBookApi.BookResponse.class));
        String supplier = v1Supplier();
        TicketOutcome outcome = connector(client).pay(account(supplier), CALL);

        assertThat(outcome.booked()).as(outcome.toString()).isTrue();
        assertThat(outcome.tickets()).containsExactly(new TicketOutcome.Ticket(1, "077-1", null));
        ArgumentCaptor<Object> request = ArgumentCaptor.forClass(Object.class);
        verify(client).post(any(), eq("/api/FlightBooking/BookAfterHold"), request.capture(), any(), any());
        assertThat(JSON.writeValueAsString(request.getValue())).endsWith("\"pnr\":\"APNR\",\"bspCommissionType\":null,"
                + "\"bookingToken\":\"btok\",\"gdsPNR\":\"GPNR\",\"surName\":\"Samir\"}");
    }

    @Test
    void v2SuppliersUseTheV2PathWithTheEmailFlag() {
        NdcIntegrationClient client = mock(NdcIntegrationClient.class);
        when(client.post(any(), any(), any(), eq(NdcBookApi.BookResponse.class), any()))
                .thenReturn(new NdcBookApi.BookResponse(null, null, null, null, null));
        String supplier = "AJet";
        connector(client).pay(account(supplier), CALL);
        ArgumentCaptor<Object> request = ArgumentCaptor.forClass(Object.class);
        verify(client).post(any(), eq("/api/V2/FlightBooking/BookAfterHold"), request.capture(), any(), any());
        assertThat(JSON.writeValueAsString(request.getValue())).endsWith("\"sendEmailNotification\":true}");
    }

    @Test
    void errorsAreClassifiedAsForBooking() {
        NdcIntegrationClient client = mock(NdcIntegrationClient.class);
        doThrow(new NdcIntegrationClient.NdcCallException(409, "{\"errorCode\":\"E1\",\"errorMessage\":\"Expired\"}",
                "x", null)).when(client).post(any(), any(), any(), any(), any());
        assertThat(connector(client).pay(account(v1Supplier()), CALL).status()).isEqualTo(TicketOutcome.Status.FAILED);
        NdcIntegrationClient timeout = mock(NdcIntegrationClient.class);
        doThrow(new NdcIntegrationClient.NdcCallException(0, null, "x",
                new java.net.SocketTimeoutException("Read timed out"))).when(timeout).post(any(), any(), any(), any(),
                any());
        assertThat(connector(timeout).pay(account(v1Supplier()), CALL).status())
                .isEqualTo(TicketOutcome.Status.UNKNOWN);
        assertThat(connector(client).pay(new SupplierAccount(5, "AJet", 2, 42, "X", "EGP", 0, 1, 1, Map.of()), CALL)
                .status()).isEqualTo(TicketOutcome.Status.FAILED);
    }
}
