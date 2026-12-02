package com.odeysys.common.flight.connector.ndc;

import com.odeysys.common.flight.connector.ShoppingConnector;
import com.odeysys.common.flight.currency.ExchangeRateService;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.FlightSearchQuery;
import com.odeysys.common.flight.model.PaxType;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.ndc.NdcSupplierCatalog;
import com.odeysys.common.flight.supplier.SupplierAccount;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class NdcShoppingConnectorTest {

    /** Round trip CAI-DXB-CAI; the onward journey connects in JED on a codeshare. */
    private static final String RESPONSE = """
            {
              "responseId": "resp-1",
              "supplier": "EgyptAir",
              "journeys": {
                "J1": {"origin": "CAI", "destination": "DXB", "numberOfStops": 1, "segmentRefIds": ["S1", "S2"]},
                "J2": {"origin": "DXB", "destination": "CAI", "numberOfStops": 0, "segmentRefIds": ["S3"]}
              },
              "flightSegments": {
                "S1": {"origin": "CAI", "destination": "JED", "departureDateTime": "2027-01-10T08:00:00+02:00",
                       "arrivalDateTime": "2027-01-10T10:00:00", "flightTime": 120, "operatingCarrierCode": "MS",
                       "operatingFlightNumber": "641", "marketingCarrierCode": "MS", "marketingFlightNumber": "641",
                       "equipment": "320"},
                "S2": {"origin": "JED", "destination": "DXB", "departureDateTime": "2027-01-10T12:00:00",
                       "arrivalDateTime": "2027-01-10T15:00:00", "flightTime": 120, "operatingCarrierCode": "SV",
                       "operatingFlightNumber": "550", "marketingCarrierCode": "MS", "marketingFlightNumber": "9001"},
                "S3": {"origin": "DXB", "destination": "CAI", "departureDateTime": "2027-01-20T18:30:00",
                       "arrivalDateTime": "2027-01-20T20:30:00", "flightTime": 240, "operatingCarrierCode": "MS",
                       "operatingFlightNumber": "910", "marketingCarrierCode": "MS", "marketingFlightNumber": "910"}
              },
              "priceClasses": {
                "P1": {"priceClassName": "ECONOMY SAVER", "fareDescription": "PublicFare",
                       "rulesAndPenalties": ["Change allowed"]},
                "P2": {"priceClassName": "ECONOMY FLEX", "fareDescription": "NegoFare", "rulesAndPenalties": []}
              },
              "baggageDetails": {
                "B1": {"carryOnBaggage": "7KG", "checkInBaggage": "2PC"},
                "B2": {"carryOnBaggage": "", "checkInBaggage": "10KG"}
              },
              "offers": [{
                "offerId": "OFF-1",
                "offerJourneys": ["J1", "J2"],
                "Refundability": "FullyRefundable",
                "priceDetails": {"totalAmount": {"amount": 1500.5, "currency": "USD"},
                                 "totalTaxAmount": {"amount": 300.5, "currency": "USD"},
                                 "totalBaseAmount": {"amount": 1200, "currency": "USD"}},
                "passengerFareBreakdown": [
                  {"passengerTypeCode": "ADT", "paxBaseAmount": {"amount": 500, "currency": "USD"},
                   "paxTotalTaxAmount": {"amount": 120, "currency": "USD"},
                   "taxesAndFees": [{"code": "CancelFee%", "amount": {"amount": 100, "currency": "USD"}},
                                    {"code": "ChangeFee", "amount": {"amount": 50, "currency": "USD"}}],
                   "segmentDetails": [
                     {"segmentRefId": "S1", "priceClassRefId": "P1", "baggageDetailsRefId": "B1", "cabinCode": "Y", "rbd": "K"},
                     {"segmentRefId": "S2", "priceClassRefId": "P2", "baggageDetailsRefId": "B1", "cabinCode": "W", "rbd": "L"},
                     {"segmentRefId": "S3", "baggageDetailsRefId": "B1", "cabinCode": "C", "rbd": "J"}]},
                  {"passengerTypeCode": "CHD", "paxBaseAmount": {"amount": 200, "currency": "USD"},
                   "paxTotalTaxAmount": {"amount": 60.5, "currency": "USD"},
                   "segmentDetails": [
                     {"segmentRefId": "S1", "baggageDetailsRefId": "B2"},
                     {"segmentRefId": "S2", "baggageDetailsRefId": "B2"},
                     {"segmentRefId": "S3", "baggageDetailsRefId": "B2"}]}
                ]
              }]
            }""";

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private NdcIntegrationClient client;
    private ExchangeRateService rates;
    private NdcShoppingConnector connector;

    @BeforeEach
    void setUp() {
        client = mock(NdcIntegrationClient.class);
        rates = mock(ExchangeRateService.class);
        connector = new NdcShoppingConnector(new NdcSupplierCatalog(), client, rates, jsonMapper);
        when(client.post(any(), eq("/api/FlightSearch/Search"), any(), eq(NdcSearchApi.SearchResponse.class), any()))
                .thenReturn(jsonMapper.readValue(RESPONSE, NdcSearchApi.SearchResponse.class));
        when(rates.rate("USD", "EGP", null)).thenReturn(Optional.of(new BigDecimal("50")));
    }

    private static SupplierAccount account(String supplierName, Map<String, String> extra) {
        Map<String, String> credentials = new java.util.HashMap<>(Map.of("NDC_URL", "https://ndc.example/",
                "X_API_KEY", "key", "CLIENT_ID", "client", "display_name", "Refundable fare"));
        credentials.putAll(extra);
        return new SupplierAccount(7, supplierName, 0, 42, "cred", "USD", 0, 1000, 2000, credentials);
    }

    private static FlightSearchQuery roundTrip() {
        return new FlightSearchQuery(TripType.ROUND_TRIP, List.of(
                new FlightSearchQuery.Leg("CAI", "DXB", LocalDate.of(2027, 1, 10), "1", List.of()),
                new FlightSearchQuery.Leg("DXB", "CAI", LocalDate.of(2027, 1, 20), "1", List.of())), 2, 1, 0);
    }

    @Test
    void sendsLegacySearchRequest() {
        ShoppingConnector.Result result = connector.search(account("EgyptAirEgy", Map.of()), roundTrip(),
                new ShoppingConnector.Context("EGP", "corr-1"));

        assertThat(result.error()).isNull();
        ArgumentCaptor<NdcSearchApi.SearchRequest> request = ArgumentCaptor.forClass(NdcSearchApi.SearchRequest.class);
        ArgumentCaptor<NdcIntegrationClient.Endpoint> endpoint = ArgumentCaptor.forClass(NdcIntegrationClient.Endpoint.class);
        org.mockito.Mockito.verify(client).post(endpoint.capture(), anyString(), request.capture(), any(), eq("corr-1"));
        assertThat(request.getValue().supplier()).isEqualTo("EgyptAir");
        assertThat(request.getValue().credentialsSelector()).isEqualTo("EGY");
        assertThat(request.getValue().searchCriteria()).containsExactly(
                new NdcSearchApi.Criterion("CAI", "DXB", "2027-01-10"),
                new NdcSearchApi.Criterion("DXB", "CAI", "2027-01-20"));
        assertThat(request.getValue().passengers()).containsExactly(
                new NdcSearchApi.Passenger("ADT", 2), new NdcSearchApi.Passenger("CHD", 1));
        assertThat(request.getValue().promoCodes()).isNull();
        assertThat(request.getValue().applyUpselling()).isFalse();
        assertThat(endpoint.getValue().baseUrl()).isEqualTo("https://ndc.example/");
        assertThat(endpoint.getValue().connectTimeoutMs()).isEqualTo(1000);
        assertThat(endpoint.getValue().toString()).doesNotContain("key");

        String json = jsonMapper.writeValueAsString(request.getValue());
        assertThat(json).contains("\"debug\":false", "\"isDebug\":false", "\"promoCodes\":null", "\"dealCode\":null");
    }

    @Test
    void galileoTakesMarketFromPccNameAndOthersFromCatalog() {
        connector.search(account("NDCGal", Map.of("PCC_NAME", "UAE", "PROMO_CODE", "PROMO1")), roundTrip(),
                new ShoppingConnector.Context("EGP", null));
        ArgumentCaptor<NdcSearchApi.SearchRequest> request = ArgumentCaptor.forClass(NdcSearchApi.SearchRequest.class);
        org.mockito.Mockito.verify(client).post(any(), anyString(), request.capture(), any(), isNull());
        assertThat(request.getValue().supplier()).isEqualTo("Galileo");
        assertThat(request.getValue().credentialsSelector()).isEqualTo("UAE");
        assertThat(request.getValue().promoCodes()).containsExactly(new NdcSearchApi.Code("PROMO1"));
    }

    @Test
    void mapsOfferLikeLegacy() {
        ShoppingConnector.Result result = connector.search(account("EgyptAirEgy", Map.of()), roundTrip(),
                new ShoppingConnector.Context("EGP", "c"));

        assertThat(result.offers()).hasSize(1);
        FlightOffer offer = result.offers().getFirst();
        assertThat(offer.price().total()).isEqualByComparingTo("75025");
        assertThat(offer.price().base()).isEqualByComparingTo("60000");
        assertThat(offer.price().taxes()).isEqualByComparingTo("15025");
        assertThat(offer.price().supplierTotal()).isEqualByComparingTo("1500.5");
        assertThat(offer.paxFares()).hasSize(2);
        assertThat(offer.paxFares().get(0).type()).isEqualTo(PaxType.ADT);
        assertThat(offer.paxFares().get(0).base()).isEqualByComparingTo("50000"); // 500 x 2 pax x 50
        assertThat(offer.paxFares().get(1).taxes()).isEqualByComparingTo("3025"); // 60.5 x 1 x 50

        // Fees stay in the supplier currency; a 100 % cancel fee is a percentage.
        assertThat(offer.cancelFee().percent()).isTrue();
        assertThat(offer.cancelFee().amount()).isEqualByComparingTo("100");
        assertThat(offer.changeFee().percent()).isFalse();
        assertThat(offer.changeFee().currency()).isEqualTo("USD");

        FlightOffer.Journey onward = offer.journeys().get(0);
        assertThat(onward.segments()).hasSize(2);
        assertThat(onward.segments().getFirst().departure()).isEqualTo(LocalDateTime.of(2027, 1, 10, 8, 0));
        assertThat(onward.platingCarrier()).isEqualTo("SV"); // operating carrier of the last segment
        assertThat(onward.cabinClass()).isEqualTo("Premium Economy"); // cabin code of the last segment
        assertThat(onward.fare().priceClassName()).isEqualTo("ECONOMY FLEX");
        assertThat(onward.fare().fareType()).isEqualTo("Nego Fare"); // highest of Public and Nego
        assertThat(onward.fare().baggageOf(PaxType.ADT).checkIn()).isEqualTo("2PC");
        assertThat(onward.fare().baggageOf(PaxType.CHD).checkIn()).isEqualTo("10KG");
        assertThat(onward.fare().rulesAndPenalties()).containsExactly(
                " ############### rules and penalties for segment CAI -> JED ###############",
                "Change allowed",
                "--------------------------------------------------------------------------",
                " ############### rules and penalties for segment JED -> DXB ###############");
        assertThat(onward.segments().get(1).fare().serviceClass()).isEqualTo("ECONOMY FLEX");

        FlightOffer.Journey back = offer.journeys().get(1);
        assertThat(back.fare().fareType()).isNull(); // no price class on the return segment
        assertThat(back.segments().getFirst().fare().serviceClass()).isEqualTo("C"); // cabin code instead
        assertThat(back.cabinClass()).isEqualTo("Business");

        assertThat(offer.multiCarrier()).isTrue(); // MS 9001 operated by SV
        assertThat(offer.lcc()).isTrue();
        assertThat(offer.refundableInfo()).isEqualTo("Refundable fare");
        assertThat(offer.state().offerId()).isEqualTo("OFF-1");
        assertThat(offer.state().responseId()).isEqualTo("resp-1");
        assertThat(offer.state().journeyIds()).containsExactly("J1", "J2");
    }

    @Test
    void oneWayKeepsFirstJourneyOnly() {
        FlightSearchQuery oneWay = new FlightSearchQuery(TripType.ONE_WAY, List.of(
                new FlightSearchQuery.Leg("CAI", "DXB", LocalDate.of(2027, 1, 10), "1", List.of())), 1, 0, 0);
        FlightOffer offer = connector.search(account("EgyptAirEgy", Map.of()), oneWay,
                new ShoppingConnector.Context("EGP", "c")).offers().getFirst();
        assertThat(offer.journeys()).hasSize(1);
        assertThat(offer.paxFares()).extracting(FlightOffer.PaxFare::type).containsExactly(PaxType.ADT);
    }

    @Test
    void offerWithoutExchangeRateIsDropped() {
        when(rates.rate("USD", "EGP", null)).thenReturn(Optional.empty());
        assertThat(connector.search(account("EgyptAirEgy", Map.of()), roundTrip(),
                new ShoppingConnector.Context("EGP", "c")).offers()).isEmpty();
    }

    @Test
    void perCredentialRateForFlyadeal() {
        when(rates.rate("USD", "EGP", 42)).thenReturn(Optional.of(BigDecimal.ONE));
        assertThat(connector.search(account("FlyAdealNDC", Map.of()), roundTrip(),
                new ShoppingConnector.Context("EGP", "c")).offers()).hasSize(1);
    }

    @Test
    void upsellSendsSelectedOfferAndMapsUpsellOffers() {
        when(client.post(any(), eq("/api/FlightSearch/UpSelling"), any(), eq(NdcSearchApi.UpsellResponse.class), any()))
                .thenReturn(jsonMapper.readValue(RESPONSE.replace("\"offers\"", "\"upsellOffers\""),
                        NdcSearchApi.UpsellResponse.class));
        SupplierAccount ajet = account("AJet", Map.of());
        assertThat(connector.supportsUpsell(ajet)).isTrue();
        assertThat(connector.supportsUpsell(account("EgyptAirEgy", Map.of()))).isFalse();

        ShoppingConnector.Result result = connector.upsell(ajet, roundTrip(),
                new com.odeysys.common.flight.model.SupplierOfferState("ndc", "AJet", "EGY", "resp-0", "OFF-0", List.of()),
                new ShoppingConnector.Context("EGP", "c"));

        ArgumentCaptor<NdcSearchApi.UpsellRequest> request = ArgumentCaptor.forClass(NdcSearchApi.UpsellRequest.class);
        org.mockito.Mockito.verify(client).post(any(), eq("/api/FlightSearch/UpSelling"), request.capture(), any(), eq("c"));
        assertThat(request.getValue()).isEqualTo(new NdcSearchApi.UpsellRequest("AJet", "EGY", "resp-0", "OFF-0"));
        assertThat(result.error()).isNull();
        assertThat(result.offers()).hasSize(1);
        assertThat(result.offers().getFirst().state().offerId()).isEqualTo("OFF-1");
    }

    @Test
    void supplierErrorIsReturnedNotThrown() {
        when(client.post(any(), anyString(), any(), any(), any())).thenThrow(new NdcIntegrationClient.NdcCallException(
                409, "{\"errorCode\":\"E1\",\"errorMessage\":\"No flights\"}", "x", null));
        ShoppingConnector.Result result = connector.search(account("EgyptAirEgy", Map.of()), roundTrip(),
                new ShoppingConnector.Context("EGP", "c"));
        assertThat(result.offers()).isEmpty();
        assertThat(result.error()).isEqualTo("NDC 409 E1: No flights");
    }

    @Test
    void missingUrlFailsWithoutCall() {
        SupplierAccount noUrl = new SupplierAccount(7, "EgyptAirEgy", 0, 42, "c", "USD", 0, 1, 1, Map.of());
        assertThat(connector.search(noUrl, roundTrip(), new ShoppingConnector.Context("EGP", "c")).error())
                .contains("NDC_URL");
    }

    @Test
    void searchLimitKeepsCheapest() {
        FlightOffer offer = connector.search(account("EgyptAirEgy", Map.of()), roundTrip(),
                new ShoppingConnector.Context("EGP", "c")).offers().getFirst();
        FlightOffer cheaper = withTotal(offer, "10");
        assertThat(NdcShoppingConnector.limit(List.of(offer, cheaper), 1)).containsExactly(cheaper);
        assertThat(NdcShoppingConnector.limit(List.of(offer, cheaper), 0)).containsExactly(offer, cheaper);
    }

    static FlightOffer withTotal(FlightOffer offer, String total) {
        FlightOffer.Price p = offer.price();
        return new FlightOffer(offer.supplierName(), offer.supplierType(), offer.credentialId(), offer.refundableInfo(),
                offer.journeys(), offer.paxFares(), new FlightOffer.Price(p.base(), p.taxes(), new BigDecimal(total),
                p.currency(), p.supplierTotal(), p.supplierCurrency(), p.rate()), offer.changeFee(), offer.cancelFee(),
                offer.multiCarrier(), offer.lcc(), offer.state(), offer.pricing());
    }
}
