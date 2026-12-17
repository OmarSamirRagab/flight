package com.odeysys.common.flight.client.ndc;

import com.odeysys.common.flight.PaxTestFlights;
import com.odeysys.common.flight.client.AncillaryConnector.Answer;
import com.odeysys.common.flight.client.FareCheckConnector.ExtraKey;
import com.odeysys.common.flight.client.FareCheckConnector.FareCheck;
import com.odeysys.common.flight.dto.ServiceQuote.BaggageMeta;
import com.odeysys.common.flight.dto.ServiceQuote.MealMeta;
import com.odeysys.common.flight.dto.ServiceQuote.SelectedSeat;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.ConfirmedOfferFlags;
import com.odeysys.common.flight.model.PaxType;
import com.odeysys.common.flight.model.SelectedExtras;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.service.ExchangeRateService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NdcFareCheckTest {

    private static final JsonMapper JSON = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES).build();
    private static final SupplierAccount ACCOUNT = new SupplierAccount(5, "FlyNas", 2, 42, "c", "SAR", 0, 1, 1,
            Map.of("NDC_URL", "https://ndc.example"));

    private final NdcIntegrationClient client = mock(NdcIntegrationClient.class);
    private final ExchangeRateService rates = mock(ExchangeRateService.class);
    private final NdcAncillaryConnector connector = new NdcAncillaryConnector(new NdcSupplierCatalog(), client, rates,
            JSON);
    private final ConfirmedFlight flight = PaxTestFlights.oneWay("FlyNas", ConfirmedOfferFlags.NONE)
            .withCurrentIdentity("OFF-S", "resp-S");

    private static SelectedExtras extras() {
        BaggageMeta journeyBag = bag("B30", false, "J1");
        MealMeta meal = new MealMeta("VGML", null, "5.00", null, 1, null, null, null, null, null, null, null, null,
                "CAI/JED", null, null, null, null, null, null, 1, "S1", 99, "sig");
        SelectedSeat seat = new SelectedSeat("c1", "1A", 10, "CAI", "JED", "S1", null, null, "sig", "Z", 99);
        return new SelectedExtras(List.of(
                new SelectedExtras.PassengerExtras("T1", PaxType.ADT, true, List.of(),
                        List.of(bag("B20", true, "S1"), journeyBag), List.of(meal), List.of(seat)),
                new SelectedExtras.PassengerExtras(null, PaxType.INF, false, List.of(), List.of(), List.of(),
                        List.of())));
    }

    private static BaggageMeta bag(String code, boolean perSegment, String flightId) {
        return new BaggageMeta(null, 0, null, "20.00", false, null, null, null, null, code, null, 2, null, null, null,
                null, 1, 0, "CAI", "JED", perSegment, flightId, 99, "sig");
    }

    private void answers(String json) {
        when(client.post(any(), eq("/api/v2/Ancillary/FareCheck"), any(), eq(NdcFareCheck.Response.class), eq("corr")))
                .thenReturn(JSON.readValue(json, NdcFareCheck.Response.class));
    }

    @Test
    void sendsTheSelectionAndTakesTheExtrasOutOfTheFare() {
        when(rates.rate("SAR", "EGP", null)).thenReturn(Optional.of(BigDecimal.TEN));
        answers("""
                {"responseId":"resp-F","journeys":{"J1":{"origin":"CAI","destination":"JED","segmentRefIds":["S1"]}},
                 "flightSegments":{"S1":{"origin":"CAI","destination":"JED","departureDateTime":"2027-01-10T08:00:00",
                   "arrivalDateTime":"2027-01-10T10:00:00","marketingCarrierCode":"XY","operatingCarrierCode":"XY"}},
                 "selectedOffer":{"offerId":"OFF-F","offerJourneys":["J1"],"passengerFareBreakdown":[],
                  "priceDetails":{"totalAmount":{"amount":107.5,"currency":"SAR"},
                   "totalAncillariesAmount":{"amount":5.5,"currency":"SAR"},
                   "totalSelectedSeatsAmount":{"amount":2,"currency":"SAR"}}},
                 "passengersSelectedAncillaries":{"T1":{
                   "segmentsSelectedAncillaries":{"S1":[{"ancillaryCode":"B20","price":{"amount":3,"currency":"SAR"}}]},
                   "journyesSelectedAncillaries":{"J1":[{"ancillaryCode":"B30","price":{"amount":2.5}}]}}},
                 "passengersSelectedSeats":{"T1":{"S1":{"cellCode":"1A","price":{"amount":2,"currency":"SAR"}}}}}""");

        FareCheck check = connector.fareCheck(ACCOUNT, flight, extras(), "EGP", "corr").value();

        assertThat(check.offerId()).isEqualTo("OFF-F");
        assertThat(check.responseId()).isEqualTo("resp-F");
        assertThat(check.offer().price().total()).isEqualByComparingTo("1000");
        assertThat(check.offer().price().supplierTotal()).isEqualByComparingTo("100");
        assertThat(check.offer().state()).isEqualTo(flight.offer().state());
        assertThat(check.extraPrices()).isEqualTo(Map.of(new ExtraKey("T1", "S1", "B20"), 3.0,
                new ExtraKey("T1", "J1", "B30"), 2.5, new ExtraKey("T1", "S1", "1A"), 2.0));

        ArgumentCaptor<Object> request = ArgumentCaptor.forClass(Object.class);
        verify(client).post(any(), any(), request.capture(), any(), any());
        assertThat(JSON.writeValueAsString(request.getValue())).isEqualTo("{\"supplier\":\"Svc\","
                + "\"credentialsSelector\":\"EGY\",\"responseId\":\"resp-S\",\"selectedOfferId\":\"OFF-S\","
                + "\"passengersSelectedAncillaries\":{\"T1\":{\"setSegmentsAncillaries\":{\"S1\":["
                + "{\"additionalServiceCategory\":\"Baggage\",\"ancillaryCode\":\"B20\",\"quantity\":\"1\"},"
                + "{\"additionalServiceCategory\":\"Meal\",\"ancillaryCode\":\"VGML\",\"quantity\":\"1\"}]},"
                + "\"setJourneysAncillaries\":{\"J1\":[{\"additionalServiceCategory\":\"Baggage\","
                + "\"ancillaryCode\":\"B30\",\"quantity\":\"1\"}]}}},\"passengersSelectedSeats\":{\"T1\":"
                + "{\"setSegmentsSeats\":{\"S1\":{\"cellCode\":\"1A\",\"cellId\":\"c1\"}}}}}");
    }

    @Test
    void anAnswerWithoutOfferIsAFailure() {
        answers("{\"responseId\":\"resp-F\"}");
        Answer<FareCheck> answer = connector.fareCheck(ACCOUNT, flight, extras(), "EGP", "corr");
        assertThat(answer.value()).isNull();
        assertThat(answer.failure()).isEqualTo("Fare-check answer without a usable offer");
    }
}
