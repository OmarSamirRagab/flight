package com.odeysys.common.flight.service;

import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.error.legacy.LegacyErrorModelException;
import com.odeysys.common.flight.client.AncillaryConnector;
import com.odeysys.common.flight.client.FareCheckConnector;
import com.odeysys.common.flight.client.ndc.LegacyAmounts;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.PaxType;
import com.odeysys.common.flight.model.SelectedExtras;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.repository.FlightTokenStore;
import com.odeysys.common.flight.repository.SupplierAccountRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

/**
 * Fare recheck right before booking or holding (port of legacy {@code FareRecheckAppService}): the confirmed offer of
 * the flight token goes through the agency pricing again (rules and agency markup, the stored discount offer kept as
 * fare confirmation does) and the re-priced offer replaces the stored one, keeping the token's remaining lifetime.
 * <p>
 * The supplier is called first only when ssr-quote said that the fare must be checked with the chosen extras (legacy
 * {@code fareCheckAncillariesRequired}) and baggage, a meal or a seat was chosen ({@link FareCheckConnector}). Legacy
 * also called it for booking when the vendor confirms fares before a direct booking (FlyDubi via PnrReprice, which needs
 * a PNR that does not exist before booking): deliberately not called. So both {@link Mode}s behave the same.
 * <p>
 * A recheck that cannot price the offer means the flight is gone: the token is deleted (legacy {@code clearToken})
 * and legacy {@code FlightNotAvailableException} 410 is answered.
 */
@Slf4j
@Service
public class FareRecheckService {

    /** Which legacy endpoint: {@code fare-recheck-book} (direct booking) or {@code fare-recheck-hold}. */
    public enum Mode { BOOK, HOLD }

    static final String MSG_CHECK_FAILED = "The fare could not be checked with the airline, please try again.";

    /**
     * @param before           the flight as it was stored; @param after the flight now stored, with the re-priced offer
     * @param extras           the chosen extras with the supplier's confirmed prices
     * @param supplierRepriced the supplier checked the fare and the fare or an extra changed: the browser needs the new
     *                         prices of the extras
     */
    public record Outcome(ConfirmedFlight before, ConfirmedFlight after, SelectedExtras extras,
                          boolean supplierRepriced) {
    }

    private final SupplierAccountRepository accounts;
    private final OfferPricer pricer;
    private final FlightTokenStore tokenStore;
    private final List<FareCheckConnector> fareChecks;
    private final Clock clock;

    @Autowired
    public FareRecheckService(SupplierAccountRepository accounts, OfferPricer pricer, FlightTokenStore tokenStore,
                              List<FareCheckConnector> fareChecks) {
        this(accounts, pricer, tokenStore, fareChecks, Clock.systemDefaultZone());
    }

    FareRecheckService(SupplierAccountRepository accounts, OfferPricer pricer, FlightTokenStore tokenStore,
                       List<FareCheckConnector> fareChecks, Clock clock) {
        this.accounts = accounts;
        this.pricer = pricer;
        this.tokenStore = tokenStore;
        this.fareChecks = List.copyOf(fareChecks);
        this.clock = clock;
    }

    /**
     * @param token  the flight token (trimmed) the flight was loaded with, owner-checked
     * @param flight the flight stored under it
     * @param extras the chosen extras, signatures checked
     */
    public Outcome recheck(FlightSearchService.Searcher searcher, String token, ConfirmedFlight flight,
                           SelectedExtras extras, Mode mode) {
        SupplierAccount account = accounts.findSearchAccounts(searcher.agencyGroupId(), searcher.branchGroupId())
                .stream().filter(a -> a.credentialId() == flight.offer().credentialId()).findFirst().orElse(null);
        if (account == null) {
            throw flightGone(searcher, token, "credential " + flight.offer().credentialId() + " no longer searchable");
        }
        FareCheckConnector.FareCheck check = flight.fareCheckRequired() && extras.hasAncillaries()
                ? supplierCheck(searcher, account, flight, extras) : null;
        ConfirmedFlight checked = check == null ? flight
                : flight.withOffer(check.offer()).withNewerIdentity(check.offerId(), check.responseId());
        SelectedExtras checkedExtras = check == null ? extras : repriced(extras, check);
        List<FlightOffer> priced = pricer.price(List.of(checked.offer()),
                FareConfirmationService.pricingContext(searcher, flight.query(), account, LocalDate.now(clock)));
        if (priced.isEmpty()) {
            throw flightGone(searcher, token, "offer of " + account.supplierName() + " dropped by pricing");
        }
        ConfirmedFlight after = checked.withOffer(FareConfirmationService.keepDiscountOffer(priced.getFirst(),
                flight.offer()));
        if (!tokenStore.update(token, after, searcher.agencyCode(), searcher.userId())) {
            throw ConfirmedFlightLoader.gone();
        }
        boolean supplierRepriced = check != null
                && (check.offer().price().total().compareTo(flight.offer().price().total()) != 0
                || Double.compare(checkedExtras.total(flight.query()), extras.total(flight.query())) != 0);
        log.info("[FareRecheckService][recheck] agency={} supplier={} mode={} supplierCheck={} repriced={}",
                searcher.agencyCode(), account.supplierName(), mode, check != null, supplierRepriced);
        return new Outcome(flight, after, checkedExtras, supplierRepriced);
    }

