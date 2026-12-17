package com.odeysys.common.flight.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * SQL of a held flight booking as pay after hold reads it (legacy {@code MyBookingService.getFlightBookingBean}): the
 * booking with its order, segments, legs, passengers and invoice, and the fare columns the payment updates.
 */
@Repository
@RequiredArgsConstructor
public class HeldBookingRepository {

    private final JdbcClient jdbc;

    /** {@code TT_TS_FLIGHT_BOOK} with its order and first invoice; amounts in the agency currency. */
    public record Book(long id, String bookingRef, String orderId, long orderPk, String orderAgency, int status,
                       int tripType, String supplierName, String currency, String supplierCurrency, BigDecimal rate,
                       BigDecimal base, BigDecimal taxes, BigDecimal total, BigDecimal odeysysFare,
                       BigDecimal markup, BigDecimal discount, BigDecimal serviceCharge, BigDecimal agencyMarkup,
                       BigDecimal agentMarkup, LocalDateTime lastTicketingDate, String responseOrderId,
                       String ndcResponseId, boolean emailNotification, boolean multiCarrier, boolean baggageFareOnly,
                       int searchPccId, int ticketingPccId, BigDecimal supplierTotal, String fareType, int createdBy) {
    }

    /** {@code TT_TS_FB_SEGMENT_DETAIL}: one journey; fares are for all passengers of the type. */
    public record Segment(int no, String origin, String destination, LocalDateTime travelDate, int cabinClass,
                          String platingCarrier, String marketingCarrier, String operatingCarrier, String airlinePnr,
                          String spPnr, int vendorType, BigDecimal adultBase, BigDecimal adultTax,
                          BigDecimal childBase, BigDecimal childTax, BigDecimal infantBase, BigDecimal infantTax) {
    }

    public record Leg(int segmentNo, int order, String origin, String destination, String departureDate,
                      String departureTime, String arrivalDate, String arrivalTime, String airline, String flightNo,
                      String departureTerminal, String arrivalTerminal, String duration, String equipment,
                      String bookingClass, String cabinClass) {
    }

    /** @param type 0 adult, 1 child, 2 infant */
    public record Passenger(int no, int type, String firstName, String lastName, boolean lead) {
    }

    public Optional<Book> findBook(long flightBookId) {
        return jdbc.sql("""
                        SELECT b.ID, b.FB_BOOKING_REF_NO, b.ORDER_ID, o.ID, o.AGENCY_ID, b.BOOKING_STATUS, b.TRIP_TYPE,
                               b.SUPPLIER_NAME, b.CURRENCY, b.SUPPLIER_CURRENCY, b.CURR_EXCHANGE_RATE,
                               b.TOTAL_BASE_FARE, b.TOTAL_FEE_N_TAXES, b.TOTAL_FLIGHT_FARE, b.TOTAL_ODEYSYS_FARE,
                               b.TOTAL_ODEYSYS_MARKUP, b.TOTAL_ODEYSYS_DISCOUNT, b.TOTAL_ODEYSYS_SERVICE_CHARGE,
                               b.TOTAL_ODEYSYS_AGENCY_MARKUP, b.TOTAL_ODEYSYS_AGENT_ONFLY_MARKUP, b.LAST_TICKETING_DATE,
                               b.RESPONSEORDERID, n.NDC_RESPONSE_ID, b.EMAIL_NOTIFICATION, b.IS_MULTICARRIER,
                               b.ONLY_BAGGAGE_FARE, i.SEARCH_PCC_ID, i.TICKETING_PCC_ID, i.FLIGHT_FARE, i.FARE_TYPE,
                               b.CREATED_BY
                        FROM TT_TS_FLIGHT_BOOK b
                        JOIN TT_TS_AGENT_ORDER o ON o.ORDER_ID = b.ORDER_ID
                        LEFT JOIN TT_TS_FB_INVOICE_DETAIL i ON i.ID = b.ID AND i.VENDOR_SEQ = 1
                        LEFT JOIN TT_TS_FB_NDC_RESPONSE n ON n.FLIGHT_BOOK_ID = b.ID
                        WHERE b.ID = ?""")
                .param(flightBookId)
                .query((rs, i) -> {
                    Timestamp ltd = rs.getTimestamp(21);
                    return new Book(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getLong(4), rs.getString(5),
                            rs.getInt(6), rs.getInt(7), rs.getString(8), rs.getString(9), rs.getString(10),
                            nz(rs.getBigDecimal(11)), nz(rs.getBigDecimal(12)), nz(rs.getBigDecimal(13)),
                            nz(rs.getBigDecimal(14)), nz(rs.getBigDecimal(15)), nz(rs.getBigDecimal(16)),
                            nz(rs.getBigDecimal(17)), nz(rs.getBigDecimal(18)), nz(rs.getBigDecimal(19)),
                            nz(rs.getBigDecimal(20)), ltd == null ? null : ltd.toLocalDateTime(), rs.getString(22),
                            rs.getString(23), rs.getInt(24) == 1, rs.getInt(25) == 1, rs.getInt(26) == 1,
                            rs.getInt(27), rs.getInt(28), nz(rs.getBigDecimal(29)), rs.getString(30), rs.getInt(31));
                })
                .list().stream().findFirst();
    }

