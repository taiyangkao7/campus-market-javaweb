package com.campus.market.common.page;

import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.exception.BusinessException;

public record PageRequest(int page, int size) {
    public static final int DEFAULT_SIZE = 12;
    public static final int MAX_SIZE = 100;

    public PageRequest {
        if (page < 1 || size < 1 || size > MAX_SIZE) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT);
        }
    }

    public static PageRequest of(Integer page, Integer size) {
        return new PageRequest(page == null ? 1 : page, size == null ? DEFAULT_SIZE : size);
    }

    public long offset() { return ((long) page - 1) * size; }
}
