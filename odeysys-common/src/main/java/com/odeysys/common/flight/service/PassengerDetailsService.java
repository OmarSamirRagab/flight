package com.odeysys.common.flight.service;

import com.odeysys.common.flight.client.ndc.NdcSupplierSettings;
import com.odeysys.common.flight.model.ConfirmedFlight;
import com.odeysys.common.flight.model.ConfirmedOfferFlags;
import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.FlightSearchQuery;
import com.odeysys.common.flight.model.PassengerDetails;
import com.odeysys.common.flight.model.SupplierSettings;
import com.odeysys.common.flight.model.TripType;
import com.odeysys.common.flight.repository.PassengerStepRepository;
import com.odeysys.common.flight.repository.PassengerStepRepository.AirportCountry;
import com.odeysys.common.settings.service.SystemSettingService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * The passenger page flags of a confirmed flight: port of legacy {@code PaxDetailsImpl.prePaxDetails} /
 * {@code passengerDetail}, {@code FlightRestService.checkIfInternational} and {@code FlightCommonService.isIqamaAllowed}
 * for the NDC integration suppliers.
 */
@Service
public class PassengerDetailsService {

    static final String PAX_EMAIL_ENTRY_STATUS = "PAX_EMAIL_ENTRY_STATUS";
    /** {@code TT_COUNTRY} id of Egypt (legacy {@code FlightRestService.EGYPT_COUNTRY_ID}). */
    static final int EGYPT_COUNTRY_ID = 67;
    static final String SAUDI_ARABIA_CODE = "SA";
    /** Legacy {@code FlightCommonService.suppliers}: {@code Supplier.FlyNas.getConnectorName()}. */
    static final String FLYNAS = "FlyNas";

    private final NdcSupplierSettings settings;
    private final BookingActionRules actionRules;
    private final PassengerStepRepository repository;
    private final SystemSettingService systemSettings;
    private final Clock clock;

    @Autowired
    public PassengerDetailsService(NdcSupplierSettings settings, BookingActionRules actionRules,
                                   PassengerStepRepository repository, SystemSettingService systemSettings) {
        this(settings, actionRules, repository, systemSettings, Clock.systemDefaultZone());
    }

    PassengerDetailsService(NdcSupplierSettings settings, BookingActionRules actionRules,
                            PassengerStepRepository repository, SystemSettingService systemSettings, Clock clock) {
        this.settings = settings;
        this.actionRules = actionRules;
        this.repository = repository;
        this.systemSettings = systemSettings;
        this.clock = clock;
    }

    /**
     * The agent as legacy read it from the session.
     *
     * @param paymentMethodsAvailable the agency has a payment method for booking (legacy
     *                                {@code financialService.getAvailablePaymentMethods(false)} not empty)
     */
    public record Agent(String agencyCode, String branchCode, String agentId, String branchId, int bookingFrom,
                        String email, String phoneNumber, boolean paymentMethodsAvailable) {
    }

