package com.odeysys.common.bookingdetails.dto;

import static org.assertj.core.api.Assertions.assertThat;

import com.odeysys.common.bookingdetails.dto.BookingDetailsResponse.AgentOrder;
import com.odeysys.common.bookingdetails.dto.BookingDetailsResponse.CostingPayment;
import com.odeysys.common.bookingdetails.dto.BookingDetailsResponse.DocsAndNotes;
import com.odeysys.common.bookingdetails.dto.ItineraryItem.Actions;
import com.odeysys.common.bookingdetails.dto.ItineraryItem.Flight;
import com.odeysys.common.bookingdetails.dto.ItineraryItem.Journey;
import com.odeysys.common.bookingdetails.dto.ItineraryItem.Passenger;
import com.odeysys.common.bookingdetails.dto.ItineraryItem.Segment;
import com.odeysys.common.bookingdetails.dto.ItineraryItem.Warning;
import com.odeysys.common.bookingdetails.dto.ItineraryItem.WarningType;
import com.odeysys.common.bookingdetails.dto.PassengerInfo.BaggageInfo;
import com.odeysys.common.bookingdetails.dto.PassengerInfo.ConfirmPassenger;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Date;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.cfg.EnumFeature;
import tools.jackson.databind.json.JsonMapper;

/** The itinerary JSON must match the legacy names, order, null handling and date format. */
class BookingDetailsResponseJsonTest {

