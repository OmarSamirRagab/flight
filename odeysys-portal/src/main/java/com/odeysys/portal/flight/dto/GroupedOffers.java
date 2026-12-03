package com.odeysys.portal.flight.dto;

import java.util.List;

/** One-way and multi-city groups: alternatives of the primary offer. */
public record GroupedOffers(List<String> offers) {
}
