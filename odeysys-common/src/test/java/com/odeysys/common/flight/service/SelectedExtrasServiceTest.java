package com.odeysys.common.flight.service;

import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.PaxTestFlights;
import com.odeysys.common.flight.dto.ServiceQuote;
import com.odeysys.common.flight.dto.ServiceQuote.BaggageMeta;
import com.odeysys.common.flight.dto.ServiceQuote.BundleMeta;
import com.odeysys.common.flight.dto.ServiceQuote.SelectedSeat;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.ConfirmedOfferFlags;
import com.odeysys.common.flight.model.SelectedExtras;
import com.odeysys.common.flight.service.SelectedExtrasService.PassengerQuote;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** What a booking may be charged for: only the server's own, current and consistent quotes. */
class SelectedExtrasServiceTest {

    private static final Duration TTL = Duration.ofMinutes(20);
    private static final Instant NOW = Instant.parse("2026-12-17T10:00:00Z");

    private final QuoteSigner signer = new QuoteSigner("secret", TTL, Clock.fixed(NOW, ZoneOffset.UTC));
    private final SelectedExtrasService service = service(NOW);
    private final ConfirmedFlight flight = PaxTestFlights.oneWay("FlyNas", ConfirmedOfferFlags.NONE);

    private static SelectedExtrasService service(Instant now) {
        return new SelectedExtrasService(new QuoteSigner("secret", TTL, Clock.fixed(now, ZoneOffset.UTC)),
                JsonMapper.builder().build());
    }

    private BaggageMeta bag(String scope, String amount) {
        BaggageMeta bag = ExtraRowsBuilderTest.bag("B20", amount, 2, true, "S1", "CAI", "JED")
                .withExpiry(signer.expiresAt());
        return new BaggageMeta(null, 0, null, amount, false, null, null, null, null, "B20", "20 KG", 2, null, null,
                null, null, 1, 0, "CAI", "JED", true, "S1", bag.expiresAt(), QuoteSignatures.sign(signer, scope, bag));
    }

    private BundleMeta bundle(String code) {
        BundleMeta b = ExtraRowsBuilderTest.bundle(code, "J1", "CAI", "JED");
        return QuoteSignatures.signed(signer, "TOK|EGP", new BundleMeta(b.adultTotalPrice(), 0, 0,
                b.childTotalPrice(), 0, 0, b.infantTotalPrice(), 0, 0, code, "Plus", "CAI", "JED", List.of(), "J1",
                signer.expiresAt(), null));
    }

    private SelectedSeat seat(String code) {
        long expiresAt = signer.expiresAt();
        return new SelectedSeat("c" + code, code, 10, "CAI", "JED", "S1", null, null, QuoteSignatures.signSeat(signer,
                "TOK|EGP", true, "S1", "c" + code, code, 10, expiresAt), "Z", expiresAt);
    }

    private static PassengerQuote passenger(int type, boolean lead, String ref, String currency, BaggageMeta bag,
                                            List<BundleMeta> bundles, List<SelectedSeat> seats) {
        return new PassengerQuote(type, lead, ref, new ServiceQuote(new ServiceQuote.Data(null, bag == null ? null
                : new ServiceQuote.Baggage(new ServiceQuote.BaggageDirection(List.of(
                new ServiceQuote.BaggageOption("", 0, bag))), null), new ServiceQuote.Bundles(bundles.stream()
                .map(b -> new ServiceQuote.BundleDirection("CAI", "JED", List.of(new ServiceQuote.BundleOption("", 0,
                        0, 0, null, b)))).toList(), null), seats, null), currency));
    }

    private static PassengerQuote withBag(String ref, String currency, BaggageMeta bag) {
        return passenger(1, true, ref, currency, bag, List.of(), List.of());
    }

    private static void refused(ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(LegacyErrorModelException.class,
                e -> assertThat(e.getStatus()).isEqualTo(400));
    }

    @Test
    void aSignedQuoteIsAccepted() {
        SelectedExtras extras = service.forBooking("TOK", flight, List.of(withBag("T1", "EGP", bag("TOK|EGP",
                "20.50"))));
        assertThat(extras.total(flight.query())).isEqualByComparingTo("20.50");
        assertThat(service.forBooking("TOK", flight, List.of(new PassengerQuote(1, true, null, null))).none())
                .isTrue();
    }

    @Test
    void missingChangedExpiredOrForeignSignaturesAreRefused() {
        BaggageMeta good = bag("TOK|EGP", "20.50");
        refused(() -> service.forBooking("TOK", flight, List.of(withBag("T1", "EGP", good.withPrice("1.00", 2)))));
        BaggageMeta cheaper = bag("TOK|EGP", "1.00");
        BaggageMeta swapped = new BaggageMeta(null, 0, null, "1.00", false, null, null, null, null, "B30", "30 KG", 2,
                null, null, null, null, 1, 0, "CAI", "JED", true, "S1", cheaper.expiresAt(), cheaper.signature());
        refused(() -> service.forBooking("TOK", flight, List.of(withBag("T1", "EGP", swapped))));
        refused(() -> service.forBooking("OTHER", flight, List.of(withBag("T1", "EGP", good))));
        refused(() -> service(NOW.plus(TTL).plusSeconds(1)).forBooking("TOK", flight,
                List.of(withBag("T1", "EGP", good))));
    }

