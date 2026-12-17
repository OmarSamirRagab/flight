package com.odeysys.common.reissue.service;

import com.odeysys.common.error.exception.AppException;
import com.odeysys.common.error.exception.BadRequestException;
import com.odeysys.common.error.exception.ConflictException;
import com.odeysys.common.error.exception.ValidationException;
import com.odeysys.common.flight.model.PricingRule;
import com.odeysys.common.flight.repository.PricingDataRepository;
import com.odeysys.common.flight.repository.PricingRuleRepository;
import com.odeysys.common.flight.service.ExchangeRateService;
import com.odeysys.common.flight.service.QuoteSigner;
import com.odeysys.common.reissue.ReissueFixtures;
import com.odeysys.common.reissue.ReissueMessages;
import com.odeysys.common.reissue.ReissueServer;
import com.odeysys.common.reissue.ReissueServer.Reply;
import com.odeysys.common.reissue.client.CoreServiceReissueClient;
import com.odeysys.common.reissue.dto.ReissueGraph;
import com.odeysys.common.reissue.dto.ReissueSearchRequest;
import com.odeysys.common.reissue.dto.ReissueSearchRequest.Route;
import com.odeysys.common.reissue.repository.ReissueHoldStore;
import com.odeysys.common.reissue.repository.ReissueRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static com.odeysys.common.reissue.ReissueFixtures.REF;
import static com.odeysys.common.reissue.service.ReissueEligibilityServiceTest.JSON;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Search against a local core-services stand-in: mapping, money, markup, the reissue fee, the session. */
class ReissueSearchServiceTest {

    /** A round trip offer priced in USD: base -30, tax +10, penalty +50 for the adult; the infant changes nothing. */
    static final String OFFER = """
            {"offerId":"%s","isRepriceRequired":true,"offerJourneys":["J1","J2"],
             "passengerFareBreakdown":[
               {"passengerTypeCode":"INF","passengerQuantity":1,"paxBaseAmount":{"amount":10,"currency":"USD"},
                "paxTotalTaxAmount":{"amount":0,"currency":"USD"},"segmentDetails":[]},
               {"passengerTypeCode":"ADT","passengerQuantity":1,"paxBaseAmount":{"amount":100,"currency":"USD"},
                "paxTotalTaxAmount":{"amount":20,"currency":"USD"},
                "segmentDetails":[{"segmentRefId":"S1","priceClassRefId":"P1","baggageDetailsRefId":"B1",
                  "cabinCode":"Economy","rbd":"Y"},{"segmentRefId":"S2","cabinCode":"Economy","rbd":"B"}]}],
             "priceDetails":{"totalAmount":{"amount":130,"currency":"USD"},"totalTaxAmount":{"amount":20,"currency":"USD"},
               "totalBaseAmount":{"amount":110,"currency":"USD"}},
             "modifyPrice":{"baseDifference":{"amount":-30,"currency":"USD"},"taxDifference":{"amount":10,"currency":"USD"},
               "penalty":{"amount":%s,"currency":"USD"},"totalPayable":{"amount":30,"currency":"USD"},
               "passengerFareBreakdown":[
                 {"passengerTypeCode":"ADT","passengerQuantity":1,"paxBaseAmount":{"amount":-30,"currency":"USD"},
                  "paxTotalTaxAmount":{"amount":10,"currency":"USD"},"penalty":{"amount":%s,"currency":"USD"},
                  "taxesAndFees":[{"code":"YQ","amount":{"amount":10,"currency":"USD"}}]},
                 {"passengerTypeCode":"INF","passengerQuantity":1,"paxBaseAmount":{"amount":0,"currency":"USD"},
                  "paxTotalTaxAmount":{"amount":0,"currency":"USD"},"penalty":{"amount":0,"currency":"USD"}}]}}""";

