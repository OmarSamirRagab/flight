package com.ws.services.flight.bean.flightsearch;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;

/** Test stand-in for the legacy class: only the fields the quote mapper reads. */
public class FlightOption implements Serializable {
    private static final long serialVersionUID = 1L;
    public List<FlightLegs> flightlegs = new ArrayList<>();
    public String origin, destination, platingCarrier, platingCarrierName, serviceVendor, supplierCurrency;
    public int noOfTotalStops;
    public FlightFare flightFare;
    public String adultCheckinBaggage, adultHandBaggage, childCheckinBaggage, childHandBaggage;
    public Integer offerId;
    public String offerDesc, offerImgPath;
    public boolean isMultiCarrierForApplyRule, isHazUmarhJed, sponsored;
    public OfferProperties offerProperties;
    public List<String> ndcRulesAndPenalties;
}
