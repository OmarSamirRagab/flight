package com.odeysys.common.flight.service;

import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.FlightOffer;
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
 * Legacy called the supplier first only when the offer needed it: for NDC suppliers when ssr-quote had set
 * {@code fareCheckAncillariesRequired} ({@link com.odeysys.common.flight.client.FareCheckConnector}), for booking also
 * when the vendor confirms fares before a direct booking (FlyDubi via PnrReprice, which needs a PNR that does not exist
 * before booking). Neither is ported: ancillaries are not, and PnrReprice is deliberately not called before booking.
 * So both {@link Mode}s price the stored offer without the supplier.
 * <p>
 * A recheck that cannot price the offer means the flight is gone: the token is deleted (legacy {@code clearToken})
 * and legacy {@code FlightNotAvailableException} 410 is answered.
 */
@Slf4j
@Service
public class FareRecheckService {

    /** Which legacy endpoint: {@code fare-recheck-book} (direct booking) or {@code fare-recheck-hold}. */
    public enum Mode { BOOK, HOLD }

    /** @param before the flight as it was stored; @param after the flight now stored, with the re-priced offer */
    public record Outcome(ConfirmedFlight before, ConfirmedFlight after) {
    }

    private final SupplierAccountRepository accounts;
    private final OfferPricer pricer;
    private final FlightTokenStore tokenStore;
    private final Clock clock;

    @Autowired
    public FareRecheckService(SupplierAccountRepository accounts, OfferPricer pricer, FlightTokenStore tokenStore) {
        this(accounts, pricer, tokenStore, Clock.systemDefaultZone());
    }

    FareRecheckService(SupplierAccountRepository accounts, OfferPricer pricer, FlightTokenStore tokenStore,
                       Clock clock) {
        this.accounts = accounts;
        this.pricer = pricer;
        this.tokenStore = tokenStore;
        this.clock = clock;
    }

    /**
     * @param token  the flight token (trimmed) the flight was loaded with, owner-checked
     * @param flight the flight stored under it
     */
    public Outcome recheck(FlightSearchService.Searcher searcher, String token, ConfirmedFlight flight, Mode mode) {
        SupplierAccount account = accounts.findSearchAccounts(searcher.agencyGroupId(), searcher.branchGroupId())
                .stream().filter(a -> a.credentialId() == flight.offer().credentialId()).findFirst().orElse(null);
        if (account == null) {
            throw flightGone(searcher, token, "credential " + flight.offer().credentialId() + " no longer searchable");
        }
        // TODO(ancillaries): when ssr-quote sets "fare check ancillaries required" (legacy for both modes) call
        //  FareCheckConnector.fareCheck here and price its offer instead of the stored one.
        List<FlightOffer> priced = pricer.price(List.of(flight.offer()),
                FareConfirmationService.pricingContext(searcher, flight.query(), account, LocalDate.now(clock)));
        if (priced.isEmpty()) {
            throw flightGone(searcher, token, "offer of " + account.supplierName() + " dropped by pricing");
        }
        ConfirmedFlight after = flight.withOffer(FareConfirmationService.keepDiscountOffer(priced.getFirst(),
                flight.offer()));
        if (!tokenStore.update(token, after, searcher.agencyCode(), searcher.userId())) {
            throw ConfirmedFlightLoader.gone();
        }
        log.info("[FareRecheckService][recheck] agency={} supplier={} mode={}", searcher.agencyCode(),
                account.supplierName(), mode);
        return new Outcome(flight, after);
    }

    private RuntimeException flightGone(FlightSearchService.Searcher searcher, String token, String reason) {
        log.warn("[FareRecheckService][recheck] agency={} flight gone: {}", searcher.agencyCode(), reason);
        tokenStore.delete(token, searcher.agencyCode(), searcher.userId());
        return ConfirmedFlightLoader.gone();
    }
}
