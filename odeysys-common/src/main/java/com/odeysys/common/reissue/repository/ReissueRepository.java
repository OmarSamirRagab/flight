package com.odeysys.common.reissue.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Read-only SQL of the reissue steps. */
@Repository
@RequiredArgsConstructor
public class ReissueRepository {

    private final JdbcClient jdbc;

    /** {@code TT_TS_FLIGHT_BOOK} columns the reissue reads. */
    public record BookRow(int id, String bookingRefNo, String orderId, String agencyId, String branchId,
                          int bookingStatus, int bookingType, String supplierName, int tripType, String currency,
                          String responseOrderId) {}

    /** Legacy {@code getFlightMappedRecord}: the booking by its reference. */
    public Optional<BookRow> book(String bookingRef) {
        return jdbc.sql("""
                        SELECT ID, FB_BOOKING_REF_NO, ORDER_ID, AGENCY_ID, BRANCH_ID, BOOKING_STATUS, BOOKING_TYPE,
                               SUPPLIER_NAME, TRIP_TYPE, CURRENCY, RESPONSEORDERID
                        FROM TT_TS_FLIGHT_BOOK WHERE FB_BOOKING_REF_NO = ? ORDER BY ID LIMIT 1""")
                .param(bookingRef)
                .query((rs, i) -> new BookRow(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getString(5), rs.getInt(6), rs.getInt(7), rs.getString(8), rs.getInt(9), rs.getString(10),
                        rs.getString(11)))
                .optional();
    }

    /** {@code TT_TS_FB_NDC_RESPONSE.NDC_RESPONSE_ID} of the booking, the supplier's booking token. */
    public Optional<String> ndcResponseId(int bookId) {
        return jdbc.sql("SELECT NDC_RESPONSE_ID FROM TT_TS_FB_NDC_RESPONSE WHERE FLIGHT_BOOK_ID = ? ORDER BY ID LIMIT 1")
                .param(bookId)
                .query(String.class)
                .list().stream().filter(Objects::nonNull).findFirst();
    }

    /** One {@code TT_AIRPORT_DETAILS} row with its city and country (legacy {@code AirportModal}). */
    public record AirportRow(String code, String airportName, String cityName, String countryName, Integer cityId,
                             Integer countryId) {}

    /** Airports by upper-case code; the active, most recently changed row wins, as the pricing lookups. */
    public Map<String, AirportRow> airports(Collection<String> codes) {
        Map<String, AirportRow> airports = new HashMap<>();
        if (codes.isEmpty()) {
            return airports;
        }
        jdbc.sql("""
                        SELECT UPPER(a.AIRPORT_CODE), a.AIRPORT_NAME, ci.CITY_NAME, co.COUNTRY_NAME, a.CITY_ID, a.COUNTRY_ID
                        FROM TT_AIRPORT_DETAILS a
                        LEFT JOIN TT_CITY ci ON ci.CITY_ID = a.CITY_ID
                        LEFT JOIN TT_COUNTRY co ON co.COUNTRY_ID = a.COUNTRY_ID
                        WHERE a.AIRPORT_CODE IN (:codes) ORDER BY a.STATUS DESC, a.LAST_MOD_TIME DESC""")
                .param("codes", List.copyOf(codes))
                .query((rs, i) -> {
                    airports.putIfAbsent(rs.getString(1), new AirportRow(rs.getString(1), rs.getString(2),
                            rs.getString(3), rs.getString(4), rs.getObject(5, Integer.class),
                            rs.getObject(6, Integer.class)));
                    return null;
                }).list();
        return airports;
    }

    /** The baggage allowances and plating carrier of one journey ({@code TT_TS_FB_SEGMENT_DETAIL}). */
    public record JourneyExtras(int segmentNo, String adultCheckIn, String childCheckIn, String infantCheckIn,
                                String adultCabin, String childCabin, String infantCabin, String platingCarrier) {}

    public Map<Integer, JourneyExtras> journeyExtras(int bookId) {
        Map<Integer, JourneyExtras> extras = new HashMap<>();
        jdbc.sql("""
                        SELECT SEGMENT_NO, INCL_CHECKIN_BAG_ALLOWANCE, CHILD_INCL_CHECKIN_BAG_ALLOWANCE,
                               INFANT_INCL_CHECKIN_BAG_ALLOWANCE, ADULT_CABIN_BAGGAGE_ALLOWANCE,
                               CHILD_CABIN_BAGGAGE_ALLOWANCE, INFANT_CABIN_BAGGAGE_ALLOWANCE, PLATING_CARRIER
                        FROM TT_TS_FB_SEGMENT_DETAIL WHERE ID = ? ORDER BY SEGMENT_NO""")
                .param(bookId)
                .query((rs, i) -> new JourneyExtras(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getString(5), rs.getString(6), rs.getString(7), rs.getString(8)))
                .list().forEach(row -> extras.putIfAbsent(row.segmentNo(), row));
        return extras;
    }

    /** {@code EQUIPMENT_TYPE} of each leg, by "segmentRefNo-legOrder". */
    public Map<String, String> legEquipment(int bookId) {
        Map<String, String> equipment = new HashMap<>();
        jdbc.sql("SELECT SEGMENT_REF_NO, LEG_ORDER, EQUIPMENT_TYPE FROM TT_TS_FB_FLIGHTS_LEG_DETAIL WHERE ID = ?")
                .param(bookId)
                .query((rs, i) -> {
                    equipment.put(rs.getInt(1) + "-" + rs.getInt(2), rs.getString(3));
                    return null;
                }).list();
        return equipment;
    }

    /** The first invoice's fare type, branch markup, amount billed and currency. */
    public record InvoiceExtras(String fareType, Double branchMarkup, double agentAmountToReceive, String currency) {}

    public Optional<InvoiceExtras> invoiceExtras(int bookId) {
        return jdbc.sql("""
                        SELECT FARE_TYPE, BRANCH_ONFLY_MARKUP, AGENT_AMT_TO_RECEIVE, CURRENCY
                        FROM TT_TS_FB_INVOICE_DETAIL WHERE ID = ? ORDER BY FB_BOOKING_REF_NO, VENDOR_SEQ LIMIT 1""")
                .param(bookId)
                .query((rs, i) -> new InvoiceExtras(rs.getString(1), rs.getObject(2, Double.class), rs.getDouble(3),
                        rs.getString(4)))
                .list().stream().findFirst();
    }

    /** Legacy {@code GET_AGENT_BOOKING_STATUS_FROM_PRODUCT_REF}; empty when there is no order line. */
    public Optional<Integer> agentBookingStatus(String bookingRef) {
        return jdbc.sql("SELECT AGENT_BOOKING_STATUS FROM TT_TS_AGENT_ORDER_PRODUCT_REF WHERE BOOKING_REF_NO = ? LIMIT 1")
                .param(bookingRef)
                .query((rs, i) -> rs.getObject(1, Integer.class))
                .list().stream().filter(Objects::nonNull).findFirst();
    }
}
