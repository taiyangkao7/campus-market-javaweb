package com.campus.market.common.page;

import java.util.List;
import com.fasterxml.jackson.annotation.JsonProperty;

public record PageResult<T>(List<T> items, long total, int page, int size) {
    public PageResult {
        new PageRequest(page, size);
        if (total < 0) { throw new IllegalArgumentException("total must not be negative"); }
        items = List.copyOf(items);
    }

    public static <T> PageResult<T> of(List<T> items, long total, PageRequest request) {
        return new PageResult<>(items, total, request.page(), request.size());
    }

    @JsonProperty
    public long totalPages() { return total / size + (total % size == 0 ? 0 : 1); }

    @JsonProperty
    public boolean hasPrevious() { return page > 1; }

    @JsonProperty
    public boolean hasNext() { return page < totalPages(); }
}
