package com.odeysys.portal.quotation.service;

import com.odeysys.common.flight.model.FlightOffer;
import com.odeysys.common.flight.model.PaxType;
import com.odeysys.portal.auth.model.PortalSessionUser;
import com.odeysys.portal.flight.repository.FlightLookupRepository.AirportName;
import com.odeysys.portal.flight.service.FlightLookupService;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.text.DecimalFormat;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The quote e-mail body: port of legacy {@code QuotationServiceTemplateParser.handleSendQuote} over the legacy
 * {@code sendQuoteTemplate.html}, fed with the offers the server stored at search time. Per offer: its flight legs,
 * the fare per passenger type, service charge and total, and the baggage of each leg.
 */
@Component
public class QuoteMailRenderer {

    static final String TEMPLATE = "mail/sendQuoteTemplate.html";
    private static final String END_OF_GENERAL_INFO = "<!-- End Of General Info -->";
    private static final String S_FLIGHT = "<!-- sFlight Details-->";
    private static final String E_FLIGHT = "<!-- eFlight Details-->";
    private static final String LEG_START = "<!-- start of leg -->";
    private static final String LEG_END = "<!-- end of leg -->";
    private static final String START_OF_FARE_DETAILS = "<!-- Start of Fare Details -->";
    private static final String END_OF_FARE_DETAILS = "<!-- End of Fare Details -->";
    private static final String START_OF_FARE_HEADER = " <!-- Start Of Fare Header -->";
    private static final String END_OF_FARE_HEADER = " <!-- End Of Fare Header -->";
    private static final String START_OF_FARE_PER_PAX = "<!-- Start Of Fare Per Passenger Type -->";
    private static final String END_OF_FARE_PER_PAX = "<!-- End Of Fare Per Passenger Type -->";
    private static final String START_OF_SERVICE_CHARGE = "<!-- Start Of Service Charge -->";
    private static final String END_OF_SERVICE_CHARGE = "<!-- End Of Service Charge -->";
    private static final String START_OF_TOTAL_FARE = " <!-- Start Of Total Fare -->";
    private static final String END_OF_TOTAL_FARE = " <!-- End OF Total Fare-->";
    private static final String START_OF_BAGGAGE_DETAILS = "<!-- Start Of Baggage Details -->";
    private static final String END_OF_BAGGAGE_DETAILS = "<!-- End Of Baggage Details -->";
    private static final String START_OF_BAGGAGE_CONTENT = "<!-- Start Of Baggage Content -->";
    private static final String END_OF_BAGGAGE_CONTENT = "<!-- End Of Baggage Content -->";
    private static final String EXTRA_BAGGAGE = "<!-- Extra Baggage -->";
    private static final String END_OF_EXTRA_BAGGAGE = "<!-- End Of Extra Baggage -->";
    private static final String DIVIDER = "<div style=\"height:1px;background-color:#ddd;margin:30px 0;\"></div>";
    private static final String END_OF_TABLE = "</table>";
    private static final String END_OF_TEMPLATE = "</div> \n</td>\n    </tr>\n</table>\n\n</body>";
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss");

    /** Legacy vendor lists of {@code handleBaggageDetails}, by database supplier name. */
    private static final Set<String> HAND_BAGGAGE_AS_SENT = Set.of("FlyDubai", "Spice", "Indigo", "AirArbia",
            "AirArabiaEgypt", "FlyJinnah", "3O", "AirArabiaUAE", "AirArbiaUAE", "AirArabiaKSA", "AirIndiaExpress",
            "JazeeraAirways", "JazeeraAirwaysKWI", "JazeeraAirwaysKSA");
    private static final Set<String> HAND_BAGGAGE_FIXED = Set.of("Amadeus", "Galileo");
    private static final Set<String> NO_CHECK_IN_BAGGAGE = Set.of("FlyEgyptKSA", "FlyEgypt", "TravelFusion");

    private final FlightLookupService lookups;
    private final Clock clock;

    @org.springframework.beans.factory.annotation.Autowired
    public QuoteMailRenderer(FlightLookupService lookups) {
        this(lookups, Clock.systemDefaultZone());
    }

    QuoteMailRenderer(FlightLookupService lookups, Clock clock) {
        this.lookups = lookups;
        this.clock = clock;
    }

    /** One quoted offer with the agent's on-the-fly markup of that offer. */
    public record QuotedOffer(FlightOffer offer, BigDecimal agentMarkup) {
    }

