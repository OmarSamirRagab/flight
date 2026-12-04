package com.odeysys.common.flight.service;

import com.odeysys.common.flight.PaxTestFlights;
import com.odeysys.common.flight.client.ndc.NdcSupplierSettings;
import com.odeysys.common.flight.model.ConfirmedOfferFlags;
import com.odeysys.common.flight.model.SegmentFareRules;
import com.odeysys.common.flight.model.TripType;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PaxFareRuleServiceTest {

    private static final String SEP = "--------------------------------------------------------------------------";

    /** As NdcOfferMapper (legacy defineRulesAndPenalties) writes it. */
    private static String header(String origin, String destination) {
        return " ############### rules and penalties for segment " + origin + " -> " + destination + " ###############";
    }

    private final PaxFareRuleService service = new PaxFareRuleService(new NdcSupplierSettings());

    @Test
    void cutsBlocksJoinsLinesAndKeepsLegacySpaces() {
        List<SegmentFareRules> segments = PaxFareRuleService.parse(List.of(header("CAI", "JED"), "Change 50",
                "Cancel 100", SEP, header("JED", "RUH"), "No refund"), 0, 0);

        assertThat(segments).hasSize(2);
        assertThat(segments.get(0).origin()).isEqualTo(" CAI ");
        assertThat(segments.get(0).destination()).isEqualTo(" JED ");
        assertThat(segments.get(0).adultRules().getFirst().ruleDescription()).isEqualTo("Change 50<br>Cancel 100<br>");
        assertThat(segments.get(0).adultRules().getFirst().heading()).isNull();
        assertThat(segments.get(0).childRules()).isNull();
        assertThat(segments.get(0).infantRules()).isNull();
        assertThat(segments.get(1).adultRules().getFirst().ruleDescription()).isEqualTo("No refund<br>");
    }

    @Test
    void firstEntryOfAnOriginDestinationWinsAndChildInfantShareTheAdultRules() {
        List<SegmentFareRules> segments = PaxFareRuleService.parse(List.of(header("CAI", "JED"), "A", SEP,
                header("CAI", "JED"), "B", SEP, header("JED", "CAI")), 1, 1);

        assertThat(segments).extracting(SegmentFareRules::destination).containsExactly(" JED ", " CAI ");
        assertThat(segments.get(0).adultRules().getFirst().ruleDescription()).isEqualTo("A<br>");
        assertThat(segments.get(0).childRules()).isSameAs(segments.get(0).adultRules());
        assertThat(segments.get(0).infantRules()).isSameAs(segments.get(0).adultRules());
        // A header as the last line closes at once, with no text.
        assertThat(segments.get(1).adultRules().getFirst().ruleDescription()).isEmpty();
    }

    @Test
    void noRulesGiveNoMap() {
        assertThat(PaxFareRuleService.parse(null, 0, 0)).isNull();
        assertThat(PaxFareRuleService.parse(List.of(), 0, 0)).isNull();
        assertThat(service.fareRules(PaxTestFlights.oneWay("AJet", ConfirmedOfferFlags.NONE))).isEmpty();
    }

    @Test
    void readsTheOfferRulesOfANdcSupplierAndNothingForAnUnknownOne() {
        List<String> rules = List.of(header("CAI", "JED"), "R1", SEP, header("JED", "CAI"), "R2");
        var flight = PaxTestFlights.flight("AJet", TripType.ROUND_TRIP, LocalDateTime.of(2027, 1, 10, 8, 0),
                ConfirmedOfferFlags.NONE, rules, 1, 1, 0, "CAI", "JED", "JED", "CAI");
        assertThat(service.fareRules(flight)).get().satisfies(segments -> {
            assertThat(segments).hasSize(2);
            assertThat(segments.get(1).childRules()).isNotNull();
            assertThat(segments.get(1).infantRules()).isNull();
        });

        var unknown = PaxTestFlights.flight("Galileo", TripType.ONE_WAY, LocalDateTime.of(2027, 1, 10, 8, 0),
                ConfirmedOfferFlags.NONE, rules, 1, 0, 0, "CAI", "JED");
        assertThat(service.fareRules(unknown)).isEmpty();
    }
}
