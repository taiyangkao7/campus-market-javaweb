package com.campus.market.module.product.image;

import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.exception.BusinessException;

public class ProductImageException extends BusinessException {
    private final String fieldMessage;
    public ProductImageException(ErrorCode code,String fieldMessage) {
        super(code); this.fieldMessage=fieldMessage;
    }
    public String fieldMessage() { return fieldMessage; }
}