    public PassengerDetails details(ConfirmedFlight flight, Agent agent) {
        FlightOffer offer = flight.offer();
        String vendor = offer.supplierName();
        SupplierSettings supplier = settings.of(vendor);
        ConfirmedOfferFlags flags = flight.flags() == null ? ConfirmedOfferFlags.NONE : flight.flags();
        Map<String, AirportCountry> countries = repository.airportCountries(airports(flight.query()));

        FlightOffer.Segment first = offer.journeys().getFirst().segments().getFirst();
        BookingActionRules.Facts facts = new BookingActionRules.Facts(flight.tripType(),
                offer.journeys().getFirst().platingCarrier(), offer.lcc(), vendor, legCountries(flight.query(),
                countries), first.departure().toLocalDate());
        BookingActionRules.Agent ruleAgent = new BookingActionRules.Agent(agent.agencyCode(), agent.branchCode(),
                agent.agentId(), agent.branchId());
        LocalDateTime now = LocalDateTime.now(clock);

        boolean bookAndHold = bookAndHoldAllowed(supplier, vendor, first, facts, ruleAgent, now);
        boolean directBook = actionRules.allowed(BookingActionRules.Action.BOOK, facts, ruleAgent, now.toLocalDate())
                && agent.paymentMethodsAvailable();
        boolean ndcIntegration = settings.isNdcIntegration(vendor);
        boolean bundle = flags.haveBundles() || supplier.bundle();
        String[] phone = defaultPhone(agent);

        return new PassengerDetails(
                iqamaAllowed(vendor, supplier, flight.query(), countries),
                documentAllowed(flight.query(), countries),
                systemSettings.isActionEnabled(PAX_EMAIL_ENTRY_STATUS),
                flags.offerHasAncillary() && supplier.ancillaryFlow(),
                flags.ancillaryRequired(),
                bundle,
                bundle,
                bookAndHold,
                directBook,
                supplier.seatMap() && flags.offerHasSeat(),
                flags.seatMapRequired(),
                ndcIntegration,
                ndcIntegration && (supplier.ancillaryFlow() || supplier.seatMap()),
                agent.email(),
                phone[0],
                phone[1],
                SupplierValidations.of(vendor));
    }

    /**
     * Whether the agent may hold this flight, computed exactly as the passenger page shows the hold button: the hold
     * booking checks it again on the server (legacy only hid the button).
     */
    public boolean bookAndHoldAllowed(ConfirmedFlight flight, Agent agent) {
        FlightOffer offer = flight.offer();
        String vendor = offer.supplierName();
        Map<String, AirportCountry> countries = repository.airportCountries(airports(flight.query()));
        FlightOffer.Segment first = offer.journeys().getFirst().segments().getFirst();
        BookingActionRules.Facts facts = new BookingActionRules.Facts(flight.tripType(),
                offer.journeys().getFirst().platingCarrier(), offer.lcc(), vendor, legCountries(flight.query(),
                countries), first.departure().toLocalDate());
        BookingActionRules.Agent ruleAgent = new BookingActionRules.Agent(agent.agencyCode(), agent.branchCode(),
                agent.agentId(), agent.branchId());
        return bookAndHoldAllowed(settings.of(vendor), vendor, first, facts, ruleAgent, LocalDateTime.now(clock));
    }

    /** Legacy evaluated the airline rules only when the earlier conditions held. */
    private boolean bookAndHoldAllowed(SupplierSettings supplier, String vendor, FlightOffer.Segment first,
                                       BookingActionRules.Facts facts, BookingActionRules.Agent ruleAgent,
                                       LocalDateTime now) {
        return supplier.bookAndHold()
                && moreThan1DayBeforeDeparture(first.operatingCarrier(), vendor, first.departure(), now)
                && actionRules.allowed(BookingActionRules.Action.HOLD, facts, ruleAgent, now.toLocalDate());
    }

    /**
     * Legacy {@code PaxDetailsImpl.moreThan1DayBeforeDeparture}: whole hours until departure (server time, as legacy)
     * above 24, above 48 for EgyptAir or Nile Air sold through Galileo or Sabre. Legacy matched the carrier name
     * ({@code Egyptair}, {@code Nile Air}); NDC offers carry codes and never have those vendors, so for them it is
     * always the 24-hour rule.
     */
    static boolean moreThan1DayBeforeDeparture(String carrierName, String serviceVendor, LocalDateTime departure,
                                               LocalDateTime now) {
        long hours = Duration.between(now, departure).toHours();
        if (carrierName != null && ("Egyptair".equalsIgnoreCase(carrierName) || "Nile Air".equalsIgnoreCase(carrierName))
                && ("Galileo".equalsIgnoreCase(serviceVendor) || "Sabre".equalsIgnoreCase(serviceVendor))) {
            return hours > 48;
        }
        return hours > 24;
    }

