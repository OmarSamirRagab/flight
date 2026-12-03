package com.odeysys.common.flight.repository;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class CodeQueryConditionsTest {

    @Test
    void dealCodeSupplierConditionBindsEverySupplierAndNoneMeansNoFilter() {
        Map<Integer, List<Integer>> bySupplier = new LinkedHashMap<>();
        bySupplier.put(7, List.of(1, 2));
        bySupplier.put(9, List.of(3));

        DealCodeRepository.Condition condition = DealCodeRepository.supplierCondition(bySupplier);

        assertThat(condition.sql()).isEqualTo("((d.SUPPLIER_ID = :s0 AND d.CREDENTIAL_ID IN (:c0)) OR "
                + "(d.SUPPLIER_ID = :s1 AND d.CREDENTIAL_ID IN (:c1))) AND ");
        assertThat(condition.params()).containsEntry("s0", 7).containsEntry("c0", List.of(1, 2))
                .containsEntry("s1", 9).containsEntry("c1", List.of(3));
        assertThat(DealCodeRepository.supplierCondition(Map.of()).sql()).isEmpty();
    }

    @Test
    void promoRouteConditionHasOneBoundTermPerRoute() {
        assertThat(PromoCodeRepository.routeCondition(2)).isEqualTo(
                "(r.ORIGIN IN ('-11', :o0) AND r.DESTINATION IN ('-11', :d0)) OR "
                        + "(r.ORIGIN IN ('-11', :o1) AND r.DESTINATION IN ('-11', :d1))");
    }
}
