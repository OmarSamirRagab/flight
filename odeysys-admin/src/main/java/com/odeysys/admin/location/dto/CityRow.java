package com.odeysys.admin.location.dto;

/** A city of the list (legacy {@code SearchCityDTO}). */
public record CityRow(int cityId, String cityName, String countryName, String cityCode, Integer status,
                      Integer approvalStatus) {
}
