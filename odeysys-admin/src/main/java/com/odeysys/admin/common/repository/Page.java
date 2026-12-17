package com.odeysys.admin.common.repository;

import java.util.List;

/** The part of a list that was asked for; every match when {@code limit} is null. */
public record Page(Integer limit, long offset) {

    /** {@code page} counts from 1. Without a positive size every match is returned. */
    public static Page of(Integer page, Integer size) {
        int number = page == null ? 1 : page;
        return size != null && size > 0 && number > 0 ? new Page(size, (number - 1L) * size) : new Page(null, 0);
    }

    /** {@code sql} with the limit, whose values are added to {@code params}. */
    public String limit(String sql, List<Object> params) {
        if (limit == null) {
            return sql;
        }
        params.add(limit);
        params.add(offset);
        return sql + " LIMIT ? OFFSET ?";
    }
}
