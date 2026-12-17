package com.odeysys.common.importpnr.service;

import com.odeysys.common.connector.ImportPnrConnector;
import com.odeysys.common.connector.ImportPnrConnector.PriceRequest;
import com.odeysys.common.connector.ImportPnrConnector.Pricing;
import com.odeysys.common.connector.ImportPnrConnector.Retrieval;
import com.odeysys.common.connector.SupplierConnector;
import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.ConfirmedOfferFlags;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.FlightSearchQuery;
import com.odeysys.common.flight.model.PaxType;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.repository.SupplierAccountRepository;
import com.odeysys.common.flight.service.ConfirmedFlightLoader;
import com.odeysys.common.flight.service.ExchangeRateService;
import com.odeysys.common.flight.service.FareConfirmationService;
import com.odeysys.common.flight.service.FlightSearchService.Searcher;
import com.odeysys.common.flight.service.OfferPricer;
import com.odeysys.common.importpnr.model.ImportPnrSession;
import com.odeysys.common.importpnr.model.ImportedPnr;
import com.odeysys.common.importpnr.repository.ImportPnrRepository;
import com.odeysys.common.importpnr.repository.ImportPnrSessionStore;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Imports a PNR created outside this system: port of legacy {@code ImportPnrServiceV2.preImportPnr}. The PNR is read
 * and priced at the supplier through an {@link ImportPnrConnector}, gets the agency's prices, and is kept on the
 * server under a token. Nothing is changed at the supplier.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ImportPnrService {

    static final String MSG_PCC_NOT_SUPPORTED = "Organization does not support this pcc";
    static final String MSG_NOT_AVAILABLE = "Import PNR is not available for %s yet.";
    static final String MSG_NO_ADULT = "A PNR without an adult passenger cannot be imported yet.";
    static final String MSG_NO_RATE =
            "Not able to price due to conversion rate not found From (%s) To (%s) for credential - %s";
    static final String MSG_RESTRICTED_AIRLINE =
            "This airline(%s) is restricted to issue ticket. So kindly contact our support team.";
    /** Legacy {@code Constants.ERROR_MESSAGE}. */
    static final String MSG_ERROR = "Something went wrong. Please try again later!!";

    private final SupplierAccountRepository accounts;
    private final List<ImportPnrConnector> connectors;
    private final ImportPnrChecks checks;
    private final ImportPnrRepository repository;
    private final ExchangeRateService exchangeRates;
    private final OfferPricer pricer;
    private final ImportPnrSessionStore sessions;

    public record Imported(String token, ImportPnrSession session) {
    }

    /** The account of the agency and the connector that serves it. */
    private record Route(SupplierAccount account, ImportPnrConnector connector) {
    }

    /** @param branchCode the branch organization of the agent */
    public Imported search(Searcher searcher, String branchCode, String requestedPnr, int credentialId) {
        String locator = requestedPnr.trim().toUpperCase(Locale.ROOT);
        checks.checkNotBooked(locator, searcher.agencyCode(), branchCode);
        Route route = route(searcher, credentialId);
        ImportedPnr pnr = switch (route.connector().retrieve(route.account(), locator)) {
            case Retrieval.Found found -> found.pnr();
            case Retrieval.Failed failed -> throw LegacyApiException.conflict(message(failed.message()));
        };
        checks.checkImportable(pnr, credentialId);
        saveHistory(searcher, pnr, credentialId);
        if (pnr.count(PaxType.ADT) == 0) {
            throw LegacyApiException.conflict(MSG_NO_ADULT);
        }
        Priced priced = price(searcher, route, pnr, null);
        repository.restrictedAirline(branchCode, searcher.agencyGroupId(), platingCarrier(priced.offer()))
                .ifPresent(airline -> {
                    throw LegacyApiException.conflict(MSG_RESTRICTED_AIRLINE.formatted(airline));
                });
        FlightSearchQuery query = query(pnr);
        ConfirmedFlight flight = new ConfirmedFlight(searcher.userId(), searcher.agencyCode(), query.tripType(), false,
                UUID.randomUUID().toString(), BigDecimal.ZERO, query, priced.offer(), null, null,
                ConfirmedOfferFlags.NONE, false, Instant.now());
        ImportPnrSession session = new ImportPnrSession(pnr, flight, priced.state(), false);
        String token = FareConfirmationService.newToken();
        sessions.save(token, session);
        log.info("[ImportPnrService][search] agency={} supplier={} pnr={} passengers={} ticketed={}",
                searcher.agencyCode(), route.account().supplierName(), locator, pnr.passengers().size(),
                pnr.ticketed());
        return new Imported(token, session);
    }

    /** @param before the supplier total shown until now; @param session now stored, with the fresh price */
    public record Recheck(BigDecimal before, ImportPnrSession session) {
    }

    /**
     * Prices the PNR once more right before it is paid (legacy {@code importPNRPricingAfterPayClick}). The new price
     * replaces the old one under the same token; the agent accepts it by paying.
     */
    public Recheck recheck(Searcher searcher, String token) {
        ImportPnrSession session = load(searcher.agencyCode(), searcher.userId(), token);
        FlightOffer shown = session.flight().offer();
        checks.checkOffice(session.pnr(), shown.credentialId());
        BigDecimal before = shown.price().total();
        Priced priced = price(searcher, route(searcher, shown.credentialId()), session.pnr(), before);
        ImportPnrSession after = new ImportPnrSession(session.pnr(), session.flight().withOffer(priced.offer()),
                priced.state(), true);
        if (!sessions.replace(token, after)) {
            throw ConfirmedFlightLoader.gone();
        }
        log.info("[ImportPnrService][recheck] agency={} pnr={} before={} now={}", searcher.agencyCode(),
                session.pnr().supplierPnr(), before, priced.offer().price().total());
        return new Recheck(before, after);
    }

    /** The PNR the agent imported under this token; 410 when it expired, was paid or is someone else's. */
    public ImportPnrSession load(String agencyCode, int userId, String token) {
        return sessions.find(token, agencyCode, userId).orElseThrow(ConfirmedFlightLoader::gone);
    }

    private Route route(Searcher searcher, int credentialId) {
        SupplierAccount account = accounts.findSearchAccounts(searcher.agencyGroupId(), searcher.branchGroupId())
                .stream().filter(a -> a.credentialId() == credentialId).findFirst()
                .orElseThrow(() -> LegacyApiException.conflict(MSG_PCC_NOT_SUPPORTED));
        ImportPnrConnector connector = SupplierConnector.find(connectors, account.supplierName()).orElseThrow(() -> {
            log.warn("[ImportPnrService][route] agency={} pcc={} supplier={} refused: no import PNR connector",
                    searcher.agencyCode(), credentialId, account.supplierName());
            return LegacyApiException.conflict(MSG_NOT_AVAILABLE.formatted(account.supplierName()));
        });
        return new Route(account, connector);
    }

    private record Priced(FlightOffer offer, String state) {
    }

    /** @param heldTotal the supplier total shown before, null on the first pricing */
    private Priced price(Searcher searcher, Route route, ImportedPnr pnr, BigDecimal heldTotal) {
        SupplierAccount account = route.account();
        BigDecimal rate = exchangeRates.rate(account.currency(), searcher.agencyCurrency(), account.credentialId())
                .orElseThrow(() -> LegacyApiException.conflict(MSG_NO_RATE.formatted(account.currency(),
                        searcher.agencyCurrency(), account.credentialName())));
        Pricing.Priced priced = switch (route.connector().price(account, pnr,
                new PriceRequest(searcher.agencyCurrency(), rate, heldTotal))) {
            case Pricing.Priced p -> p;
            case Pricing.Failed failed -> throw LegacyApiException.conflict(message(failed.message()));
        };
        OfferPricer.ImportFacts facts = new OfferPricer.ImportFacts(ruleTripType(pnr).label(),
                repository.countryName(pnr.passengers().getFirst().nationality()).orElse(""), priced.fareBases(),
                priced.dealCode(), priced.negotiated());
        FlightOffer offer = pricer.priceImported(priced.offer(), FareConfirmationService.pricingContext(searcher,
                query(pnr), account, LocalDate.now()), facts).orElseThrow(() -> {
            log.warn("[ImportPnrService][price] supplier={} pnr={} dropped by the agency pricing",
                    account.supplierName(), pnr.supplierPnr());
            return LegacyApiException.conflict(MSG_ERROR);
        });
        return new Priced(offer, priced.state());
    }

    /** One journey is one way; anything else is shown and booked as multi-city, also a return trip (legacy). */
    static FlightSearchQuery query(ImportedPnr pnr) {
        return new FlightSearchQuery(pnr.journeys().size() == 1 ? TripType.ONE_WAY : TripType.MULTI_CITY,
                pnr.journeys().stream().map(j -> new FlightSearchQuery.Leg(j.origin(), j.destination(), j.date(),
                        j.cabinClass(), List.of())).toList(),
                pnr.count(PaxType.ADT), pnr.count(PaxType.CHD), pnr.count(PaxType.INF));
    }

    /** The itinerary's real shape: two journeys there and back are a round trip. */
    static TripType ruleTripType(ImportedPnr pnr) {
        List<ImportedPnr.Journey> journeys = pnr.journeys();
        if (journeys.size() == 1) {
            return TripType.ONE_WAY;
        }
        return journeys.size() == 2 && journeys.get(0).origin().equalsIgnoreCase(journeys.get(1).destination())
                && journeys.get(0).destination().equalsIgnoreCase(journeys.get(1).origin())
                ? TripType.ROUND_TRIP : TripType.MULTI_CITY;
    }

    static String platingCarrier(FlightOffer offer) {
        return offer.journeys().getFirst().platingCarrier();
    }

    private static String message(String message) {
        return message == null || message.isBlank() ? MSG_ERROR : message;
    }

    /** The report's row; as legacy, the import goes on without it. */
    private void saveHistory(Searcher searcher, ImportedPnr pnr, int credentialId) {
        try {
            repository.saveHistory(pnr.supplierPnr(), searcher.agencyGroupId(), searcher.branchGroupId(),
                    searcher.userId(), credentialId, pnr.officeId(), new Timestamp(System.currentTimeMillis()));
        } catch (RuntimeException e) {
            log.error("[ImportPnrService][saveHistory] pnr={} not saved", pnr.supplierPnr(), e);
        }
    }
}