    /** Same settings as {@code JacksonCompatibilityConfig}. */
    private static final JsonMapper JSON = JsonMapper.builder()
            .disable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
            .enable(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
            .disable(EnumFeature.READ_ENUMS_USING_TO_STRING)
            .disable(EnumFeature.WRITE_ENUMS_USING_TO_STRING)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    private static final Date CREATED = new Date(1_734_336_000_000L);

    @Test
    void rootKeepsLegacyOrderWithRenamedPropertiesLast() {
        JsonNode root = JSON.readTree(JSON.writeValueAsString(response()));

        assertThat(names(root)).containsExactly("clientInfo", "itineraryDataList", "costingPaymentList",
                "bookingInProgress", "passengerInfos", "agentOrder", "docsAndNotes");
        assertThat(root.get("clientInfo").isNull()).isTrue();
    }

    @Test
    void agentOrderWritesDatesAsEpochMillisAndHidesEmptyPassCode() {
        JsonNode agentOrder = JSON.readTree(JSON.writeValueAsString(response())).get("agentOrder");

        assertThat(names(agentOrder)).containsExactly("createdByName", "lockHolderName", "orderId", "orderType",
                "lockedStatus", "lockDurationMinutes", "creationTime", "lastLockAquiredBy",
                "lastLockAcquirerUserType", "portalUserHasNotReleasedOrderLock", "agentBookStatus", "contentId",
                "orderCurrency", "branchId", "agencyId", "docURL", "createdBy", "isContentEditable");
        assertThat(agentOrder.get("creationTime").asLong()).isEqualTo(CREATED.getTime());
        assertThat(agentOrder.get("lockDurationMinutes").isNull()).isTrue();
        assertThat(agentOrder.get("isContentEditable").asInt()).isEqualTo(1);
    }

    @Test
    void itineraryItemPutsAutoReissueFirstAndPortalOnlyNullsAreAbsent() {
        JsonNode item = JSON.readTree(JSON.writeValueAsString(response())).get("itineraryDataList").get(0);

        assertThat(names(item)).containsExactly("flightBookingDetails", "refundDetails", "passengerList",
                "flightJourneyList", "actionsDetails");
        JsonNode flight = item.get("flightBookingDetails");
        assertThat(flight.has("bookingType")).isFalse();
        assertThat(flight.has("supplierPaymentMode")).isFalse();
        List<String> flightNames = names(flight);
        assertThat(flightNames.subList(flightNames.size() - 6, flightNames.size())).containsExactly("warnings",
                "bookingDate", "payAfterHoldBooking", "ticketVoidAllowed", "cancelBookAndHoldAllowed",
                "partialRefundAllowed");
        assertThat(flightNames).contains("airlinePNR", "gdsPNR", "isContentEditable");
        assertThat(flight.get("warnings").get(0).get("type").asString()).isEqualTo("warning");
        assertThat(flight.get("lockAcquiredReleasedDate").isNull()).isTrue();
    }

    @Test
    void passengerLeadFlagComesLastWithoutPrefix() {
        JsonNode passenger = JSON.readTree(JSON.writeValueAsString(response()))
                .get("itineraryDataList").get(0).get("passengerList").get(0);

        List<String> names = names(passenger);
        assertThat(names).hasSize(30).endsWith("autoRefundAllowed", "leadPassenger").doesNotContain("isLeadPassenger");
        assertThat(passenger.get("leadPassenger").asBoolean()).isTrue();
    }

    @Test
    void journeyDerivesSectorAndHidesEmptyBundles() {
        JsonNode journey = JSON.readTree(JSON.writeValueAsString(response()))
                .get("itineraryDataList").get(0).get("flightJourneyList").get(0);

        assertThat(names(journey)).containsExactly("origin", "destination", "sector", "bookingClass", "cabinClass",
                "includeCheckInBaggageAllowance", "travelDate", "isReleased", "flightSegmentList");
        assertThat(journey.get("sector").asString()).isEqualTo("DXB To CAI");
        assertThat(journey.get("isReleased").asBoolean()).isFalse();
    }

    @Test
    void segmentDatesAreReadFromDateAndTimeInServerZone() {
        JsonNode segment = JSON.readTree(JSON.writeValueAsString(response()))
                .get("itineraryDataList").get(0).get("flightJourneyList").get(0).get("flightSegmentList").get(0);

        long departure = LocalDateTime.of(2026, 12, 20, 9, 30).atZone(ZoneId.systemDefault()).toInstant()
                .toEpochMilli();
        long arrival = LocalDateTime.of(2026, 12, 20, 11, 0).atZone(ZoneId.systemDefault()).toInstant()
                .toEpochMilli();
        assertThat(segment.get("departureDate").asLong()).isEqualTo(departure);
        assertThat(segment.get("arrivalDate").asLong()).isEqualTo(arrival);
        assertThat(names(segment)).endsWith("arrTime", "arrivalDate", "departureDate");
    }

    @Test
    void segmentDateParsingFollowsLegacyRules() {
        assertThat(Segment.parseDateTime(null, "10:00")).isNull();
        assertThat(Segment.parseDateTime("2026-12-20", null)).isEqualTo(at(2026, 12, 20, 0, 0));
        assertThat(Segment.parseDateTime("2026-12-20", "7")).isEqualTo(at(2026, 12, 20, 7, 0));
        assertThat(Segment.parseDateTime("2026-12-20", "not a time")).isNull();
    }

    @Test
    void actionsKeepBoxedVoidPrefix() {
        JsonNode actions = JSON.readTree(JSON.writeValueAsString(response()))
                .get("itineraryDataList").get(0).get("actionsDetails");

        assertThat(names(actions)).hasSize(16).containsSubsequence("canPayAndBook", "isVoidVisible",
                "isVoidDisabled", "showReleasePnrBtn");
    }

    @Test
    void costingWithoutDataIsCostingInfoNullOnly() {
        JsonNode costing = JSON.readTree(JSON.writeValueAsString(response())).get("costingPaymentList").get(0);

        assertThat(names(costing)).containsExactly("costingInfo");
        assertThat(costing.get("costingInfo").isNull()).isTrue();
    }

    @Test
    void docsAndNotesOmitDispatchOnPortal() {
        JsonNode docs = JSON.readTree(JSON.writeValueAsString(response())).get("docsAndNotes");

        assertThat(names(docs)).containsExactly("documentList", "notesList", "issuedVoucherList");
    }

    @Test
    void passengerInfoKeepsLegacySpellingAndOrder() {
        JsonNode info = JSON.readTree(JSON.writeValueAsString(response())).get("passengerInfos").get(0);

        assertThat(names(info)).containsExactly("bookingRefNo", "passengerInfoList", "passengerSSrSummary",
                "baggageMap");
        assertThat(names(info.get("passengerInfoList").get(0))).containsExactly("passengerType", "title",
                "firstName", "lastName", "isLeadPassenger", "frequentlyFlyerNumber", "flightNoList",
                "passengerSSrList", "paxSegmentList");
        assertThat(names(info.get("baggageMap").get("DXB-CAI").get(0))).containsExactly("originDestination",
                "baggage", "departure", "arrival");
    }

    private static BookingDetailsResponse response() {
        Flight flight = new Flight(7, "ORD1", "BR1", 1, CREATED, "AED", 1, null, 3, "DXB", "CAI", "DXB-CAI", "AB12CD",
                "GDS1", 1, 0, null, 0, null, 0, null, "flydubai", 0, null, 0, false, null, 1, null,
                List.of(new Warning("t", "m", WarningType.WARNING, 0, true)), CREATED, false, true, false, false);
        Passenger passenger = new Passenger(1, "Ali", "Hassan", 30, 11L, 0L, null, null, "EG", null, null, null,
                null, "BR1", null, null, 1, null, 0L, 1, 3, 1, null, null, null, 100.0, true, false, false, true);
        Segment segment = Segment.of(1, 1, "FZ", "DXB", "CAI", "DXB-CAI", 0, "2026-12-20", "T2", "03:30",
                "2026-12-20", "09:30", "T3", "Y", "Economy", "11:00");
        Journey journey = new Journey("DXB", "CAI", "ignored", "Y", 1, "30KG", CREATED, List.of(), false,
                List.of(segment));
        Actions actions = new Actions(true, false, false, false, false, false, false, false, false, true, false,
                false, false, true, false, false);
        ItineraryItem item = new ItineraryItem(List.of(), flight, List.of(), List.of(passenger), List.of(journey),
                actions);
        AgentOrder agentOrder = new AgentOrder("Agent", null, "ORD1", 1, 0, null, CREATED, 0, null, false, 3, 5,
                "AED", "10", "20", "", null, 9, 1);
        Map<String, List<BaggageInfo>> baggage = new LinkedHashMap<>();
        baggage.put("DXB-CAI", List.of(new BaggageInfo("DXB-CAI", "30KG", new ArrayList<>(), true, false)));
        PassengerInfo info = new PassengerInfo("BR1",
                List.of(new ConfirmPassenger(1, 1, "Ali", "Hassan", 1, null, List.of("FZ123"), List.of(),
                        List.of())),
                null, baggage);
        return new BookingDetailsResponse(null, List.of(item), List.of(CostingPayment.empty()), false, List.of(info),
                agentOrder, new DocsAndNotes(null, List.of(), List.of(), List.of()));
    }

    private static Date at(int year, int month, int day, int hour, int minute) {
        return Date.from(LocalDateTime.of(year, month, day, hour, minute).atZone(ZoneId.systemDefault()).toInstant());
    }

    private static List<String> names(JsonNode node) {
        List<String> names = new ArrayList<>();
        Iterator<String> it = node.propertyNames().iterator();
        it.forEachRemaining(names::add);
        return names;
    }
}
