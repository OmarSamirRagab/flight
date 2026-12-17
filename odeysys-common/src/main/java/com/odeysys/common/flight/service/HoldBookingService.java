package com.odeysys.common.flight.service;

import com.odeysys.common.error.exception.BookingFailedException;
import com.odeysys.common.error.legacy.LegacyApiException;
import com.odeysys.common.flight.client.HoldConnector;
import com.odeysys.common.flight.client.ndc.NdcSupplierSettings;
import com.odeysys.common.flight.model.BookingAgent;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.FlightSearchQuery;
import com.odeysys.common.flight.model.HoldBookingRows;
import com.odeysys.common.flight.model.HoldOutcome;
import com.odeysys.common.flight.model.PassengerInput;
import com.odeysys.common.flight.model.SelectedExtras;
import com.odeysys.common.flight.model.SupplierAccount;
import com.odeysys.common.flight.repository.BookingTravellerRepository;
import com.odeysys.common.flight.repository.FlightTokenStore;
import com.odeysys.common.flight.repository.PassengerStepRepository;
import com.odeysys.common.flight.repository.PassengerStepRepository.AirportCountry;
import com.odeysys.common.flight.repository.SupplierAccountRepository;
import com.odeysys.common.settings.service.SystemSettingService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Book-and-hold of a confirmed flight: port of legacy {@code BookAndHoldHelper.preSaveBookAndHold} and
 * {@code BookAndHoldServicePortalImpl.saveBookAndHold} for the NDC integration suppliers.
 * <p>
 * Order as legacy: passengers validated ({@link PassengerValidator}), passenger e-mails replaced by the agent's when
 * passenger e-mail entry is off, the order and booking saved at status 0 ({@link HoldBookingWriter#saveNew}), the
 * supplier asked to hold ({@link HoldConnector}), the answer written ({@link HoldBookingWriter#applyOutcome}) and the
 * flight token deleted. A failed hold answers legacy {@code BookingException}: 409 with the order and booking reference
 * (the order stays, at status 4).
 * <p>
 * Stricter than legacy: the hold is refused when the passenger page would not offer it
 * ({@link PassengerDetailsService#bookAndHoldAllowed}; legacy only hid the button), the flight and its prices come from
 * the server-side token, and the supplier account must still be searchable by the agency.
 * <p>
 * Not ported: booking e-mails (legacy {@code sendBookingMails}), BSP commission (Amadeus/Galileo only), the codes and
 * EMDs the supplier answers for the extras, a previous order ({@code ORDER_ID} session attribute of legacy search
 * booking).
 */
@Slf4j
@Service
public class HoldBookingService {

    /** Legacy {@code BookAndHoldHelper.ALLOWED_VENDORS}, lower case. */
    static final Set<String> ALLOWED_VENDORS = Set.of("airarbiauae", "airarbia", "airarabiaksa", "flyjinnah", "3o",
            "flydubai", "flydubaiuae", "flyegypt", "flyegyptksa", "ethiopia", "aircairo", "aircairouae", "aircairoksa",
            "travelportndc");
    /** Legacy system setting: answer "being processed" instead of "failed" when a booking does not complete. */
    static final String SHOW_BOOKING_UNDER_PROCESS = "SHOW_BOOKING_UNDER_PROCESS";
    static final String MSG_BOOKING_FAILED = "Booking Has been failed!";
    static final String MSG_BOOKING_UNDER_PROCESS = "Your booking is being processed";
    static final String MSG_HOLD_NOT_ALLOWED = "Hold booking is not allowed for the selected flight.";
    static final String MSG_EXTRAS_NOT_SUPPORTED =
            "The selected extra services cannot be booked for this flight. Please remove them and try again.";
    /** Legacy {@code PAX_EMAIL_ENTRY_STATUS}: passengers may have their own e-mail. */
    static final String PAX_EMAIL_ENTRY_STATUS = "PAX_EMAIL_ENTRY_STATUS";

    private static final DateTimeFormatter ID_DATE = DateTimeFormatter.ofPattern("yyMMdd");
    private static final String ID_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    /** What the agent sees after a successful hold (legacy {@code BookAndHoldResponse}). */
    public record Held(String orderId, String bookingRef) {
    }

    private final SupplierAccountRepository accounts;
    private final List<HoldConnector> connectors;
    private final HoldBookingWriter writer;
    private final PassengerDetailsService passengerDetails;
    private final PassengerStepRepository stepRepository;
    private final BookingTravellerRepository travellers;
    private final ExchangeRateService exchangeRates;
    private final NdcSupplierSettings supplierSettings;
    private final SystemSettingService systemSettings;
    private final FlightTokenStore tokenStore;
    private final Clock clock;

    @Autowired
    public HoldBookingService(SupplierAccountRepository accounts, List<HoldConnector> connectors,
                              HoldBookingWriter writer, PassengerDetailsService passengerDetails,
                              PassengerStepRepository stepRepository, BookingTravellerRepository travellers,
                              ExchangeRateService exchangeRates, NdcSupplierSettings supplierSettings,
                              SystemSettingService systemSettings, FlightTokenStore tokenStore) {
        this(accounts, connectors, writer, passengerDetails, stepRepository, travellers, exchangeRates,
                supplierSettings, systemSettings, tokenStore, Clock.systemDefaultZone());
    }

    HoldBookingService(SupplierAccountRepository accounts, List<HoldConnector> connectors, HoldBookingWriter writer,
                       PassengerDetailsService passengerDetails, PassengerStepRepository stepRepository,
                       BookingTravellerRepository travellers, ExchangeRateService exchangeRates,
                       NdcSupplierSettings supplierSettings, SystemSettingService systemSettings,
                       FlightTokenStore tokenStore, Clock clock) {
        this.accounts = accounts;
        this.connectors = List.copyOf(connectors);
        this.writer = writer;
        this.passengerDetails = passengerDetails;
        this.stepRepository = stepRepository;
        this.travellers = travellers;
        this.exchangeRates = exchangeRates;
        this.supplierSettings = supplierSettings;
        this.systemSettings = systemSettings;
        this.tokenStore = tokenStore;
        this.clock = clock;
    }

    /**
     * @param token     the flight token (trimmed) the flight was loaded with, owner-checked
     * @param flight    the flight stored under it
     * @param ruleAgent the agent as the passenger page sees it (hold allowed or not)
     * @param extras    from {@link SelectedExtrasService#forBooking}
     * @param sendEmail legacy {@code sendBookingConfirmationEmail}: the supplier e-mails the booking
     */
    public Held hold(String token, ConfirmedFlight flight, List<PassengerInput> passengers, boolean sendEmail,
                     BookingAgent agent, PassengerDetailsService.Agent ruleAgent, SelectedExtras extras) {
        LocalDateTime now = LocalDateTime.now(clock);
        Map<String, AirportCountry> countries = stepRepository.airportCountries(airports(flight.query()));
        PassengerValidator.validate(flight, passengers, PassengerDetailsService.documentAllowed(flight.query(),
                countries), countries, now.toLocalDate());
        if (!passengerDetails.bookAndHoldAllowed(flight, ruleAgent)) {
            log.warn("[HoldBookingService][hold] agency={} supplier={} hold not allowed", agent.agencyCode(),
                    flight.offer().supplierName());
            throw LegacyApiException.conflict(MSG_HOLD_NOT_ALLOWED);
        }
        SupplierAccount account = accounts.findSearchAccounts(agent.agencyGroupId(), agent.branchGroupId()).stream()
                .filter(a -> a.credentialId() == flight.offer().credentialId()).findFirst()
                .orElseThrow(ConfirmedFlightLoader::gone);
        HoldConnector connector = connectors.stream().filter(c -> c.supports(account)).findFirst()
                .orElseThrow(() -> LegacyApiException.conflict(MSG_HOLD_NOT_ALLOWED));
        if (flight.offer().state() == null) {
            throw LegacyApiException.conflict(MSG_HOLD_NOT_ALLOWED);
        }
        if (!extras.none() && !connector.supportsExtras(account, extras)) {
            throw LegacyApiException.conflict(MSG_EXTRAS_NOT_SUPPORTED);
        }

        String forcedEmail = systemSettings.isActionEnabled(PAX_EMAIL_ENTRY_STATUS) || agent.email() == null
                || agent.email().isEmpty() ? null : agent.email();
        String orderId = HoldBookingRowsBuilder.orderId(agent, randomSuffix(now.toLocalDate()));
        String bookingRef = HoldBookingRowsBuilder.bookingRef(agent.bookingRefPrefix(),
                randomSuffix(now.toLocalDate()));
        FlightOffer offer = flight.offer();
        String currency = offer.price().currency();
        HoldBookingRows rows = HoldBookingRowsBuilder.build(new HoldBookingRowsBuilder.Input(flight, passengers,
                forcedEmail, agent, orderId, bookingRef, sendEmail,
                exchangeRates.rate(currency, "USD", null).orElse(BigDecimal.ZERO),
                exchangeRates.rate(currency, offer.price().supplierCurrency(), null).orElse(BigDecimal.ZERO),
                customerCountryId(passengers), now, extras));
        HoldBookingWriter.SavedHold saved = writer.saveNew(rows, agent, firstTravelDate(offer),
                Timestamp.valueOf(now));

        HoldOutcome outcome;
        try {
            HoldConnector.HoldResult result = connector.hold(account, new HoldConnector.HoldCall(offer.state(),
                    flight.currentResponseIdOrConfirmed(), flight.currentOfferId() != null ? flight.currentOfferId()
                    : flight.confirmedOfferId(), passengers, forcedEmail, sendEmail, agent.correlationId(), extras));
            outcome = outcome(result, offer.supplierName(), now.toLocalDate());
        } catch (RuntimeException e) {
            log.error("[HoldBookingService][hold] booking={} supplier call failed", saved.bookingRef(), e);
            outcome = new HoldOutcome(HoldOutcome.BOOKING_FAILED, false, null, null, null, null, "ERR",
                    "Hold call failed", true);
        }
        record(saved, outcome, account.credentialId(), agent.instanceId(), now);
        tokenStore.delete(token, agent.agencyCode(), agent.userId());

        if (!outcome.onHold()) {
            if (outcome.needsReview()) {
                log.error("[HoldBookingService][hold] booking={} order={} supplier={} outcome unknown ({}): check "
                        + "the airline for a PNR", saved.bookingRef(), saved.orderId(), offer.supplierName(),
                        outcome.errorCode());
            }
            String message = systemSettings.isActionEnabled(SHOW_BOOKING_UNDER_PROCESS) ? MSG_BOOKING_UNDER_PROCESS
                    : MSG_BOOKING_FAILED;
            log.warn("[HoldBookingService][hold] booking={} order={} failed: {} {}", saved.bookingRef(),
                    saved.orderId(), outcome.errorCode(), outcome.errorMessage());
            throw new BookingFailedException(message, saved.orderId(), saved.bookingRef());
        }
        log.info("[HoldBookingService][hold] agency={} supplier={} booking={} order={} pnr={}", agent.agencyCode(),
                offer.supplierName(), saved.bookingRef(), saved.orderId(), outcome.gdsPnr());
        return new Held(saved.orderId(), saved.bookingRef());
    }

    /** {@link HoldBookingWriter#applyOutcome}, else at least the status and the error (never left at status 0). */
    private void record(HoldBookingWriter.SavedHold saved, HoldOutcome outcome, int credentialId, String instanceId,
                        LocalDateTime now) {
        try {
            writer.applyOutcome(saved, outcome, credentialId, instanceId, now);
        } catch (RuntimeException e) {
            log.error("[HoldBookingService][record] booking={} outcome {} not written", saved.bookingRef(),
                    outcome.bookingStatus(), e);
            writer.markStatusOnly(saved, outcome.bookingStatus(),
                    outcome.errorCode() == null ? "ERR" : outcome.errorCode(),
                    outcome.onHold() ? "Hold PNR " + outcome.gdsPnr() + " " + outcome.pnr() + " not fully recorded"
                            : outcome.errorMessage(), now);
        }
    }

    /**
     * Legacy NDC {@code mapResponse} + {@code handleBookingResponse}: an answer is a hold (ticketing on hold, last
     * ticketing date tomorrow) when it has the GDS PNR, or the airline PNR from a vendor allowed to hold.
     */
    HoldOutcome outcome(HoldConnector.HoldResult result, String vendor, LocalDate today) {
        return switch (result.kind()) {
            case ANSWERED -> {
                boolean vendorMatched = vendor != null && (ALLOWED_VENDORS.contains(vendor.toLowerCase(Locale.ROOT))
                        || supplierSettings.of(vendor).bookAndHold());
                boolean held = notEmpty(result.gdsPnr()) || vendorMatched && notEmpty(result.pnr());
                yield held
                        ? new HoldOutcome(HoldOutcome.ON_HOLD, true, result.pnr(), result.gdsPnr(),
                        result.bookingToken(), today.plusDays(1), null, null, false)
                        : new HoldOutcome(HoldOutcome.BOOKING_FAILED, true, result.pnr(), result.gdsPnr(), null, null,
                        "ERR", "No PNR in the hold answer", false);
            }
            case REJECTED, FAILED -> new HoldOutcome(HoldOutcome.BOOKING_FAILED, false, null, null, null, null,
                    result.errorCode(), result.message(), false);
            case UNCERTAIN -> new HoldOutcome(HoldOutcome.BOOKING_FAILED, false, null, null, null, null,
                    result.errorCode(), result.message(), true);
        };
    }

    private String customerCountryId(List<PassengerInput> passengers) {
        if (passengers.isEmpty() || passengers.getFirst().nationality() == null) {
            return null;
        }
        Optional<Integer> id = travellers.findCountryId(passengers.getFirst().nationality());
        return id.map(String::valueOf).orElse(null);
    }

    private static LocalDate firstTravelDate(FlightOffer offer) {
        return offer.journeys().getFirst().segments().getFirst().departure().toLocalDate();
    }

    /** Legacy {@code generateRandomIdsStartWithDate}: {@code yyMMdd} + 6 random letters or digits. */
    static String randomSuffix(LocalDate today) {
        StringBuilder id = new StringBuilder(ID_DATE.format(today));
        for (int i = 0; i < 6; i++) {
            id.append(ID_CHARS.charAt(RANDOM.nextInt(ID_CHARS.length())));
        }
        return id.toString();
    }

    private static boolean notEmpty(String value) {
        return value != null && !value.isEmpty();
    }

    private static Set<String> airports(FlightSearchQuery query) {
        Set<String> codes = new HashSet<>();
        query.legs().forEach(leg -> {
            codes.add(leg.origin());
            codes.add(leg.destination());
        });
        codes.remove(null);
        return codes;
    }
}
