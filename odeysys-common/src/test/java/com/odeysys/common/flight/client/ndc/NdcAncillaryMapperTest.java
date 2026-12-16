package com.odeysys.common.flight.client.ndc;

import com.odeysys.common.flight.client.AncillaryConnector.Ancillaries;
import com.odeysys.common.flight.client.AncillaryConnector.AncillaryPassenger;
import com.odeysys.common.flight.client.AncillaryConnector.Bag;
import com.odeysys.common.flight.client.AncillaryConnector.Call;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.SupplierOfferState;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.service.ExchangeRateService;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class NdcAncillaryMapperTest {

    private static final JsonMapper JSON = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES).build();
    private static final String ANSWER = """
            {"isFareCheckRequired":true,"offerId":"OFF-A","responseId":"resp-A",
             "journeys":{"J1":{"origin":"CAI","destination":"RUH","segmentRefIds":["S1","S2"]},
                         "J2":{"origin":"RUH","destination":"CAI","segmentRefIds":["S3"]}},
             "flightSegments":{"S1":{"origin":"CAI","destination":"JED","operatingFlightNumber":"1"},
                               "S2":{"origin":"JED","destination":"RUH"},"S3":{"origin":"RUH","destination":"CAI"}},
             "passengersAncillariesAvailabilty":{"T1":{"passengerTypeCode":"ADT",
               "name":{"first":"JOHN","last":"DOE"},
               "segmentAncillariesAvailability":{"S1":["B20","VGML"],"S2":["B20"],"S3":["VGML"]},
               "journeyAncillariesAvailability":%s}},
             "segmentsAncillariesDetails":{
               "S1":[{"code":"B20","name":"Bag 20","description":"20 KG","availableCount":3,
                      "ancillaryCategory":"Baggage","price":{"amount":10.005,"currency":"SAR"}},
                     {"code":"VGML","name":"Veg","availableCount":9,"ancillaryCategory":"Meal",
                      "price":{"amount":5,"currency":"SAR"}},
                     {"code":"B99","ancillaryCategory":"Baggage","price":{"amount":1,"currency":"SAR"}}],
               "S2":[{"code":"B20","ancillaryCategory":"Baggage","price":{"amount":11,"currency":"SAR"}}],
               "S3":[{"code":"VGML","ancillaryCategory":"Meal","price":{"amount":6,"currency":"SAR"}}]},
             "journeysAncillariesDetails":%s}""";

    private static Ancillaries map(String availability, String details, TripType tripType) {
        return NdcAncillaryMapper.map(JSON.readValue(ANSWER.formatted(availability, details),
                NdcAncillaryApi.AncillaryResponse.class), tripType, 2);
    }

    @Test
    void baggagePerSegmentAndMealsFollowTheJourneysOfTheRoundTrip() {
        Ancillaries answer = map("null", "null", TripType.ROUND_TRIP);

        assertThat(answer.fareCheckRequired()).isTrue();
        AncillaryPassenger p = answer.passengers().getFirst();
        assertThat(p.passengerRefId()).isEqualTo("T1");
        // B99 is not available to the passenger.
        assertThat(p.onwardBags()).containsExactly(
                new Bag("S1", true, "CAI", "JED", "Bag 20", "B20", "20 KG", "20.01", 10.005, 3),
                new Bag("S2", true, "JED", "RUH", null, "B20", null, "22.00", 11, 0));
        assertThat(p.returnBags()).isEmpty();
        assertThat(p.onwardMeals()).singleElement().satisfies(meal -> {
            assertThat(meal.amount()).isEqualTo("10.00");
            assertThat(meal.journeyCode()).isEqualTo("CAI/RUH");
            assertThat(meal.flightNumber()).isEqualTo("1");
        });
        assertThat(p.returnMeals()).singleElement().satisfies(meal -> assertThat(meal.flightId()).isEqualTo("S3"));
    }

    @Test
    void baggagePerJourneyWinsAndMultiCityIsAllOnward() {
        String details = "{\"J2\":[{\"code\":\"B30\",\"ancillaryCategory\":\"Baggage\",\"price\":{\"amount\":7,"
                + "\"currency\":\"SAR\"}}]}";
        AncillaryPassenger p = map("{\"J2\":[\"B30\"]}", details, TripType.MULTI_CITY).passengers().getFirst();
        assertThat(p.onwardBags()).containsExactly(new Bag("J2", false, "RUH", "CAI", null, "B30", null, "14.00", 7,
                0));
        assertThat(p.onwardMeals()).hasSize(2);
        assertThat(p.returnMeals()).isEmpty();
    }

    @Test
    void theConnectorConvertsWithTheSupplierCurrency() {
        NdcIntegrationClient client = mock(NdcIntegrationClient.class);
        ExchangeRateService rates = mock(ExchangeRateService.class);
        when(rates.rate("SAR", "EGP", null)).thenReturn(Optional.of(new BigDecimal("13")));
        when(client.post(any(), eq("/api/v2/Ancillary/GetAncillary"), any(),
                eq(NdcAncillaryApi.AncillaryResponse.class), eq("corr"))).thenReturn(JSON.readValue(
                ANSWER.formatted("null", "null"), NdcAncillaryApi.AncillaryResponse.class));
        NdcAncillaryConnector connector = new NdcAncillaryConnector(new NdcSupplierCatalog(), client, rates, JSON);
        Call call = new Call(new SupplierOfferState("ndc", "FlyNas", "EGY", "s", "O", List.of()), "r", "o", List.of(),
                "EGP", "corr");

        Ancillaries value = connector.ancillaries(new SupplierAccount(5, "FlyNas", 2, 42, "c", "SAR", 0, 1, 1,
                Map.of("NDC_URL", "https://ndc.example")), call, TripType.ROUND_TRIP).value();
        assertThat(value.passengers().getFirst().onwardMeals().getFirst().amount()).isEqualTo("65.00");

        assertThat(connector.ancillaries(new SupplierAccount(5, "Nesma", 2, 42, "c", "SAR", 0, 1, 1, Map.of()), call,
                TripType.ONE_WAY).rejection()).isEqualTo("Ancillaries are not supported for the selected flight.");
    }
}