    /**
     * What the extras of the booking cost, agency currency. Type 4 (bundle fare charge) is part of the fare. The amounts
     * are single-precision columns, so each is taken at two decimals.
     */
    public BigDecimal findExtrasTotal(long flightBookId) {
        return jdbc.sql("""
                        SELECT COALESCE(SUM(CAST(SSR_AMOUNT AS DECIMAL(12, 2))), 0) FROM TT_TS_FB_PASSENGER_SSR
                        WHERE ID = ? AND SSR_TYPE <> 4""")
                .param(flightBookId).query(BigDecimal.class).single();
    }

    public List<Segment> findSegments(long flightBookId) {
        return jdbc.sql("""
                        SELECT SEGMENT_NO, ORIGIN, DESTINATION, TRAVEL_DATE, CABIN_CLASS, PLATING_CARRIER,
                               MARKETING_CARRIER, OPERATING_CARRIER, AIRLINE_PNR, SP_PNR, VENDOR_TYPE, ADULT_BASE_FARE,
                               ADULT_FEE_N_TAXES, CHILD_BASE_FARE, CHILD_FEE_N_TAXES, INFANT_BASE_FARE,
                               INFANT_FEE_N_TAXES
                        FROM TT_TS_FB_SEGMENT_DETAIL WHERE ID = ? ORDER BY SEGMENT_NO""")
                .param(flightBookId)
                .query((rs, i) -> {
                    Timestamp travel = rs.getTimestamp(4);
                    return new Segment(rs.getInt(1), trim(rs.getString(2)), trim(rs.getString(3)),
                            travel == null ? null : travel.toLocalDateTime(), rs.getInt(5), rs.getString(6),
                            rs.getString(7), rs.getString(8), rs.getString(9), rs.getString(10), rs.getInt(11),
                            nz(rs.getBigDecimal(12)), nz(rs.getBigDecimal(13)), nz(rs.getBigDecimal(14)),
                            nz(rs.getBigDecimal(15)), nz(rs.getBigDecimal(16)), nz(rs.getBigDecimal(17)));
                })
                .list();
    }

    public List<Leg> findLegs(long flightBookId) {
        return jdbc.sql("""
                        SELECT SEGMENT_REF_NO, LEG_ORDER, ORIGIN, DESTINATION, DEPT_DATE, DEPT_TIME, ARR_DATE, ARR_TIME,
                               AIRLINE_CODE, FLIGHT_NO, DEPT_TERMINAL, ARRIVAL_TERMINAL, FLIGHT_DURATION, EQUIPMENT_TYPE,
                               BOOKING_CLASS, CABIN_CLASS
                        FROM TT_TS_FB_FLIGHTS_LEG_DETAIL WHERE ID = ? ORDER BY SEGMENT_REF_NO, LEG_ORDER""")
                .param(flightBookId)
                .query((rs, i) -> new Leg(rs.getInt(1), rs.getInt(2), trim(rs.getString(3)), trim(rs.getString(4)),
                        rs.getString(5), rs.getString(6), rs.getString(7), rs.getString(8), rs.getString(9),
                        rs.getString(10), rs.getString(11), rs.getString(12), rs.getString(13), rs.getString(14),
                        rs.getString(15), rs.getString(16)))
                .list();
    }

    public List<Passenger> findPassengers(long flightBookId) {
        return jdbc.sql("""
                        SELECT PASSENGER_NO, PASSENGER_TYPE, FIRST_NAME, LAST_NAME, LEAD_PASSENGER
                        FROM TT_TS_FB_PASSENGER_DETAIL WHERE ID = ? ORDER BY PASSENGER_NO""")
                .param(flightBookId)
                .query((rs, i) -> new Passenger(rs.getInt(1), rs.getInt(2), rs.getString(3), rs.getString(4),
                        rs.getInt(5) == 1))
                .list();
    }

