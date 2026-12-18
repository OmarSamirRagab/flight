package com.odeysys.common.flight.offer;

public record SegmentDetailsType(String segmentReferenceId, String priceClassReferenceId,
                                 String baggageDetailsReferenceId, String cabinClass, String rbd) {
}