    static final String RESHOP = """
            {"responseId":"R-2","searchResultsLiveTime":600,
             "journeys":{"J1":{"origin":"CAI","destination":"DXB","numberOfStops":0,"segmentRefIds":["S1"]},
                         "J2":{"origin":"DXB","destination":"CAI","numberOfStops":0,"segmentRefIds":["S2"]}},
             "flightSegments":{
               "S1":{"origin":"cai","destination":"DXB","departureDateTime":"2027-03-10T10:00:00",
                     "arrivalDateTime":"2027-03-10T14:00:00","flightTime":240,"marketingCarrierCode":"ms",
                     "marketingFlightNumber":"911","operatingCarrierCode":"MS","operatingFlightNumber":"911"},
               "S2":{"origin":"DXB","destination":"CAI","departureDateTime":"2027-03-15T10:00:00",
                     "arrivalDateTime":"2027-03-15T12:00:00","flightTime":120,"marketingCarrierCode":"MS",
                     "marketingFlightNumber":"912","operatingCarrierCode":"MS"}},
             "priceClasses":{"P1":{"priceClassName":"Eco Flex","fareDescription":"Public Fare"}},
             "baggageDetails":{"B1":{"checkInBaggage":"23K"}},
             "offers":[%s,%s,{"offerId":" "}]}""".formatted(OFFER.formatted("O1", 50, 50), OFFER.formatted("O2", -5, -5));

    private final ReissueGuards guards = mock(ReissueGuards.class);
    private final ExchangeRateService rates = mock(ExchangeRateService.class);
    private final ReissueRepository repository = mock(ReissueRepository.class);
    private final PricingDataRepository pricingData = mock(PricingDataRepository.class);
    private final PricingRuleRepository rules = mock(PricingRuleRepository.class);
    private final QuoteSigner signer = new QuoteSigner("test-secret", Duration.ofMinutes(20));
    private final ReissueSearchMetadata metadata = new ReissueSearchMetadata(signer, JSON);
    private final ReissueSession session = new ReissueSession(signer);
    private final ReissueHoldStore store = mock(ReissueHoldStore.class);
    private final ReissueSearchService service = new ReissueSearchService(guards, metadata,
            new CoreServiceReissueClient(JSON), new ReissueOfferMapper(rates, repository, pricingData),
            new ReissuePricer(rules), session, store);
    private ReissueServer server;

    @BeforeEach
    void start() throws IOException {
        server = new ReissueServer();
        var booking = ReissueFixtures.booking("TravelportNdc");
        when(guards.guard(REF, ReissueFixtures.actor()))
                .thenReturn(new ReissueGuards.Context(ReissueFixtures.actor(), booking, true));
        when(guards.account(booking)).thenReturn(Optional.of(ReissueFixtures.account("TravelportNdc", server.url())));
        when(rates.rate("USD", "EGP", null)).thenReturn(Optional.of(new BigDecimal("50.000000")));
        when(repository.airports(any())).thenReturn(Map.of(
                "CAI", new ReissueRepository.AirportRow("CAI", "Cairo Intl", "Cairo", "Egypt", 1, 64),
                "DXB", new ReissueRepository.AirportRow("DXB", "Dubai Intl", "Dubai", "UAE", 2, 9)));
        when(pricingData.airlines(any())).thenReturn(Map.of("MS", new PricingDataRepository.Airline("EgyptAir", 1)));
        when(rules.activeRules()).thenReturn(List.of(rule(4, "TravelportNdc", 100), rule(4, "TravelportNdc", 60),
                rule(2, "TravelportNdc", 999), rule(4, "Sabre", 500)));
        server.replies.put(CoreServiceReissueClient.RESHOP_PATH, new Reply(200, RESHOP));
    }

    @AfterEach
    void stop() {
        server.close();
    }

    static PricingRule rule(int type, String supplier, int adultFee) {
        PricingRule.PaxCharge none = new PricingRule.PaxCharge(null, null, null);
        return new PricingRule(1, type, LocalDate.now().minusDays(1), LocalDate.now().plusYears(1), Set.of("64"), 0,
                Set.of(), false, Set.of(), false, List.of(new PricingRule.Criterion(0, "supplier", 1, 2, supplier)),
                false, new PricingRule.PaxCharge(BigDecimal.valueOf(adultFee), 1, null), none, none, List.of());
    }

    private ReissueSearchRequest request(String firstDate, String secondDate) {
        return new ReissueSearchRequest(List.of(new Route(2, secondDate, 1, List.of(), "DXB", "CAI"),
                new Route(1, firstDate, null, List.of(), "CAI", "DXB")), List.of(1, 2),
                metadata.issue(REF, true, true, "R-1"));
    }

