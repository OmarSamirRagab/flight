package com.odeysys.admin.common.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Ids of every legacy {@code ContentBean} table; legacy and this app must take them from the same counter. */
@Repository
@RequiredArgsConstructor
public class ContentIdRepository {

    private final JdbcClient jdbc;

    /**
     * Next id from {@code TT_SEQUENCES} ({@code CONTENT_ID}), as legacy Hibernate's table generator: the stored value
     * is used and then incremented. Call it inside the transaction that inserts the row.
     */
    public int next() {
        Integer next = jdbc.sql("SELECT SEQUENCE_NEXT_HI_VALUE FROM TT_SEQUENCES WHERE SEQUENCE_NAME = 'CONTENT_ID' FOR UPDATE")
                .query(Integer.class).single();
        jdbc.sql("UPDATE TT_SEQUENCES SET SEQUENCE_NEXT_HI_VALUE = ? WHERE SEQUENCE_NAME = 'CONTENT_ID'")
                .param(next + 1).update();
        return next;
    }
}
