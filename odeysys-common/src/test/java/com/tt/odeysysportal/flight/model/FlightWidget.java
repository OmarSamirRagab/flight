package com.tt.odeysysportal.flight.model;

import java.io.Serializable;

/** Test stand-in for the legacy search widget: trip type and passenger counts as text. */
public class FlightWidget implements Serializable {
    private static final long serialVersionUID = 1L;
    public String tripType, noOfAdults, noOfChilds, noOfInfants;
}