    @Test
    void offersArePricedInTheAgencyCurrencyWithTheFeeAndTheMarkupFoldedIntoTheBase() {
        ReissueGraph.SearchResponse response = service.search(REF, request("10-03-2027", "15-03-2027"),
                ReissueFixtures.actor());

        assertThat(server.requests).hasSize(1);
        assertThat(server.requests.getFirst()).isEqualTo(CoreServiceReissueClient.RESHOP_PATH
                + " {\"supplier\":\"TRAVELPORT_NDC\",\"credential\":\"EG\",\"searchCriteria\":["
                + "{\"origin\":\"CAI\",\"destination\":\"DXB\",\"date\":\"2027-03-10\",\"cabinClass\":null,\"journeySeq\":1},"
                + "{\"origin\":\"DXB\",\"destination\":\"CAI\",\"date\":\"2027-03-15\",\"cabinClass\":1,\"journeySeq\":2}],"
                + "\"responseId\":\"R-1\"}");
        // O2 has a negative penalty and the blank offer has no id: both dropped.
        assertThat(response.offers()).containsOnlyKeys("O1");
        assertThat(response.tripType()).isEqualTo("RoundTrip");
        assertThat(response.sessionTimeLimitSeconds()).isEqualTo(600L);
        assertThat(response.context()).isNull();
        assertThat(response.journeys().get("J1").cabinClass()).isEqualTo("Economy");
        assertThat(response.segments().get("S1").origin()).isEqualTo(new ReissueGraph.Airport("CAI", "Cairo Intl",
                "Cairo", "Egypt"));

        ReissueGraph.Pricing pricing = response.offers().get("O1").reissuePricing();
        // -1500 base + 500 tax + 2500 penalty + 100 fee (highest matching rule) + 1500 markup on the negative base.
        assertThat(pricing.totalPayable()).isEqualTo(new ReissueGraph.Money(new BigDecimal("3100.0"), "EGP"));
        assertThat(pricing.changeFee().amount()).isEqualByComparingTo("100");
        assertThat(pricing.additionalTotalBaseAmount().amount()).isEqualByComparingTo("0");
        assertThat(pricing.markup()).isNull();
        assertThat(pricing.passengerFareBreakdowns()).extracting(ReissueGraph.PaxPricing::typeCode)
                .containsExactly("ADT", "INF");
        assertThat(pricing.passengerFareBreakdowns().getFirst().changeFee().amount()).isEqualByComparingTo("100");
        assertThat(pricing.passengerFareBreakdowns().get(1).changeFee().amount()).isEqualByComparingTo("0");

        String json = JSON.writeValueAsString(response.offers().get("O1"));
        assertThat(JSON.writeValueAsString(pricing)).doesNotContain("\"markup\"");
        assertThat(json).contains("\"metadataType\":\"2\"")
                .contains("\"reissuePricing\":{\"additionalTotalBaseAmount\":{\"amount\":0.0,\"currency\":\"EGP\"}");
        ReissueGraph.Metadata signed = response.offers().get("O1").metadata();
        assertThat(signed.supplierPrices().currencyRate()).isEqualTo(50.0);
        assertThat(signed.supplierPrices().reissuePricing().totalPayable())
                .isEqualTo(new ReissueGraph.Money(new BigDecimal("30"), "USD"));
        assertThat(signed.fare().markup()).isEqualByComparingTo("1500");
        assertThat(session.valid(signed, REF)).isTrue();
        assertThat(session.valid(signed, "OTHER")).isFalse();
    }

