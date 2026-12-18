package com.odeysys.common.flight.offer;

import java.util.List;

public record PriceClassType(String priceClassName, String fareType, String serviceClass,
                             List<String> rulesAndPenalties) {
}
