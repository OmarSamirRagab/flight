package com.tt.odeysysportal.flight.model;

import java.io.Serial;
import java.io.Serializable;

/** Stand-in for legacy's flight widget, with the one field the quotation report reads, to write test blobs. */
public class FlightWidget implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    public String tripType;
}