    /**
     * The booking's prices after the re-pricing (legacy {@code updateBookingFareRecords}), only while on hold.
     *
     * @param odeysysFare without extras; the agent and invoice amounts have them
     */
    public record Fares(BigDecimal odeysysFare, BigDecimal markup, BigDecimal discount, BigDecimal serviceCharge,
                        BigDecimal agencyMarkup, BigDecimal agentMarkup, BigDecimal agentAmount,
                        BigDecimal invoiceAmount, BigDecimal extras) {
    }

    public int updateFares(long flightBookId, Fares fares, int userId, Timestamp now) {
        int updated = jdbc.sql("""
                        UPDATE TT_TS_FLIGHT_BOOK SET TOTAL_ODEYSYS_FARE = ?, TOTAL_ODEYSYS_MARKUP = ?,
                            TOTAL_ODEYSYS_DISCOUNT = ?, TOTAL_ODEYSYS_SERVICE_CHARGE = ?,
                            TOTAL_ODEYSYS_AGENCY_MARKUP = ?, TOTAL_ODEYSYS_AGENT_ONFLY_MARKUP = ?,
                            TOTAL_AGENT_AMT_TO_RECEIVE = ?, TOTAL_AGENCY_INVOICE_AMT = ?, LAST_UPDATED_BY = ?,
                            LAST_MOD_TIME = ?
                        WHERE ID = ? AND BOOKING_STATUS = 3""")
                .params(fares.odeysysFare(), fares.markup(), fares.discount(), fares.serviceCharge(),
                        fares.agencyMarkup(), fares.agentMarkup(), fares.agentAmount(), fares.invoiceAmount(), userId,
                        now, flightBookId)
                .update();
        if (updated == 1) {
            jdbc.sql("""
                            UPDATE TT_TS_FB_INVOICE_DETAIL SET ODEYSYS_FARE = ?, ODEYSYS_MARKUP = ?, ODEYSYS_DISCOUNT = ?,
                                ODEYSYS_SERVICE_CHARGE = ?, ODEYSYS_AGENCY_MARKUP = ?, ODEYSYS_AGENT_ONFLY_MARKUP = ?,
                                AGENT_AMT_TO_RECEIVE = ?, AGENCY_INVOICE_AMT = ?, LAST_UPDATED_BY = ?, LAST_MOD_TIME = ?
                            WHERE ID = ?""")
                    .params(fares.odeysysFare().add(fares.extras()), fares.markup(), fares.discount(), fares.serviceCharge(),
                            fares.agencyMarkup(), fares.agentMarkup(), fares.agentAmount(), fares.invoiceAmount(),
                            userId, now, flightBookId)
                    .update();
        }
        return updated;
    }

    /**
     * Locks the booking and its order until the end of the transaction and reads the order's agency: whoever pays a
     * held booking (its agency, or the agency it is transferred to) goes one at a time.
     */
    public Optional<String> lockOrderAgency(long flightBookId) {
        return jdbc.sql("""
                        SELECT o.AGENCY_ID FROM TT_TS_FLIGHT_BOOK b
                        JOIN TT_TS_AGENT_ORDER o ON o.ORDER_ID = b.ORDER_ID
                        WHERE b.ID = ? FOR UPDATE""")
                .param(flightBookId).query(String.class).optional();
    }

    /**
     * Legacy {@code updateTransferPnrRequestByBookingRef(CANCELLED)} when the owner pays its held booking: a pending
     * transfer of it ends. @return rows changed
     */
    public int cancelPendingTransfers(String bookingRef, int userId, Timestamp now) {
        return jdbc.sql("""
                        UPDATE TT_TS_TRANSFER_PNR_REQUEST SET TRANSFER_PNR_REQUEST_STATUS = 3, LAST_MOD_TIME = ?,
                            LAST_UPDATED_BY = ?
                        WHERE FB_BOOKING_REF_NO = ? AND TRANSFER_PNR_REQUEST_STATUS = 0""")
                .params(now, userId, bookingRef).update();
    }

    private static BigDecimal nz(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private static String trim(String value) {
        return value == null ? null : value.trim();
    }
}
