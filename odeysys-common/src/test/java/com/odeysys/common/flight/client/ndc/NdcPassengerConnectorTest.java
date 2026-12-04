package com.odeysys.common.flight.client.ndc;

import com.odeysys.common.flight.client.PassengerConnector.AddPaxResult;
import com.odeysys.common.flight.model.PassengerInput;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.SupplierOfferState;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NdcPassengerConnectorTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final SupplierAccount ACCOUNT = new SupplierAccount(5, "AJet", 2, 42, "AJ", "EGP", 0, 1000, 2000,
            Map.of("NDC_URL", "https://ndc.example/", "X_API_KEY", "k", "CLIENT_ID", "c"), 2, 3000, 4000);
    private static final SupplierOfferState STATE = new SupplierOfferState("ndc", "AJet", "EGY", "search-resp",
            "OFF-C", List.of("J1"));

    private static List<PassengerInput> passengers() {
        PassengerInput adult = new PassengerInput(1, 1, 0, null, "John", "Doe", LocalDate.of(1990, 5, 1),
                "john@x.com", "20", "1001234567",
                new PassengerInput.Document(1, "A123", LocalDate.of(2030, 1, 1)), "EG");
        PassengerInput infant = new PassengerInput(2, 3, 5, 1, "Baby", "Doe", LocalDate.of(2026, 6, 1), null, null,
                null, new PassengerInput.Document(null, null, null), "EG");
        return List.of(adult, infant);
    }

    @Test
    void requestHasTheLegacyShape() {
        NdcPassengerApi.PaxRequest request = NdcPassengerConnector.request("AJet", "EGY", "fc-resp", "OFF-C",
                passengers());
        String json = JSON.writeValueAsString(request);

        assertThat(json).startsWith("{\"supplier\":\"AJet\",\"credentialsSelector\":\"EGY\",\"responseId\":\"fc-resp\","
                + "\"selectedOfferId\":\"OFF-C\",\"passengersList\":{\"0\":{\"title\":\"MR\",\"name\":{\"first\":\"John\","
                + "\"middle\":\"\",\"last\":\"Doe\"},\"birthDate\":\"1990-05-01\",\"gender\":\"Male\","
                + "\"passengerTypeCode\":\"ADT\",\"contactRefId\":\"0\",\"travelDocument\":{\"name\":{\"first\":\"John\","
                + "\"middle\":\"\",\"last\":\"Doe\"},\"nationality\":\"EG\",\"expirationDate\":\"2030-01-01\","
                + "\"issuanceDate\":\"1990-05-02\",\"documentNumber\":\"A123\",\"documentType\":\"Passport\","
                + "\"gender\":\"Male\",\"birthCountry\":\"EG\",\"birthDate\":\"1990-05-01\",\"issuanceCountryCode\":\"EG\"},"
                + "\"parentPaxRefId\":null,\"nationality\":\"EG\",\"residentCountry\":\"EG\",\"bspCommissionType\":null,"
                + "\"age\":null}");
        // The infant points at its adult by reference; untitled-gender, no document values.
        NdcPassengerApi.BookPassenger infant = request.passengersList().get("1");
        assertThat(infant.title()).isEqualTo("INFANT");
        assertThat(infant.gender()).isEqualTo("None");
        assertThat(infant.passengerTypeCode()).isEqualTo("INF");
        assertThat(infant.parentPaxRefId()).isEqualTo("0");
        assertThat(infant.travelDocument().documentType()).isNull();
        assertThat(infant.travelDocument().expirationDate()).isNull();
        assertThat(json).contains("\"contactsList\":{\"0\":{\"email\":\"john@x.com\",\"phone\":{\"type\":\"Personal\","
                + "\"countryDialingCode\":\"20\",\"phoneNumber\":\"1001234567\"},\"address\":{\"line1\":\"FZ HQ\","
                + "\"line2\":\"FZ HQ\",\"city\":\"DUBAI\",\"countryCode\":\"AE\"}},\"1\":{\"email\":null,\"phone\":"
                + "{\"type\":\"Personal\",\"countryDialingCode\":\"null\",\"phoneNumber\":null}");
    }

    @Test
    void parentNotMatchingTheLegacyReferenceKeepsTheNameText() {
        // Legacy compared the raw "first last-email" with the trimmed one: an untrimmed adult name does not match.
        PassengerInput adult = new PassengerInput(1, 1, 0, null, "John ", "Doe", null, "j@x", "20", "1", null, "EG");
        PassengerInput infant = new PassengerInput(2, 3, 5, 1, "Baby", "Doe", null, "j@x", "20", "1", null, "EG");
        NdcPassengerApi.PaxRequest request = NdcPassengerConnector.request("AJet", "EGY", "r", "o",
                List.of(adult, infant));
        assertThat(request.passengersList().get("1").parentPaxRefId()).isEqualTo("John  Doe-j@x");
    }

    @Test
    void callsTheV2PathAndMapsAnswersAndErrors() {
        NdcIntegrationClient client = mock(NdcIntegrationClient.class);
        NdcPassengerConnector connector = new NdcPassengerConnector(new NdcSupplierCatalog(), client, JSON);
        when(client.post(any(), eq("/api/v2/Passenger/AddPassengerDetails"), any(),
                eq(NdcPassengerApi.PaxResponse.class), eq("corr")))
                .thenReturn(new NdcPassengerApi.PaxResponse("OFF-P", "resp-P"));

        AddPaxResult ok = connector.addPassengers(ACCOUNT, STATE, "fc-resp", "OFF-C", passengers(), "corr");
        assertThat(ok).isEqualTo(new AddPaxResult("OFF-P", "resp-P", null, null));
        ArgumentCaptor<NdcIntegrationClient.Endpoint> endpoint = ArgumentCaptor.forClass(NdcIntegrationClient.Endpoint.class);
        verify(client).post(endpoint.capture(), any(), any(), any(), any());
        assertThat(endpoint.getValue().readTimeoutMs()).isEqualTo(4000);

        org.mockito.Mockito.doThrow(new NdcIntegrationClient.NdcCallException(400,
                "{\"errorCode\":\"E1\",\"errorMessage\":\"Invalid passenger\",\"context\":[{\"name\":\"n\",\"value\":"
                        + "\"name too long\"}]}", "x", null)).when(client).post(any(), any(), any(), any(), any());
        assertThat(connector.addPassengers(ACCOUNT, STATE, "r", "o", passengers(), "corr").rejection())
                .isEqualTo("Invalid passenger\nname too long");

        org.mockito.Mockito.doThrow(new NdcIntegrationClient.NdcCallException(0, null, "timeout", null)).when(client).post(any(), any(), any(), any(), any());
        AddPaxResult failed = connector.addPassengers(ACCOUNT, STATE, "r", "o", passengers(), "corr");
        assertThat(failed.rejection()).isNull();
        assertThat(failed.failure()).isEqualTo("timeout");
    }

    @Test
    void onlyV2FlowSuppliersAddPassengers() {
        NdcPassengerConnector connector = new NdcPassengerConnector(new NdcSupplierCatalog(),
                mock(NdcIntegrationClient.class), JSON);
        assertThat(connector.supportsAddPax(ACCOUNT)).isTrue();
        assertThat(connector.supportsAddPax(new SupplierAccount(5, "Nesma", 2, 42, "N", "EGP", 0, 1, 1, Map.of())))
                .isFalse();
    }
}
