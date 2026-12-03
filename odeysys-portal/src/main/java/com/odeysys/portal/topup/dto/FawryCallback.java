package com.odeysys.portal.topup.dto;

public record FawryCallback(String merchantRefNumber, String fawryRefNumber, String orderStatus, Double paymentAmount,
                            String messageSignature) {
}
