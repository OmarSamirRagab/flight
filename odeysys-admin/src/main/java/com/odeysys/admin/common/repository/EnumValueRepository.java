package com.odeysys.admin.common.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;

/** Code lists of {@code TT_ENUM_VALUES} (legacy {@code EnumService.getEnumList}). */
@Repository
@RequiredArgsConstructor
public class EnumValueRepository {

    private final JdbcClient jdbc;

    public record EnumValue(int code, String value) {
    }

    public List<EnumValue> findByType(String typeName) {
        return jdbc.sql("SELECT INT_CODE, VALUE FROM TT_ENUM_VALUES WHERE TYPE_NAME = ? ORDER BY INT_CODE")
                .param(typeName)
                .query((rs, i) -> new EnumValue(rs.getInt(1), rs.getString(2)))
                .list();
    }
}