    /**
     * A refusal of the supplier is 409 {@code ExcDto} with its reason, as legacy. No usable answer is a 409 too: legacy
     * went on with the unchecked price then. The token is kept, the agent can try again.
     */
    private FareCheckConnector.FareCheck supplierCheck(FlightSearchService.Searcher searcher, SupplierAccount account,
                                                       ConfirmedFlight flight, SelectedExtras extras) {
        boolean unknownPassenger = extras.passengers().stream().anyMatch(p -> p.type() != PaxType.INF
                && (p.passengerRefId() == null || p.passengerRefId().isBlank())
                && !(p.baggage().isEmpty() && p.meals().isEmpty() && p.seats().isEmpty()));
        if (unknownPassenger) {
            // Legacy left this passenger's extras out of the check and still charged them.
            throw new LegacyErrorModelException(400, SelectedExtrasService.MSG_INVALID_REQUEST);
        }
        FareCheckConnector connector = fareChecks.stream().filter(c -> c.supportsFareCheck(account)).findFirst()
                .orElseThrow(() -> LegacyApiException.conflict(MSG_CHECK_FAILED));
        AncillaryConnector.Answer<FareCheckConnector.FareCheck> answer = connector.fareCheck(account, flight, extras,
                searcher.agencyCurrency(), searcher.correlationId());
        if (answer.rejection() != null) {
            throw LegacyApiException.conflict(answer.rejection());
        }
        if (answer.failure() != null) {
            log.warn("[FareRecheckService][supplierCheck] {}/{}: {}", account.supplierName(), account.credentialId(),
                    answer.failure());
            throw LegacyApiException.conflict(MSG_CHECK_FAILED);
        }
        return answer.value();
    }

    /** The extras at the supplier's confirmed prices; one the supplier gave no price for keeps its price. */
    static SelectedExtras repriced(SelectedExtras extras, FareCheckConnector.FareCheck check) {
        return new SelectedExtras(extras.passengers().stream().map(p -> new SelectedExtras.PassengerExtras(
                p.passengerRefId(), p.type(), p.leadPassenger(), p.bundles(),
                p.baggage().stream().map(bag -> {
                    Double price = check.extraPrices().get(new FareCheckConnector.ExtraKey(p.passengerRefId(),
                            bag.flightId(), bag.ssrCode()));
                    return price == null ? bag : bag.withPrice(LegacyAmounts.text(price * check.rate()), price);
                }).toList(),
                p.meals().stream().map(meal -> {
                    Double price = check.extraPrices().get(new FareCheckConnector.ExtraKey(p.passengerRefId(),
                            meal.flightId(), meal.mealCode()));
                    return price == null ? meal : meal.withPrice(LegacyAmounts.text(price * check.rate()), price);
                }).toList(),
                p.seats().stream().map(seat -> {
                    Double price = check.extraPrices().get(new FareCheckConnector.ExtraKey(p.passengerRefId(),
                            seat.segmentCode(), seat.cellCode()));
                    return price == null ? seat : seat.withPrice(LegacyAmounts.round(price * check.rate()));
                }).toList())).toList());
    }

    private RuntimeException flightGone(FlightSearchService.Searcher searcher, String token, String reason) {
        log.warn("[FareRecheckService][recheck] agency={} flight gone: {}", searcher.agencyCode(), reason);
        tokenStore.delete(token, searcher.agencyCode(), searcher.userId());
        return ConfirmedFlightLoader.gone();
    }
}
