package com.odeysys.portal.transferpnr.dto;

/** Legacy {@code CheckAgencyRequestDto}; the code is upper-cased as its setter did. */
public record CheckAgencyRequest(String targetAgencyCode) {

    public CheckAgencyRequest {
        targetAgencyCode = targetAgencyCode == null ? null : targetAgencyCode.toUpperCase();
    }
}
