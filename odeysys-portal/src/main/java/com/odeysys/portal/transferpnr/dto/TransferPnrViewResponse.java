package com.odeysys.portal.transferpnr.dto;

import com.odeysys.common.bookingdetails.dto.PassengerInfo;
import com.odeysys.portal.flight.dto.Money;
import com.odeysys.portal.flight.dto.OffersResponse;

/** Legacy {@code TransferPnrViewDto}. */
public record TransferPnrViewResponse(OffersResponse flightResponse, boolean requestOwner, String flightToken,
                                      String fromAgency, String toAgency, String transferDate, Money totalPrice,
                                      PassengerInfo passengerInfo) {
}
