package com.odeysys.admin.branch.dto;

/** A branch of an operating country (legacy {@code GetAllBranchesByOcDTO}). */
public record CountryBranch(String code, String name, String countryName, String cityName) {
}
