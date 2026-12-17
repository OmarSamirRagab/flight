package com.odeysys.common.flight.client.ndc;

import com.odeysys.common.flight.dto.ServiceQuote.SelectedSeat;
import com.odeysys.common.flight.dto.ServiceQuote.BundleMeta;
import com.odeysys.common.flight.model.PaxType;
import com.odeysys.common.flight.model.SelectedExtras;
import com.odeysys.common.flight.client.HoldConnector;
import com.odeysys.common.flight.model.PassengerInput;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.SupplierOfferState;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.net.SocketTimeoutException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NdcHoldConnectorTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final SupplierOfferState STATE = new SupplierOfferState("ndc", "Svc", "EGY", "search-resp",
            "OFF-C", List.of("J1"));

    private static SupplierAccount account(String supplier) {
        return new SupplierAccount(5, supplier, 2, 42, "X", "EGP", 0, 1000, 2000,
                Map.of("NDC_URL", "https://ndc.example/", "X_API_KEY", "k", "CLIENT_ID", "c"), 2, 3000, 4000);
    }

    private static HoldConnector.HoldCall call() {
        PassengerInput adult = new PassengerInput(1, 1, 0, null, "John", "Doe", LocalDate.of(1990, 5, 1),
                "john@x.com", "+20", "100 123", new PassengerInput.Document(1, "A123", LocalDate.of(2030, 1, 1)), "EG");
        PassengerInput infant = new PassengerInput(2, 3, 5, 1, "Baby", "Doe", LocalDate.of(2026, 6, 1), null, null,
                null, null, "EG");
        return new HoldConnector.HoldCall(STATE, "resp-2", "OFF-2", List.of(adult, infant), null, true, "corr-1", SelectedExtras.NONE);
    }

    @Test
    void v2RequestHasTheLegacyShapeWithoutPassengers() {
        String json = JSON.writeValueAsString(NdcHoldConnector.v2Request(call()));
        assertThat(json).isEqualTo("{\"supplier\":\"Svc\",\"credentialsSelector\":\"EGY\",\"fareConfirmResponseId\":"
                + "\"resp-2\",\"selectedBundles\":[],\"selectedOfferId\":\"OFF-2\",\"bspCommissionType\":null,"
                + "\"correlationId\":null,\"passengersSelectedAncillaries\":{},\"passengersSelectedSeats\":{},"
                + "\"sendEmailNotification\":true}");
    }

    @Test
    void v1RequestCarriesPassengersContactsAndTheInfantsAdult() {
        NdcHoldApi.HoldV1Request request = NdcHoldConnector.v1Request(call());
        String json = JSON.writeValueAsString(request);
        assertThat(json).startsWith("{\"supplier\":\"Svc\",\"credentialsSelector\":\"EGY\",\"fareConfirmResponseId\":"
                + "\"resp-2\",\"passengersList\":{\"0\":{\"title\":\"MR\",\"name\":{\"first\":\"John\",\"middle\":\"\","
                + "\"last\":\"Doe\"},\"birthDate\":\"1990-05-01\",\"gender\":\"Male\",\"passengerTypeCode\":\"ADT\"");
        assertThat(json).contains("\"selectedBundles\":[],\"selectedOfferId\":\"OFF-2\",\"bspCommissionType\":null,"
                + "\"correlationId\":null}");
        assertThat(request.passengersList().get("1").parentPaxRefId()).isEqualTo("0");
        assertThat(request.passengersList().get("0").travelDocument().issuanceDate()).isNull();
        NdcPassengerApi.Contact contact = request.contactsList().get("0");
        assertThat(contact.phone().countryDialingCode()).isEqualTo("+20");
        assertThat(contact.phone().phoneNumber()).isEqualTo("100123");
        assertThat(contact.address()).isEqualTo(NdcPassengerConnector.PLACEHOLDER_ADDRESS);
    }

    @Test
    void v2SuppliersUseTheV2PathAndTheCredentialTimeouts() {
        NdcIntegrationClient client = mock(NdcIntegrationClient.class);
        when(client.post(any(), eq(NdcHoldConnector.HOLD_V2_PATH), any(), eq(NdcHoldApi.HoldResponse.class), eq("corr-1")))
                .thenReturn(new NdcHoldApi.HoldResponse("ABC123", "GDS9", "tok"));
        NdcHoldConnector connector = new NdcHoldConnector(new NdcSupplierCatalog(), client, JSON);
        HoldConnector.HoldResult result = connector.hold(account("AJet"), call());
        assertThat(result).isEqualTo(HoldConnector.HoldResult.answered("ABC123", "GDS9", "tok"));
        verify(client).post(eq(new NdcIntegrationClient.Endpoint("https://ndc.example/", "k", "c", 1000, 2000)),
                eq(NdcHoldConnector.HOLD_V2_PATH), any(), eq(NdcHoldApi.HoldResponse.class), eq("corr-1"));
    }

    @Test
    void responseReadsTheLegacyPropertyNames() {
        NdcHoldApi.HoldResponse response = JSON.readValue("{\"PNR\":\"A1\",\"gdsPNR\":\"G1\",\"bookingToken\":\"t\","
                + "\"tickets\":{}}", NdcHoldApi.HoldResponse.class);
        assertThat(response).isEqualTo(new NdcHoldApi.HoldResponse("A1", "G1", "t"));
    }

    @Test
    void errorsAreClassified() {
        NdcIntegrationClient client = mock(NdcIntegrationClient.class);
        NdcHoldConnector connector = new NdcHoldConnector(new NdcSupplierCatalog(), client, JSON);
        when(client.post(any(), any(), any(), any(), any())).thenThrow(new NdcIntegrationClient.NdcCallException(400,
                "{\"errorCode\":\"NDC-INT-UNC-Z9999\",\"errorMessage\":\"x\",\"context\":[{\"name\":\"n\",\"value\":\"Sold out\"}]}",
                "NDC 400", null));
        assertThat(connector.hold(account("AJet"), call())).isEqualTo(
                HoldConnector.HoldResult.of(HoldConnector.Kind.REJECTED, "NDC-INT-UNC-Z9999", "Sold out"));

        NdcIntegrationClient timeoutClient = mock(NdcIntegrationClient.class);
        when(timeoutClient.post(any(), any(), any(), any(), any())).thenThrow(new NdcIntegrationClient.NdcCallException(
                0, null, "unreachable", new RuntimeException(new SocketTimeoutException("Read timed out"))));
        assertThat(new NdcHoldConnector(new NdcSupplierCatalog(), timeoutClient, JSON).hold(account("AJet"), call())
                .kind()).isEqualTo(HoldConnector.Kind.UNCERTAIN);

        NdcIntegrationClient refused = mock(NdcIntegrationClient.class);
        when(refused.post(any(), any(), any(), any(), any())).thenThrow(new NdcIntegrationClient.NdcCallException(
                0, null, "Connection refused", new java.net.ConnectException("refused")));
        assertThat(new NdcHoldConnector(new NdcSupplierCatalog(), refused, JSON).hold(account("AJet"), call())
                .kind()).isEqualTo(HoldConnector.Kind.FAILED);
    }

    @Test
    void theExtrasGoWithTheRequestAndV1CarriesBundlesOnly() {
        SelectedExtras extras = new SelectedExtras(List.of(new SelectedExtras.PassengerExtras("T1", PaxType.ADT, true,
                List.of(new BundleMeta(50, 0, 0, 0, 0, 0, 0, 0, 0, "PLUS", "Plus", "CAI", "JED", List.of(), "J1", 99,
                        "s")), List.of(), List.of(), List.of(new SelectedSeat("c1", "1A", 10, "CAI", "JED", "S1",
                null, null, "s", "Z", 99)))));
        HoldConnector.HoldCall call = new HoldConnector.HoldCall(STATE, "resp-2", "OFF-2", List.of(), null, true,
                "corr-1", extras);
        assertThat(JSON.writeValueAsString(NdcHoldConnector.v2Request(call))).contains(
                "\"selectedBundles\":[{\"journeyKey\":\"J1\",\"selectedBundleCode\":\"PLUS\"}]",
                "\"passengersSelectedAncillaries\":{\"T1\":{\"setSegmentsAncillaries\":{},\"setJourneysAncillaries\":{}}}",
                "\"passengersSelectedSeats\":{\"T1\":{\"setSegmentsSeats\":{\"S1\":{\"cellCode\":\"1A\",\"cellId\":\"c1\"}}}}");
        assertThat(JSON.writeValueAsString(NdcHoldConnector.v1Request(call))).contains(
                "\"selectedBundles\":[{\"journeyKey\":\"J1\",\"selectedBundleCode\":\"PLUS\"}]");
        assertThat(NdcHoldConnector.canCarry("FlyNas", extras)).isTrue();
        assertThat(NdcHoldConnector.canCarry("Nesma", extras)).isFalse();
    }
}
