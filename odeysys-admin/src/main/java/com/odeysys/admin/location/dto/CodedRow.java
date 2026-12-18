package com.odeysys.admin.location.dto;

/** A country or a currency of the list (legacy {@code SearchCountryDTO}, {@code SearchCurrencyDTO}). */
public record CodedRow(int id, String name, String code, Integer status, Integer approvalStatus) {
}
