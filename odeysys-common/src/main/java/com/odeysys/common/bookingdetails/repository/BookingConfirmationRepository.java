package com.odeysys.common.bookingdetails.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Read-only SQL of the e-ticket and booking-confirmation pages: what they read besides the rows of
 * {@link BookingDetailsRepository}.
 */
@Repository
@RequiredArgsConstructor
public class BookingConfirmationRepository {

    private final JdbcClient jdbc;

    /**
     * Further {@code TT_TS_FLIGHT_BOOK} columns.
     *
     * @param emailNotification 1: prices are hidden on the e-ticket
     * @param lastTicketingZone {@code LAST_TICKETING_DATE_ZONE}, may be null
     */
    public record BookRow(int emailNotification, double totalFeeNTaxes, double exchangeRate,
            Timestamp lastTicketingDate, Timestamp lastTicketingZone, boolean autoReissue, boolean hasError) {}

    /** Baggage allowances of {@code TT_TS_FB_SEGMENT_DETAIL}. */
    public record AllowanceRow(int segmentNo, String adultCabin, String childCheckIn, String childCabin,
            String infantCheckIn, String infantCabin) {}

    /** The first {@code TT_TS_FB_INVOICE_DETAIL} row of a booking; amounts are 0 when null. */
    public record InvoiceAmounts(String currency, double baseFare, double feeNTaxes, double odeysysMarkup,
            double serviceCharge, double discount, double agencyMarkup, double agentMarkup, double branchMarkup,
            int branchMarkDownFlag, double agencyInvoiceAmount) {}

    /** The order's newest {@code TT_TS_TRANSACTION}. */
    public record PaymentRow(int paymentMode, int gatewayId, double paymentAmount, double serviceCharge,
            int paymentStatus) {}

    public record AirportName(String airport, String city) {}

    /** {@code TT_TS_FB_FLIGHTS_LEG_DETAIL.EQUIPMENT_TYPE}. */
    public record EquipmentRow(int segmentRefNo, int legOrder, String equipment) {}

    public Optional<BookRow> book(int bookId) {
        return jdbc.sql("""
                        SELECT EMAIL_NOTIFICATION, TOTAL_FEE_N_TAXES, CURR_EXCHANGE_RATE, LAST_TICKETING_DATE,
                               LAST_TICKETING_DATE_ZONE, IS_AUTO_REISSUE,
                               EXISTS (SELECT 1 FROM TT_TS_FB_ERROR_DETAILS E WHERE E.ID = B.ID)
                        FROM TT_TS_FLIGHT_BOOK B WHERE B.ID = ?""")
                .param(bookId)
                .query((rs, i) -> new BookRow(rs.getInt(1), rs.getDouble(2), rs.getDouble(3), rs.getTimestamp(4),
                        rs.getTimestamp(5), rs.getBoolean(6), rs.getBoolean(7)))
                .optional();
    }

    public List<AllowanceRow> allowances(int bookId) {
        return jdbc.sql("""
                        SELECT SEGMENT_NO, ADULT_CABIN_BAGGAGE_ALLOWANCE, CHILD_INCL_CHECKIN_BAG_ALLOWANCE,
                               CHILD_CABIN_BAGGAGE_ALLOWANCE, INFANT_INCL_CHECKIN_BAG_ALLOWANCE,
                               INFANT_CABIN_BAGGAGE_ALLOWANCE
                        FROM TT_TS_FB_SEGMENT_DETAIL WHERE ID = ? ORDER BY SEGMENT_NO""")
                .param(bookId)
                .query((rs, i) -> new AllowanceRow(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getString(5), rs.getString(6)))
                .list();
    }

    public List<EquipmentRow> equipment(int bookId) {
        return jdbc.sql("""
                        SELECT SEGMENT_REF_NO, LEG_ORDER, EQUIPMENT_TYPE FROM TT_TS_FB_FLIGHTS_LEG_DETAIL
                        WHERE ID = ? ORDER BY SEGMENT_REF_NO, LEG_ORDER""")
                .param(bookId)
                .query((rs, i) -> new EquipmentRow(rs.getInt(1), rs.getInt(2), rs.getString(3)))
                .list();
    }

