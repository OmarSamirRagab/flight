package com.odeysys.portal.flight.dto;

import java.util.List;

public record PriceClassType(String priceClassName, String fareType, String serviceClass,
                             List<String> rulesAndPenalties) {
}
