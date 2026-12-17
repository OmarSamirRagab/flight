package com.odeysys.common.reissue;

/** The reissue flow's messages, word for word legacy {@code ReissueMessages}. */
public final class ReissueMessages {

    public static final String BOOKING_NOT_FOUND = "No flight booking exists with this booking reference.";
    public static final String BOOKING_LOCKED_BY_ANOTHER_USER =
            "This booking is currently being processed by another user.";
    public static final String REISSUE_IN_PROGRESS =
            "This reissue is being completed, wait for the result before trying again.";
    public static final String HELD_OFFER_EXPIRED = "This reissue offer has expired, select the offer again.";
    public static final String SEARCH_RESULTS_EXPIRED = "These search results have expired, search again.";
    public static final String HELD_OFFER_INVALID =
            "This reissue offer does not belong to this booking, select the offer again.";
    public static final String OFFER_NO_LONGER_AVAILABLE = "This flight is no longer available, select another offer.";
    public static final String OFFER_INCOMPLETE =
            "The airline did not return the full trip or the price for this offer, so it can't be booked online. "
                    + "Select another offer.";
    public static final String NOTICE_CHANGED_JOURNEYS_ONLY =
            "These results show only the journeys you are changing. The full trip, with the journeys you keep, "
                    + "is checked at fare confirmation.";
    public static final String NOTICE_AMOUNT_NOT_SHOWN =
            "The amount to pay is not shown in these results. It is checked at fare confirmation.";
    public static final String NO_ROUTE_ENTRY = "Select at least one journey to reissue.";
    public static final String UNKNOWN_JOURNEY_SEQUENCE_FORMAT = "Journey sequence %s does not belong to this booking.";
    public static final String UNKNOWN_PASSENGER_SEQUENCE_FORMAT =
            "Passenger sequence %s does not belong to this booking.";
    public static final String ALL_JOURNEYS_REQUIRED =
            "This supplier reissues the whole itinerary: provide new criteria for every journey of the booking.";
    public static final String ALL_PASSENGERS_REQUIRED = "All ticketed passengers must be included in the reissue: "
            + "reissuing a subset of passengers is not available.";
    public static final String DUPLICATE_JOURNEY_SEQUENCE_FORMAT =
            "Journey sequence %s appears more than once in the request.";
    public static final String INVALID_DATE_FORMAT_FORMAT =
            "The travel date for journey %s must be in dd-MM-yyyy format.";
    public static final String DATE_IN_THE_PAST_FORMAT = "The travel date for journey %s is in the past.";
    public static final String ORIGIN_REQUIRED_FORMAT = "The origin airport is required for journey %s.";
    public static final String DESTINATION_REQUIRED_FORMAT = "The destination airport is required for journey %s.";
    public static final String CACHE_OFFER_CARDINALITY = "Send exactly one selected offer to cache-offer.";
    public static final String SEARCH_METADATA_REQUIRED =
            "Check eligibility for this booking before searching for reissue offers.";
    public static final String INVALID_SEARCH_METADATA =
            "This reissue search is no longer valid, check eligibility again.";
    public static final String NOT_SUPPORTED_FOR_SUPPLIER = "Auto reissue is not supported for this supplier.";
    public static final String SUPPLIER_SAYS_NOT_ELIGIBLE = "The supplier will not reissue this ticket.";
    public static final String NO_EXCHANGE_OPTIONS = "The supplier has no reissue offers for these criteria.";
    public static final String NO_USABLE_OFFERS =
            "The supplier's reissue offers for these criteria can't be booked online.";
    public static final String TOO_MANY_CHANGED_JOURNEYS_FORMAT =
            "At most %d journeys can be changed in one reissue, %d were selected.";
    public static final String INVALID_JOURNEY_SEQUENCE_FORMAT = "Journey sequence %s is not valid.";
    public static final String SAME_ORIGIN_AND_DESTINATION_FORMAT =
            "Journey %d cannot depart from and arrive at the same airport (%s).";
    public static final String DATES_OUT_OF_ORDER_FORMAT = "Journey %d cannot depart before journey %d.";
    public static final String SUPPLIER_CALL_FAILED =
            "The supplier could not be reached for this reissue, please try again.";
    public static final String NO_SUPPLIER_LOCATOR = "This booking has no PNR to reissue against.";
    public static final String NO_SUPPLIER_CREDENTIAL_FOR_ORGANISATION =
            "No credential for this booking is assigned to your organisation.";
    public static final String NO_JOURNEY_STATE_TO_REPRICE =
            "This reissue quote can no longer be re-verified, please search again.";

    /** Legacy {@code CoreServiceOperation} texts for a failed core-services call. */
    public static final String CORE_GENERIC_ERROR = "The supplier could not complete this request. Check the booking "
            + "before trying again, or contact your administrator.";
    public static final String CORE_TIMEOUT = "The supplier did not answer in time.";
    public static final String CORE_NOT_CONFIGURED = "This supplier is not set up correctly. Contact your administrator.";

    private ReissueMessages() {
    }
}
