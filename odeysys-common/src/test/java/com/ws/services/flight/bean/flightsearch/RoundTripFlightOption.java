package com.ws.services.flight.bean.flightsearch;

import java.io.Serializable;

public class RoundTripFlightOption implements Serializable {
    private static final long serialVersionUID = 1L;
    public FlightOption onwardFlightOption, returnFlightOption;
    public double totalTax, totalFee, totalBaseFare, markupPrice, discountPrice, serviceChargePrice, odeysysPrice;
    public double adultTax, adultFee, adultBaseFare, adultMarkupPrice, adultDiscountPrice, adultServiceChargePrice;
    public Integer offerId;
}
