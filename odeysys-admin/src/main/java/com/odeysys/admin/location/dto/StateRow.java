package com.odeysys.admin.location.dto;

/** A state of the list (legacy {@code StateResponseDTO}). */
public record StateRow(int id, String code, String name, String countryName, Integer countryId, Integer approvalStatus,
                       Integer status) {
}
