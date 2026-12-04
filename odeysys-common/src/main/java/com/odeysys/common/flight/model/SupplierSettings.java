package com.odeysys.common.flight.model;

/**
 * What a supplier name allows in the booking steps (legacy {@code SupplierSettingsImpl} flags that the
 * passenger-details step reads). {@link #NONE} for a name the table does not know.
 *
 * @param fareAllowed full fare rules may be shown (legacy {@code isFareAllowed}, default true for NDC classes)
 */
public record SupplierSettings(boolean bookAndHold, boolean ancillaryFlow, boolean seatMap, boolean bundle,
                               boolean iqama, boolean fareAllowed) {

    public static final SupplierSettings NONE = new SupplierSettings(false, false, false, false, false, false);
}
