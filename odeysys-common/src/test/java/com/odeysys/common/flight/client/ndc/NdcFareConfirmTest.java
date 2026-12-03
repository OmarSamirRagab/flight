package com.odeysys.common.flight.client.ndc;

import com.odeysys.common.flight.client.FareConfirmConnector;
import com.odeysys.common.flight.client.ShoppingConnector;
import com.odeysys.common.flight.model.ConfirmedOfferFlags;
import com.odeysys.common.flight.model.FlightSearchQuery;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.SupplierOfferState;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.service.ExchangeRateService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class NdcFareConfirmTest {

    private static final String V2_RESPONSE = """
            {
              "responseId": "fc-resp",
              "supplier": "FlyNas",
              "journeys": {"J1": {"origin": "CAI", "destination": "RUH", "numberOfStops": 0, "segmentRefIds": ["S1"]}},
              "flightSegments": {
                "S1": {"origin": "CAI", "destination": "RUH", "departureDateTime": "2027-01-10T08:00:00",
                       "arrivalDateTime": "2027-01-10T11:00:00", "flightTime": 180, "operatingCarrierCode": "XY",
                       "operatingFlightNumber": "500", "marketingCarrierCode": "XY", "marketingFlightNumber": "500"}
              },
              "priceClasses": {"P1": {"priceClassName": "LIGHT", "fareDescription": "PublicFare"}},
              "baggageDetails": {"B1": {"carryOnBaggage": "7KG", "checkInBaggage": "20KG"}},
              "selectedOffer": {
                "offerId": "OFF-NEW",
                "offerJourneys": ["J1"],
                "priceDetails": {"totalAmount": {"amount": 210, "currency": "USD"},
                                 "totalTaxAmount": {"amount": 10, "currency": "USD"},
                                 "totalBaseAmount": {"amount": 200, "currency": "USD"}},
                "passengerFareBreakdown": [{"passengerTypeCode": "ADT",
                   "paxBaseAmount": {"amount": 200, "currency": "USD"},
                   "paxTotalTaxAmount": {"amount": 10, "currency": "USD"},
                   "segmentDetails": [{"segmentRefId": "S1", "priceClassRefId": "P1", "baggageDetailsRefId": "B1",
                                       "cabinCode": "Y", "rbd": "K"}]}],
                "haveBundles": true, "canBeHeld": true, "dealCodeApplied": true, "appliedDealCode": "DC1",
                "promoted": true, "appliedPromotionCode": "PR1", "ancillaryRequired": true,
                "offerHasAncillary": true, "baggageRequired": true, "mealRequired": true,
                "seatMapRequired": true, "offerHasSeat": true
              }
            }""";

    private static final FlightSearchQuery QUERY = new FlightSearchQuery(TripType.ONE_WAY, List.of(
            new FlightSearchQuery.Leg("CAI", "RUH", LocalDate.of(2027, 1, 10), "1", List.of())), 1, 0, 0);
    private static final SupplierOfferState SEARCHED = new SupplierOfferState("ndc", "FlyNas", "EGY", "search-resp",
            "OFF-OLD", List.of("J1"));

    private final JsonMapper jsonMapper = JsonMapper.builder()
            .disable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY).build();
    private NdcIntegrationClient client;
    private NdcShoppingConnector connector;

    @BeforeEach
    void setUp() {
        client = mock(NdcIntegrationClient.class);
        ExchangeRateService rates = mock(ExchangeRateService.class);
        when(rates.rate(eq("USD"), eq("EGP"), any())).thenReturn(Optional.of(new BigDecimal("50")));
        connector = new NdcShoppingConnector(new NdcSupplierCatalog(), client, rates, jsonMapper);
    }

    private static SupplierAccount account(String supplierName) {
        return new SupplierAccount(7, supplierName, 0, 42, "cred", "USD", 0, 1000, 2000,
                Map.of("NDC_URL", "https://ndc.example", "X_API_KEY", "key", "CLIENT_ID", "client"), 1, 3000, 4000);
    }

    @Test
    void v1RequestIsTheLegacyJsonWithNulls() {
        Object request = NdcShoppingConnector.fareConfirmRequest(false, "Indigo", "EGY",
                new SupplierOfferState("ndc", "Indigo", "EGY", null, "O1", List.of()));
        assertThat(jsonMapper.writeValueAsString(request)).isEqualTo(
                "{\"supplier\":\"Indigo\",\"credentialsSelector\":\"EGY\",\"searchResponseId\":null,"
                        + "\"selectedOfferId\":\"O1\"}");
    }

    @Test
    void v2RequestRepeatsTheSearchResponseId() {
        Object request = NdcShoppingConnector.fareConfirmRequest(true, "FlyNas", "EGY", SEARCHED);
        assertThat(jsonMapper.writeValueAsString(request)).isEqualTo(
                "{\"supplier\":\"FlyNas\",\"credentialsSelector\":\"EGY\",\"searchResponseId\":\"search-resp\","
                        + "\"responseId\":\"search-resp\",\"selectedOfferId\":\"OFF-OLD\"}");
    }

    @Test
    void everyV2SupplierIsAnNdcSupplier() {
        NdcSupplierCatalog catalog = new NdcSupplierCatalog();
        assertThat(NdcShoppingConnector.V2_SUPPLIERS).allSatisfy(name -> assertThat(catalog.find(name)).isPresent());
        assertThat(NdcShoppingConnector.V2_SUPPLIERS).contains("FlyNas", "AirSMCairo", "IndiaAirLine")
                .doesNotContain("IndgoNDC", "NDCGal", "EmiratesNdc", "AmdNDC");
    }

    @Test
    void v2SupplierCallsV2AndKeepsFlagsAndSearchResponseId() {
        when(client.post(any(), eq("/api/V2/FlightSearch/FareConfirm"), any(),
                eq(NdcSearchApi.FareConfirmResponse.class), anyString()))
                .thenReturn(jsonMapper.readValue(V2_RESPONSE, NdcSearchApi.FareConfirmResponse.class));

        FareConfirmConnector.Confirmation result = connector.fareConfirm(account("FlyNas"), QUERY, SEARCHED,
                new ShoppingConnector.Context("EGP", "corr"));

        assertThat(result.error()).isNull();
        assertThat(result.fareConfirmResponseId()).isEqualTo("fc-resp");
        assertThat(result.confirmedOfferId()).isEqualTo("OFF-NEW");
        assertThat(result.offer().state().responseId()).isEqualTo("search-resp");
        assertThat(result.offer().state().offerId()).isEqualTo("OFF-NEW");
        assertThat(result.offer().price().total()).isEqualByComparingTo("10500");
        assertThat(result.offer().pricing()).isNull();
        assertThat(result.flags()).isEqualTo(new ConfirmedOfferFlags(true, true, true, "DC1", true, "PR1", true, true,
                true, true, true, true));
    }

    @Test
    void usesTheFareConfirmTimeoutsOfTheCredential() {
        ArgumentCaptor<NdcIntegrationClient.Endpoint> endpoint =
                ArgumentCaptor.forClass(NdcIntegrationClient.Endpoint.class);
        when(client.post(endpoint.capture(), anyString(), any(), eq(NdcSearchApi.FareConfirmResponse.class),
                anyString())).thenReturn(jsonMapper.readValue(V2_RESPONSE, NdcSearchApi.FareConfirmResponse.class));

        connector.fareConfirm(account("FlyNas"), QUERY, SEARCHED, new ShoppingConnector.Context("EGP", "corr"));

        assertThat(endpoint.getValue().connectTimeoutMs()).isEqualTo(3000);
        assertThat(endpoint.getValue().readTimeoutMs()).isEqualTo(4000);
    }

    @Test
    void v1SupplierCallsV1AndHasNoFlags() {
        when(client.post(any(), eq("/api/FlightSearch/FareConfirm"), any(),
                eq(NdcSearchApi.FareConfirmResponse.class), anyString()))
                .thenReturn(jsonMapper.readValue(V2_RESPONSE, NdcSearchApi.FareConfirmResponse.class));

        FareConfirmConnector.Confirmation result = connector.fareConfirm(account("IndgoNDC"), QUERY,
                new SupplierOfferState("ndc", "Indigo", "EGY", "search-resp", "OFF-OLD", List.of("J1")),
                new ShoppingConnector.Context("EGP", "corr"));

        assertThat(result.error()).isNull();
        assertThat(result.flags()).isEqualTo(ConfirmedOfferFlags.NONE);
    }

    @Test
    void supplierErrorAndEmptyAnswerFail() {
        when(client.post(any(), anyString(), any(), eq(NdcSearchApi.FareConfirmResponse.class), anyString()))
                .thenThrow(new NdcIntegrationClient.NdcCallException(409,
                        "{\"errorCode\":\"E1\",\"errorMessage\":\"Offer expired\"}", "409", null));
        assertThat(connector.fareConfirm(account("FlyNas"), QUERY, SEARCHED,
                new ShoppingConnector.Context("EGP", "corr")).error()).isEqualTo("NDC 409 E1: Offer expired");

        when(client.post(any(), anyString(), any(), eq(NdcSearchApi.FareConfirmResponse.class), anyString()))
                .thenReturn(new NdcSearchApi.FareConfirmResponse("fc", "FlyNas", null, null, null, null, null));
        FareConfirmConnector.Confirmation empty = connector.fareConfirm(account("FlyNas"), QUERY, SEARCHED,
                new ShoppingConnector.Context("EGP", "corr"));
        assertThat(empty.error()).isNotNull();
        assertThat(empty.offer()).isNull();
    }
}