    public String render(List<QuotedOffer> offers, PortalSessionUser user, String clientName) {
        String file;
        try {
            file = new ClassPathResource(TEMPLATE).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        StringBuilder html = new StringBuilder(general(file, user, clientName));
        String legTemplate = between(file, LEG_START, LEG_END, false);
        String fareTemplate = between(file, START_OF_FARE_DETAILS, END_OF_FARE_DETAILS, true);
        String flightHeader = between(file, S_FLIGHT, E_FLIGHT, true);
        String baggageTemplate = between(file, START_OF_BAGGAGE_DETAILS, END_OF_BAGGAGE_DETAILS, true);
        String baggageHeader = baggageTemplate.substring(0, baggageTemplate.indexOf(START_OF_BAGGAGE_CONTENT));
        Names names = names(offers);

        for (QuotedOffer quoted : offers) {
            FlightOffer offer = quoted.offer();
            html.append(flightHeader);
            for (FlightOffer.Journey journey : offer.journeys()) {
                StringBuilder legs = new StringBuilder();
                for (FlightOffer.Segment segment : journey.segments()) {
                    legs.append(leg(legTemplate, segment, journey, names)).append("\n");
                }
                html.append(legs);
            }
            fare(html, fareTemplate, quoted, user);
            html.append(baggageHeader);
            for (FlightOffer.Journey journey : offer.journeys()) {
                baggage(html, baggageTemplate, journey, offer.supplierName());
            }
            html.append(baggageTemplate, baggageTemplate.indexOf(EXTRA_BAGGAGE),
                    baggageTemplate.indexOf(END_OF_EXTRA_BAGGAGE));
            html.append(END_OF_TABLE).append(DIVIDER);
            // Legacy linked the full fare rules here (a generated HTML file); not ported, see README.
            html.append(DIVIDER);
        }
        html.append(END_OF_TEMPLATE);
        return html.toString();
    }

    private String general(String file, PortalSessionUser user, String clientName) {
        LocalDate today = LocalDate.now(clock);
        boolean agency = user.getAgencyCode() != null && !user.getAgencyCode().isEmpty();
        return file.substring(0, file.indexOf(END_OF_GENERAL_INFO))
                .replace("todayDate", today.toString())
                .replace("todayTime", LocalTime.now(clock).format(TIME))
                .replace("todayName", today.getDayOfWeek().toString())
                .replace("clientName", String.valueOf(clientName))
                .replace("branchName", String.valueOf(user.getAgencyCode() != null ? user.getAgencyName()
                        : user.getBranchName()))
                .replace("branchMail", String.valueOf(user.getEmail()))
                .replace("branchPhone", String.valueOf(user.getPhoneNumber()))
                .replace("BranchOrUser", agency ? "User" : "Branch");
    }

    private static String between(String file, String start, String end, boolean includeStart) {
        int from = file.indexOf(start) + (includeStart ? 0 : start.length());
        return file.substring(from, file.indexOf(end));
    }

    private static String leg(String template, FlightOffer.Segment segment, FlightOffer.Journey journey, Names names) {
        AirportName from = names.airports().get(segment.origin());
        AirportName to = names.airports().get(segment.destination());
        return template.replace("depCityName", safe(from == null ? null : from.cityName()))
                .replace("depAirportName", safe(from == null ? null : from.airportName()))
                .replace("depTerminalValue", safe(segment.departureTerminal()))
                .replace("arrCityName", safe(to == null ? null : to.cityName()))
                .replace("arrAirportName", safe(to == null ? null : to.airportName()))
                .replace("arrTerminalValue", safe(segment.arrivalTerminal()))
                .replace("airlineValue", safe(names.airline(segment.operatingCarrier())))
                .replace("flightNum", safe(segment.marketingCarrier()) + "-" + safe(segment.marketingFlightNumber()))
                .replace("departureDate", segment.departure().toLocalDate().toString())
                .replace("departureTime", segment.departure().toLocalTime().format(TIME))
                .replace("duration", segment.flightMinutes() / 60 + "h " + segment.flightMinutes() % 60 + "m")
                .replace("arrivalDate", segment.arrival().toLocalDate().toString())
                .replace("arrivalTime", segment.arrival().toLocalTime().format(TIME))
                .replace("cabinClassValue", safe(journey.cabinClass()));
    }

    private void fare(StringBuilder html, String template, QuotedOffer quoted, PortalSessionUser user) {
        FlightOffer offer = quoted.offer();
        int decimals = user.getActualDecimalCount();
        String currency = offer.price().currency();
        FlightOffer.Pricing pricing = offer.pricing();
        double agencyMarkup = pricing == null ? 0 : pricing.agencyMarkup().doubleValue();
        double agentMarkup = quoted.agentMarkup().doubleValue();
        int totalPax = offer.paxFares().stream().mapToInt(FlightOffer.PaxFare::count).sum();

        html.append(template, template.indexOf(START_OF_FARE_HEADER), template.indexOf(END_OF_FARE_HEADER));
        String perPax = template.substring(template.indexOf(START_OF_FARE_PER_PAX), template.indexOf(END_OF_FARE_PER_PAX));
        for (PaxType type : List.of(PaxType.ADT, PaxType.CHD, PaxType.INF)) {
            FlightOffer.PaxFare paxFare = offer.paxFares().stream().filter(p -> p.type() == type).findFirst()
                    .orElse(null);
            if (paxFare == null || paxFare.count() <= 0) {
                continue;
            }
            FlightOffer.PaxCharges charges = pricing == null
                    ? new FlightOffer.PaxCharges(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO)
                    : pricing.of(type);
            // Legacy PaxPriceCalculation: base + markup + the passengers' share of the agency and agent markups.
            double share = totalPax == 0 ? 0 : (agencyMarkup + agentMarkup) / totalPax * paxFare.count();
            double base = paxFare.base().doubleValue() + charges.markup().doubleValue() + share
                    - charges.discount().doubleValue();
            String label = switch (type) {
                case ADT -> "Adt";
                case CHD -> "Chd";
                case INF -> "Inf";
            };
            html.append(perPax.replace("FarePassengerCount", paxFare.count() + " " + label)
                    .replace("baseFareAmt", format(base, decimals))
                    .replace("baseTaxAmt", format(paxFare.taxes().doubleValue(), decimals))
                    .replace("currency", currency));
        }
        double serviceCharge = pricing == null ? 0 : pricing.serviceCharge().doubleValue();
        if (serviceCharge != 0) {
            html.append(template.substring(template.indexOf(START_OF_SERVICE_CHARGE),
                            template.indexOf(END_OF_SERVICE_CHARGE))
                    .replace("ServiceCharges", format(serviceCharge, decimals)).replace("currency", currency));
        }
        double total = offer.sellingTotal().doubleValue() + agentMarkup;
        String totalText = user.getRoundUpStatus() == 0
                ? format(BigDecimal.valueOf(total).setScale(0, RoundingMode.CEILING).doubleValue(), decimals)
                : format(total, decimals);
        html.append(template.substring(template.indexOf(START_OF_TOTAL_FARE), template.indexOf(END_OF_TOTAL_FARE))
                .replace("TotalFareAmt", totalText).replace("currency", currency));
        html.append(END_OF_TABLE);
    }

    private static void baggage(StringBuilder html, String template, FlightOffer.Journey journey, String supplier) {
        String content = template.substring(template.indexOf(START_OF_BAGGAGE_CONTENT),
                template.indexOf(END_OF_BAGGAGE_CONTENT));
        FlightOffer.Baggage adult = journey.fare() == null ? null : journey.fare().baggageOf(PaxType.ADT);
        String carryOn = adult == null ? null : adult.carryOn();
        String checkIn = adult == null ? null : adult.checkIn();
        String hand = "";
        if (supplier != null && HAND_BAGGAGE_AS_SENT.contains(supplier) && carryOn != null && !carryOn.isEmpty()) {
            hand = carryOn;
        } else if (supplier != null && HAND_BAGGAGE_FIXED.contains(supplier)) {
            hand = "5-7 Kg";
        }
        String hold = supplier != null && !NO_CHECK_IN_BAGGAGE.contains(supplier) && checkIn != null ? checkIn : "";
        for (FlightOffer.Segment segment : journey.segments()) {
            html.append(content.replace("fromBaggage", segment.origin()).replace("toBaggage", segment.destination())
                    .replace("cabinAdult", hand).replace("checkInAdult", hold));
        }
    }

    /** Legacy {@code getFormattedFare}: {@code #,##0.} plus one 0 per currency decimal. */
    static String format(double amount, int decimals) {
        return new DecimalFormat("#,##0." + "0".repeat(Math.max(decimals, 0))).format(amount);
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private record Names(Map<String, AirportName> airports, Map<String, String> airlines) {
        String airline(String code) {
            return code == null ? null : airlines.getOrDefault(code, code);
        }
    }

    private Names names(List<QuotedOffer> offers) {
        Set<String> airports = new HashSet<>();
        Set<String> airlines = new HashSet<>();
        for (QuotedOffer quoted : offers) {
            for (FlightOffer.Journey journey : quoted.offer().journeys()) {
                for (FlightOffer.Segment segment : journey.segments()) {
                    airports.add(segment.origin());
                    airports.add(segment.destination());
                    if (segment.operatingCarrier() != null) {
                        airlines.add(segment.operatingCarrier());
                    }
                }
            }
        }
        return new Names(lookups.airportNames(new ArrayList<>(airports)),
                lookups.airlineNames(new ArrayList<>(airlines)));
    }
}