    /**
     * Legacy {@code checkIfInternational} (passports and other travel documents asked): a leg between two countries,
     * or inside one country other than Egypt; a round trip looks at its first leg only. Implemented as intended:
     * legacy compared the {@code Integer} country ids with {@code !=} (identity, so ids above 127 looked different)
     * and kept the answer in a field shared by all requests.
     */
    static boolean documentAllowed(FlightSearchQuery query, Map<String, AirportCountry> countries) {
        List<FlightSearchQuery.Leg> legs = query.tripType() == TripType.ROUND_TRIP
                ? query.legs().subList(0, Math.min(1, query.legs().size())) : query.legs();
        for (FlightSearchQuery.Leg leg : legs) {
            Integer origin = countryId(countries, leg.origin());
            Integer destination = countryId(countries, leg.destination());
            if (!Objects.equals(origin, destination)) {
                return true;
            }
            if (origin != null && origin != EGYPT_COUNTRY_ID) {
                return true;
            }
        }
        return false;
    }

    /**
     * Legacy {@code isIqamaAllowed}: FlyNas, or a supplier whose settings allow the iqama, on a trip inside Saudi
     * Arabia (multi-city: every leg; otherwise the first leg).
     */
    static boolean iqamaAllowed(String vendor, SupplierSettings supplier, FlightSearchQuery query,
                                Map<String, AirportCountry> countries) {
        if (!FLYNAS.equals(vendor) && !supplier.iqama()) {
            return false;
        }
        List<FlightSearchQuery.Leg> legs = query.tripType() == TripType.MULTI_CITY
                ? query.legs() : query.legs().subList(0, Math.min(1, query.legs().size()));
        return !legs.isEmpty() && legs.stream().allMatch(leg -> SAUDI_ARABIA_CODE.equalsIgnoreCase(
                countryCode(countries, leg.origin())) && SAUDI_ARABIA_CODE.equalsIgnoreCase(
                countryCode(countries, leg.destination())));
    }

    /**
     * Legacy {@code setDefaultUserInfo}: the session phone when the agent books from the portal ({@code bookingFrom}
     * 1), else the organization's; split on the last {@code -} into number and code. A missing phone gives none
     * (legacy failed with a 500).
     */
    String[] defaultPhone(Agent agent) {
        String phone;
        if (agent.bookingFrom() == 1) {
            phone = agent.phoneNumber();
        } else {
            String organization = agent.agencyCode() == null ? agent.branchCode() : agent.agencyCode();
            phone = organization == null ? null : repository.findOrganizationPhone(organization).orElse(null);
        }
        return splitPhone(phone);
    }

    /** Legacy {@code splitPhone} with {@code String.split} semantics (trailing empty parts dropped). */
    static String[] splitPhone(String phone) {
        if (phone == null) {
            return new String[]{null, ""};
        }
        if (!phone.contains("-")) {
            return new String[]{phone, ""};
        }
        String[] parts = phone.split("-");
        if (parts.length == 0) {
            return new String[]{phone, ""};
        }
        String number = parts[parts.length - 1];
        String code = String.join("-", java.util.Arrays.copyOf(parts, parts.length - 1));
        return new String[]{number.isEmpty() ? phone : number, code};
    }

    private static List<BookingActionRules.LegCountries> legCountries(FlightSearchQuery query,
                                                                      Map<String, AirportCountry> countries) {
        return query.legs().stream().map(leg -> new BookingActionRules.LegCountries(
                countryId(countries, leg.origin()), countryId(countries, leg.destination()))).toList();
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

    private static Integer countryId(Map<String, AirportCountry> countries, String airport) {
        AirportCountry country = countries.get(airport);
        return country == null ? null : country.countryId();
    }

    private static String countryCode(Map<String, AirportCountry> countries, String airport) {
        AirportCountry country = countries.get(airport);
        return country == null ? null : country.countryCode();
    }
}
