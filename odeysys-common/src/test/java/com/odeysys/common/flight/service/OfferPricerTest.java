package com.odeysys.common.flight.service;

import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.FlightSearchQuery;
import com.odeysys.common.flight.model.PaxType;
import com.odeysys.common.flight.model.PricingRule;
import com.odeysys.common.flight.model.SupplierOfferState;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.repository.PricingDataRepository;
import com.odeysys.common.flight.repository.PricingRuleRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OfferPricerTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 2);
    private PricingRuleRepository rules;
    private PricingDataRepository data;
    private OfferPricer pricer;

    private static PricingRule.PaxCharge pct(String v, int fareType) {
        return new PricingRule.PaxCharge(new BigDecimal(v), 0, fareType);
    }

    private static PricingRule.PaxCharge amount(String v) {
        return new PricingRule.PaxCharge(new BigDecimal(v), 1, null);
    }

    private static final PricingRule.PaxCharge NONE = new PricingRule.PaxCharge(null, null, null);

    private static PricingRule rule(int uid, int type, PricingRule.PaxCharge adult, PricingRule.PaxCharge child,
                                    String supplier) {
        return new PricingRule(uid, type, TODAY.minusDays(5), TODAY.plusDays(5), Set.of("4"), 3, Set.of(), false,
                Set.of(), false, List.of(new PricingRule.Criterion(0, "supplier", 4, 0, supplier)), false, adult,
                child, NONE, List.of());
    }

    private static FlightOffer offer() {
        LocalDateTime dep = LocalDateTime.of(2027, 1, 10, 8, 0);
        FlightOffer.Segment segment = new FlightOffer.Segment("CAI", "DXB", dep, dep.plusHours(4), null, null, 240,
                "MS", "910", "MS", "910", null, new FlightOffer.SegmentFare("Y", "K", null));
        FlightOffer.Journey journey = new FlightOffer.Journey("CAI", "DXB", 0, "Economy", "MS", List.of(segment),
                new FlightOffer.JourneyFare(null, "Published Fare", null, List.of()));
        return new FlightOffer("EgyptAirEgy", 0, 42, null, List.of(journey),
                List.of(new FlightOffer.PaxFare(PaxType.ADT, 2, new BigDecimal("1000"), new BigDecimal("200")),
                        new FlightOffer.PaxFare(PaxType.CHD, 1, new BigDecimal("300"), new BigDecimal("60"))),
                new FlightOffer.Price(new BigDecimal("1300"), new BigDecimal("260"), new BigDecimal("1560"), "EGP",
                        new BigDecimal("31.2"), "USD", new BigDecimal("50")),
                null, null, false, true, new SupplierOfferState("ndc", "EgyptAir", "EGY", "r", "o", List.of("J")), null);
    }

    private static OfferPricer.Context context() {
        FlightSearchQuery query = new FlightSearchQuery(TripType.ONE_WAY, List.of(
                new FlightSearchQuery.Leg("CAI", "DXB", LocalDate.of(2027, 1, 10), "1", List.of())), 2, 1, 0);
        return new OfferPricer.Context("4", 10, "3", 5, 1, 2, "EGP", query, Map.of(42, "EGY-PCC"), TODAY);
    }

    @BeforeEach
    void setUp() {
        rules = mock(PricingRuleRepository.class);
        data = mock(PricingDataRepository.class);
        pricer = new OfferPricer(rules, data);
        when(rules.ruleEngineStatusBySupplier()).thenReturn(Map.of());
        when(data.airports(any())).thenReturn(Map.of(
                "CAI", new PricingDataRepository.Airport("Cairo", 4, "Egypt"),
                "DXB", new PricingDataRepository.Airport("Dubai", 7, "United Arab Emirates")));
        when(data.airlines(any())).thenReturn(Map.of("MS", new PricingDataRepository.Airline("EgyptAir", 1)));
        when(data.agencyMarkups(10, 5, 1)).thenReturn(List.of(
                new PricingDataRepository.AgencyMarkup("SV", 0, new BigDecimal("99")),
                new PricingDataRepository.AgencyMarkup("MS", 1, new BigDecimal("2"))));
        when(data.activeOffers()).thenReturn(List.of(
                new PricingDataRepository.DiscountOffer(77, 3, "/img/offer.png", "Winter deal")));
        when(rules.activeRules()).thenReturn(List.of(
                rule(1, PricingRule.MARKUP, pct("5", 0), amount("10"), "EgyptAirEgy"),
                rule(2, PricingRule.MARKUP, amount("500"), amount("500"), "OtherSupplier"), // does not match
                rule(3, PricingRule.DISCOUNT, pct("2", 0), NONE, "EgyptAirEgy"),
                rule(4, PricingRule.SERVICE_CHARGE, amount("7"), NONE, "EgyptAirEgy"),
                rule(5, PricingRule.SERVICE_CHARGE, amount("3"), NONE, "EgyptAirEgy")));
    }

    @Test
    void appliesRulesAgencyMarkupAndOfferLikeLegacy() {
        FlightOffer priced = pricer.price(List.of(offer()), context()).getFirst();
        FlightOffer.Pricing p = priced.pricing();

        // Adult: fare per pax (1000+200)/2 = 600, markup 5 % = 30 -> 60 for 2; child fixed 10.
        assertThat(p.of(PaxType.ADT).markup()).isEqualByComparingTo("60");
        assertThat(p.of(PaxType.CHD).markup()).isEqualByComparingTo("10");
        assertThat(p.markup()).isEqualByComparingTo("70");
        // Discount 2 % of (600 + 30) = 12.6 per adult; the child rule has no amount.
        assertThat(p.of(PaxType.ADT).discount()).isEqualByComparingTo("25.2");
        assertThat(p.discount()).isEqualByComparingTo("25.2");
        // Service charge: the largest of 7 and 3, per adult.
        assertThat(p.serviceCharge()).isEqualByComparingTo("14");
        // Selling price: supplier total + markup + service charge, discount not deducted.
        assertThat(p.sellingPrice()).isEqualByComparingTo("1644");
        // Agency markup 2 % of (1644 - 25.2), times 3 passengers (legacy quirk, kept on purpose).
        assertThat(p.agencyMarkup().doubleValue()).isCloseTo(1618.8 * 2 / 100 * 3, within(1e-9));
        assertThat(priced.sellingTotal().doubleValue()).isCloseTo(1644 + 97.128 - 25.2, within(1e-9));
        assertThat(p.offer()).isEqualTo(new FlightOffer.DiscountOffer(77, "/img/offer.png", "Winter deal"));
    }

    @Test
    void supplierWithRuleEngineOffStillGetsAgencyMarkup() {
        when(rules.ruleEngineStatusBySupplier()).thenReturn(Map.of("EgyptAirEgy", false));
        FlightOffer.Pricing p = pricer.price(List.of(offer()), context()).getFirst().pricing();
        assertThat(p.markup()).isEqualByComparingTo("0");
        assertThat(p.discount()).isEqualByComparingTo("0");
        assertThat(p.sellingPrice()).isEqualByComparingTo("1560");
        assertThat(p.agencyMarkup().doubleValue()).isCloseTo(1560 * 2.0 / 100 * 3, within(1e-9));
        assertThat(p.offer()).isNull();
    }

    @Test
    void anImportedPnrIsSeenByTheRulesAsImportedAndRoundedUp() {
        PricingRule importOnly = new PricingRule(9, PricingRule.MARKUP, TODAY.minusDays(1), TODAY, Set.of("4"), 3,
                Set.of(), false, Set.of(), false, List.of(new PricingRule.Criterion(0, "importPnr", 4, 0, "Yes"),
                new PricingRule.Criterion(0, "tripType", 4, 0, "RoundTrip"),
                new PricingRule.Criterion(0, "nationality", 4, 0, "Egypt")), false, amount("0.001"), NONE, NONE,
                List.of());
        when(rules.activeRules()).thenReturn(List.of(importOnly));
        FlightOffer.Pricing search = pricer.price(List.of(offer()), context()).getFirst().pricing();
        FlightOffer.Pricing imported = pricer.priceImported(offer(), context(), new OfferPricer.ImportFacts(
                "RoundTrip", "Egypt", List.of("KEGY"), null, true)).orElseThrow().pricing();
        assertThat(search.markup()).isEqualByComparingTo("0");
        assertThat(imported.markup()).isEqualByComparingTo("0.02");
    }

    @Test
    void offerWithUnknownAirportIsDropped() {
        when(data.airports(any())).thenReturn(Map.of("CAI", new PricingDataRepository.Airport("Cairo", 4, "Egypt")));
        assertThat(pricer.price(List.of(offer()), context())).isEmpty();
    }

    @Test
    void noStaffMarkupForNonStaffUser() {
        when(data.agencyMarkups(anyInt(), anyInt(), anyInt())).thenReturn(List.of());
        assertThat(pricer.price(List.of(offer()), context()).getFirst().pricing().agencyMarkup())
                .isEqualByComparingTo("0");
    }

    @Test
    void perSegmentRuleUsesTheRowForTheSegmentCount() {
        PricingRule bySegment = new PricingRule(9, PricingRule.MARKUP, TODAY.minusDays(1), TODAY, Set.of("4"), 3,
                Set.of(), false, Set.of(), false, List.of(new PricingRule.Criterion(0, "supplier", 4, 0, "EgyptAirEgy")),
                true, NONE, NONE, NONE, List.of(
                new PricingRule.SegmentCharge(2, amount("100"), NONE, NONE),
                new PricingRule.SegmentCharge(1, amount("15"), NONE, NONE)));
        when(rules.activeRules()).thenReturn(List.of(bySegment));
        FlightOffer.Pricing p = pricer.price(List.of(offer()), context()).getFirst().pricing();
        assertThat(p.of(PaxType.ADT).markup()).isEqualByComparingTo("30"); // 15 x 2 adults, 1 segment
    }

    @Test
    void legacyCeilKeepsDecimalsAndMultiCityRoundsHalfEven() {
        assertThat(OfferPricer.ceil(12.341, 2)).isEqualTo(12.35);
        assertThat(OfferPricer.ceil(12.0, 2)).isEqualTo(12.0);
        assertThat(OfferPricer.twoDecimals(1.005)).isEqualTo(1.0);
    }
}
