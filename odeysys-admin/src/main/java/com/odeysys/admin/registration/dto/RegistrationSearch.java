package com.odeysys.admin.registration.dto;

/** Texts may be a part; {@code requestDate} is MM/dd/yyyy; a negative {@code status} means any. */
public record RegistrationSearch(String agencyName, String contactName, String requestDate, String email, int status) {
}
