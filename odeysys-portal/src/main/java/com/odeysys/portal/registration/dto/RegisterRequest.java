package com.odeysys.portal.registration.dto;

/** Legacy request body {@code RegisterRequestDto}. */
public record RegisterRequest(String email, String name, String contactName, String phoneNo, String postalCode,
                              String contactNo, String address1, String address2, String companyUrl,
                              Integer countryId, Integer stateId, Integer cityId, Integer postOfficeBox,
                              Integer faxNo) {
}