    public Optional<InvoiceAmounts> invoice(int bookId) {
        return jdbc.sql("""
                        SELECT CURRENCY, BASE_FARE, FEE_N_TAXES, ODEYSYS_MARKUP, ODEYSYS_SERVICE_CHARGE,
                               ODEYSYS_DISCOUNT, ODEYSYS_AGENCY_MARKUP, ODEYSYS_AGENT_ONFLY_MARKUP,
                               BRANCH_ONFLY_MARKUP, TT_BRANCH_ONFLY_MARKDOWN, AGENCY_INVOICE_AMT
                        FROM TT_TS_FB_INVOICE_DETAIL WHERE ID = ?
                        ORDER BY FB_BOOKING_REF_NO, VENDOR_SEQ LIMIT 1""")
                .param(bookId)
                .query((rs, i) -> new InvoiceAmounts(rs.getString(1), rs.getDouble(2), rs.getDouble(3),
                        rs.getDouble(4), rs.getDouble(5), rs.getDouble(6), rs.getDouble(7), rs.getDouble(8),
                        rs.getDouble(9), rs.getInt(10), rs.getDouble(11)))
                .optional();
    }

    public Optional<PaymentRow> newestPayment(String orderId) {
        return jdbc.sql("""
                        SELECT PAYMENT_MODE, PAYMENT_GATEWAY_ID, PG_PAYMENT_AMOUNT, PG_SERVICE_CHARGE,
                               CURRENT_PAYMENT_STATUS
                        FROM TT_TS_TRANSACTION WHERE ORDER_ID = ? ORDER BY CREATION_TIME DESC, ID DESC LIMIT 1""")
                .param(orderId)
                .query((rs, i) -> new PaymentRow(rs.getInt(1), rs.getInt(2), rs.getDouble(3), rs.getDouble(4),
                        rs.getInt(5)))
                .optional();
    }

    /** Legacy {@code EXISTS_ANCILLARIES_ON_AUTO_REISSUED_BOOKING}: the replaced booking had booked extras. */
    public boolean hadExtrasBeforeReissue(String newBookingRef) {
        return !jdbc.sql("""
                        SELECT 1 FROM TT_TS_REISSUE_BOOKING_HISTORY RH
                        JOIN TT_TS_FLIGHT_BOOK FB ON FB.FB_BOOKING_REF_NO = RH.OLD_BOOKING_REF
                        JOIN TT_TS_FB_PASSENGER_SSR SSR ON SSR.ID = FB.ID
                        WHERE RH.NEW_BOOKING_REF = ? AND RH.REISSUE_TYPE = 1 AND SSR.BOOKING_STATUS IN (2, 7)
                        LIMIT 1""")
                .param(newBookingRef)
                .query((rs, i) -> 1)
                .list().isEmpty();
    }

    /** The friendly text of the booking's first logged supplier error, else the supplier's own; "" when blank. */
    public Optional<String> supplierError(String bookingRef) {
        return jdbc.sql("""
                        SELECT COALESCE(F.FRIENDLY_MESSAGE, L.ERROR_MSG, '') FROM LOG_REQUESTS_ERROR L
                        LEFT JOIN FAILURE_MESSAGES F ON F.ID = L.FAILURE_MESSAGES_ID
                        WHERE L.FB_BOOKING_REF_NO = ? ORDER BY L.ID LIMIT 1""")
                .param(bookingRef)
                .query(String.class)
                .optional();
    }

    /** Name of the organization's first contact. */
    public Optional<String> contactName(String organizationId) {
        return jdbc.sql("""
                        SELECT COALESCE(NAME, '') FROM TT_ORG_CONTACTS WHERE ORGANIZATION_ID = ?
                        ORDER BY SEQUENCE LIMIT 1""")
                .param(organizationId)
                .query(String.class)
                .optional();
    }

