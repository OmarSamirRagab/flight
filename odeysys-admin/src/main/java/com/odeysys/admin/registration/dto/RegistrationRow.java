package com.odeysys.admin.registration.dto;

/** A request of the list (legacy {@code SearchAgencyRegistrationResponseDTO}); {@code requestDate} like {@code 2026-01-31 10:00:00.0}. */
public record RegistrationRow(int id, String contactNumber, String agencyName, String contactName, String requestDate,
                              String email, String reason, int status) {
}
