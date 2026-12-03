package com.odeysys.portal.report.model;

/** Pagination as legacy: 1-based; page or size 0 = everything. */
public record Paging(int page, int size) {

    public boolean active() {
        return page > 0 && size > 0;
    }

    public int offset() {
        return (page - 1) * size;
    }

    public static Paging none() {
        return new Paging(0, 0);
    }
}