    /** Phone and e-mail of the organization's first contact, "" when missing. */
    public record Contact(String phone, String email) {}

    public Optional<Contact> contact(String organizationId) {
        return jdbc.sql("""
                        SELECT COALESCE(PHONE, ''), COALESCE(EMAIL, '') FROM TT_ORG_CONTACTS WHERE ORGANIZATION_ID = ?
                        ORDER BY SEQUENCE LIMIT 1""")
                .param(organizationId)
                .query((rs, i) -> new Contact(rs.getString(1), rs.getString(2)))
                .optional();
    }

    /** Legacy {@code FETCH_PROFILE_IMAGE}: path of the organization's logo. */
    public Optional<String> logoPath(String organizationId) {
        return jdbc.sql("""
                        SELECT COALESCE(PATH, '') FROM TT_ORG_DOCUMENTS
                        WHERE ORGANIZATION_ID = ? AND DESCRIPTION = 'LOGO' ORDER BY SEQUENCE LIMIT 1""")
                .param(organizationId)
                .query(String.class)
                .optional();
    }

    /** Legacy {@code GET_TERMS_AND_CONDITIONS}: the newest active flight terms of the country, event and supplier. */
    public Optional<String> flightTerms(int countryId, int eventId, String supplierName) {
        return jdbc.sql("""
                        SELECT COALESCE(T.DESCRIPTION, '') FROM TT_TS_TERM_AND_CONDITION T
                        JOIN TT_TS_TNC_COUNTRY C ON C.TNC_ID = T.TNC_ID
                        JOIN TT_TS_TNC_EVENT E ON E.TNC_ID = T.TNC_ID
                        JOIN TT_TS_TNC_PRODUCT_SUPPLIER P ON P.TNC_ID = T.TNC_ID
                        JOIN TT_TS_SUPPLIER S ON S.SUPPLIER_ID = P.SUPPLIER_ID
                        WHERE T.PRODUCT_ID NOT IN (9, 11, 24) AND T.STATUS = 1 AND T.APPROVAL_STATUS = 1
                              AND C.COUNTRY_ID = ? AND E.TNC_EVENT_ID = ? AND P.PRODUCT_ID = 1 AND S.SUPPLIER_NAME = ?
                        ORDER BY T.LAST_MOD_TIME DESC LIMIT 1""")
                .param(countryId).param(eventId).param(supplierName)
                .query(String.class)
                .optional();
    }

    public Map<String, AirportName> airportNames(Collection<String> codes) {
        Map<String, AirportName> names = new HashMap<>();
        if (!codes.isEmpty()) {
            jdbc.sql("""
                            SELECT A.AIRPORT_CODE, A.AIRPORT_NAME, C.CITY_NAME FROM TT_AIRPORT_DETAILS A
                            LEFT JOIN TT_CITY C ON C.CITY_ID = A.CITY_ID
                            WHERE A.AIRPORT_CODE IN (:codes) ORDER BY A.STATUS DESC, A.AIRPORT_ID""")
                    .param("codes", codes)
                    .query(rs -> {
                        names.putIfAbsent(rs.getString(1), new AirportName(rs.getString(2), rs.getString(3)));
                    });
        }
        return names;
    }

    public Map<String, String> airlineNames(Collection<String> codes) {
        Map<String, String> names = new HashMap<>();
        if (!codes.isEmpty()) {
            jdbc.sql("""
                            SELECT AIRLINE_CODE, AIRLINE_NAME FROM TT_TS_AIRLINES
                            WHERE AIRLINE_CODE IN (:codes) AND STATUS = 1 ORDER BY AIRLINE_NAME, LAST_MOD_TIME DESC""")
                    .param("codes", codes)
                    .query(rs -> {
                        names.putIfAbsent(rs.getString(1), rs.getString(2));
                    });
        }
        return names;
    }
}
