package com.odeysys.common.flight.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;

/** Seat rules the back office shows with a supplier's seat map ({@code TT_TS_SEAT_MAP_RULE}). */
@Repository
@RequiredArgsConstructor
public class SeatMapRuleRepository {

    private final JdbcClient jdbc;

    /** Legacy {@code GET_SEAT_MAP_RULES_BY_SUPPLIER_ID}. */
    public List<String> find(int supplierId) {
        return jdbc.sql("SELECT SEAT_MAP_RULE FROM TT_TS_SEAT_MAP_RULE WHERE SUPPLIER_ID = ? ORDER BY ID")
                .param(supplierId).query(String.class).list();
    }
}
