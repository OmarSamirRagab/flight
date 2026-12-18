package com.ws.services.flight.bean.flightsearch;

import java.io.Serializable;

/** Test stand-in for the legacy class: only the fields the quote mapper reads. */
public class FlightFare implements Serializable {
    private static final long serialVersionUID = 1L;
    public String cabinClass, currency, refundableInfo, fareBrand, fareType, changePanelty, cancelPanelty;
    public double totalTax, totalFees, totalBaseFare, markupPrice, discountPrice, serviceChargePrice, agencyMarkup,
            agentMarkup, bundledServiceCharge, odeysysPrice;
    public double adultTax, adultFees, adultBaseFare, adultMarkupPrice, adultDiscountPrice, adultServiceChargePrice;
    public double childTax, childFees, childBaseFare, childMarkupPrice, childDiscountPrice, childServiceChargePrice;
}