    @Test
    void theSuppliersAnswersBecomeLegacysErrors() {
        server.replies.put(CoreServiceReissueClient.RESHOP_PATH, new Reply(422,
                "{\"errorCode\":\"NO_EXCHANGE_OPTIONS_AVAILABLE\"}"));
        assertThat(JSON.writeValueAsString(service.search(REF, request("10-03-2027", "15-03-2027"),
                ReissueFixtures.actor()))).isEqualTo("{\"segments\":null,\"journeys\":null,\"priceClasses\":null,"
                + "\"baggageDetails\":null,\"offers\":{},\"tripType\":null,\"sessionTimeLimitSeconds\":null}");

        server.replies.put(CoreServiceReissueClient.RESHOP_PATH, new Reply(409,
                "{\"errorCode\":\"EXCHANGE_NOT_PERMITTED\",\"errorMessage\":\"Not after departure\"}"));
        assertThatThrownBy(() -> service.search(REF, request("10-03-2027", "15-03-2027"), ReissueFixtures.actor()))
                .isInstanceOf(ConflictException.class).hasMessage("Not after departure");

        server.replies.put(CoreServiceReissueClient.RESHOP_PATH, new Reply(410,
                "{\"errorCode\":\"EXCHANGE_CONTEXT_EXPIRED\"}"));
        assertThatThrownBy(() -> service.search(REF, request("10-03-2027", "15-03-2027"), ReissueFixtures.actor()))
                .isInstanceOf(BadRequestException.class).hasMessage(ReissueMessages.INVALID_SEARCH_METADATA);

        server.replies.put(CoreServiceReissueClient.RESHOP_PATH, new Reply(200,
                "{\"offers\":[" + OFFER.formatted("O2", -5, -5) + "]}"));
        assertThatThrownBy(() -> service.search(REF, request("10-03-2027", "15-03-2027"), ReissueFixtures.actor()))
                .hasMessage(ReissueMessages.NO_USABLE_OFFERS);

        when(rates.rate("USD", "EGP", null)).thenReturn(Optional.empty());
        server.replies.put(CoreServiceReissueClient.RESHOP_PATH, new Reply(200, RESHOP));
        assertThatThrownBy(() -> service.search(REF, request("10-03-2027", "15-03-2027"), ReissueFixtures.actor()))
                .isInstanceOf(ConflictException.class).hasMessage(ReissueMessages.CORE_GENERIC_ERROR);
    }

    @Test
    void theRequestIsCheckedBeforeTheSupplierIsAsked() {
        ReissueSearchRequest valid = request("10-03-2027", "15-03-2027");
        assertThatThrownBy(() -> service.search(REF, new ReissueSearchRequest(valid.routes(), List.of(1, 2), null),
                ReissueFixtures.actor())).hasMessage(ReissueMessages.SEARCH_METADATA_REQUIRED);
        assertThatThrownBy(() -> service.search(REF, new ReissueSearchRequest(valid.routes(), List.of(1, 2),
                metadata.issue("OTHER", false, true, null)), ReissueFixtures.actor()))
                .hasMessage(ReissueMessages.INVALID_SEARCH_METADATA);
        assertThatThrownBy(() -> service.search(REF, request("10-03-2020", "15-03-2027"), ReissueFixtures.actor()))
                .isInstanceOf(BadRequestException.class).hasMessage("The travel date for journey 1 is in the past.");
        assertThatThrownBy(() -> service.search(REF, request("16-03-2027", "15-03-2027"), ReissueFixtures.actor()))
                .isInstanceOf(ValidationException.class).hasMessage("Journey 2 cannot depart before journey 1.");
        assertThatThrownBy(() -> service.search(REF, new ReissueSearchRequest(List.of(valid.routes().get(1)),
                List.of(1, 2), valid.metadata()), ReissueFixtures.actor()))
                .hasMessage(ReissueMessages.ALL_JOURNEYS_REQUIRED);
        assertThatThrownBy(() -> service.search(REF, new ReissueSearchRequest(valid.routes(), List.of(1),
                valid.metadata()), ReissueFixtures.actor())).hasMessage(ReissueMessages.ALL_PASSENGERS_REQUIRED)
                .satisfies(e -> assertThat(((AppException) e).getHttpStatus()).isEqualTo(422));
        assertThatThrownBy(() -> service.search(REF, new ReissueSearchRequest(List.of(new Route(1, "10-03-2027",
                null, null, "cai", "DXB"), valid.routes().getFirst()), List.of(1, 2), valid.metadata()),
                ReissueFixtures.actor())).hasMessage("'cai' is not a valid airport code");
        assertThat(server.requests).isEmpty();
    }
}