    @Test
    void aQuoteInAnotherCurrencyIsRefused() {
        // Priced while the agency's currency was another one, sent as it was or relabelled.
        BaggageMeta inSar = bag("TOK|SAR", "20.50");
        refused(() -> service.forBooking("TOK", flight, List.of(withBag("T1", "SAR", inSar))));
        refused(() -> service.forBooking("TOK", flight, List.of(withBag("T1", "EGP", inSar))));
        refused(() -> service.forBooking("TOK", flight, List.of(withBag("T1", "SAR", bag("TOK|EGP", "20.50")))));
    }

    @Test
    void extrasThatWouldNotReachTheSupplierAreRefused() {
        BaggageMeta bag = bag("TOK|EGP", "20.50");
        refused(() -> service.forBooking("TOK", flight, List.of(withBag(null, "EGP", bag))));
        refused(() -> service.forBooking("TOK", flight, List.of(withBag("T1", "EGP", bag),
                passenger(1, false, "T1", "EGP", bag, List.of(), List.of()))));
        // An infant has no seat, bag or meal of his own, but is part of the bundle.
        refused(() -> service.forBooking("TOK", flight, List.of(passenger(3, false, "T9", "EGP", bag, List.of(),
                List.of()))));
        assertThat(service.forBooking("TOK", flight, List.of(
                passenger(1, true, null, "EGP", null, List.of(bundle("PLUS")), List.of()),
                passenger(3, false, null, "EGP", null, List.of(bundle("PLUS")), List.of()))).bundles()).hasSize(1);
    }

    private SelectedExtras sent(String quoteJson) {
        return service.forBooking("TOK", flight, List.of(new PassengerQuote(1, true, "T1",
                JsonMapper.builder().build().readValue("{\"flightServiceQuote\":" + quoteJson + "}", Map.class))));
    }

    @Test
    void anUnsignedOptionOrAnOldStyleSeatIsNotDroppedSilently() {
        refused(() -> sent("{\"baggage\":{\"onwardJourney\":{\"options\":[{\"baggagePrice\":5}]}}}"));
        refused(() -> sent("{\"ancillaries\":{\"onwardRoutes\":[{\"route\":\"CAI/JED\",\"seat\":{\"rows\":"
                + "[{\"seats\":[{\"seatNumber\":\"1A\"}]}]}}]}}"));
        // The empty shell the frontend sends without a seat is not a choice.
        assertThat(sent("{\"ancillaries\":{\"onwardRoutes\":[{\"route\":\"CAI/JED\",\"seat\":{\"rowCount\":0,"
                + "\"rows\":[{}]}}]}}").none()).isTrue();
    }

    @Test
    void contradictoryChoicesAreRefused() {
        refused(() -> service.forBooking("TOK", flight, List.of(passenger(1, true, "T1", "EGP", null, List.of(),
                List.of(seat("1A"), seat("1B"))))));
        refused(() -> service.forBooking("TOK", flight, List.of(
                passenger(1, true, "T1", "EGP", null, List.of(bundle("BASIC")), List.of()),
                passenger(1, false, "T2", "EGP", null, List.of(bundle("PLUS")), List.of()))));
        refused(() -> service.forBooking("TOK", flight, List.of(passenger(1, true, "T1", "EGP", null,
                List.of(bundle("BASIC"), bundle("PLUS")), List.of()))));
    }

    @Test
    void whenTheSupplierWantsAFareCheckOnlyItsConfirmedExtrasAreBooked() {
        List<PassengerQuote> chosen = List.of(withBag("T1", "EGP", bag("TOK|EGP", "20.50")));
        ConfirmedFlight required = flight.withFareCheckRequired(true);
        assertThatThrownBy(() -> service.forBooking("TOK", required, chosen)).isInstanceOfSatisfying(
                LegacyApiException.class, e -> assertThat(e.getStatus()).isEqualTo(409));

        SelectedExtras selected = service.select("TOK", "EGP", chosen);
        SelectedExtras.PassengerExtras p = selected.passengers().getFirst();
        SelectedExtras confirmed = new SelectedExtras(List.of(new SelectedExtras.PassengerExtras("T1", p.type(), true,
                List.of(), List.of(p.baggage().getFirst().withPrice("25.00", 2.5)), List.of(), List.of())));
        ConfirmedFlight checked = required.withCheckedExtras(confirmed);
        assertThat(service.forBooking("TOK", checked, chosen)).isSameAs(confirmed);

        // Another choice, or a passenger step after the check, needs a new check.
        assertThatThrownBy(() -> service.forBooking("TOK", checked, List.of(passenger(1, true, "T1", "EGP", null,
                List.of(), List.of(seat("1A")))))).isInstanceOf(LegacyApiException.class);
        assertThatThrownBy(() -> service.forBooking("TOK", checked.withNewerIdentity("O", "R"), chosen))
                .isInstanceOf(LegacyApiException.class);
    }
}
