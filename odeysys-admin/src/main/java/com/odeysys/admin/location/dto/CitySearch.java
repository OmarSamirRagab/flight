package com.odeysys.admin.location.dto;

/** Names and codes may be a part; null or 0 ids and status -1 mean any. */
public record CitySearch(Integer stateId, String stateCode, Integer countryId, String cityName, String cityCode, int status) {
}
