package com.ws.services.flight.bean.flightsearch;

import java.io.Serializable;

public class OfferProperties implements Serializable {
    private static final long serialVersionUID = 1L;
    public boolean isRefundable = true;
    public boolean withBaggage;
    public Integer supplierType = 2;
}
