package com.campus.market.common.exception;

import com.campus.market.common.api.ErrorCode;

public class BusinessException extends RuntimeException {
    private final ErrorCode error;

    public BusinessException(ErrorCode error) {
        super(error.message());
        this.error = error;
    }

    public ErrorCode error() { return error; }
}
