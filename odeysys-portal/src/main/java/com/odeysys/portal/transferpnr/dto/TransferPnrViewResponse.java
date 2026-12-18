package com.odeysys.portal.transferpnr.dto;

import com.odeysys.common.bookingdetails.dto.PassengerInfo;
import com.odeysys.common.flight.offer.Money;
import com.odeysys.common.flight.offer.OffersResponse;

/** Legacy {@code TransferPnrViewDto}. */
public record TransferPnrViewResponse(OffersResponse flightResponse, boolean requestOwner, String flightToken,
                                      String fromAgency, String toAgency, String transferDate, Money totalPrice,
                                      PassengerInfo passengerInfo) {
}
