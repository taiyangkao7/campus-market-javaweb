package com.campus.market.module.catalog.service;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.common.page.PageResult;
import com.campus.market.module.catalog.dto.*;
import com.campus.market.module.catalog.repository.PublicProductRepository;

@Service
@Transactional(readOnly = true)
public class PublicProductService {
    private final PublicProductRepository products;
    public PublicProductService(PublicProductRepository products) { this.products = products; }
    public PageResult<PublicProduct> search(ProductSearch search) { return products.search(search); }
    public PublicProduct detail(long id) {
        if (id < 1) throw new BusinessException(ErrorCode.INVALID_ARGUMENT);
        return products.findVisible(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }
    public long visibleSellerId(long id) {
        if(id<1) throw new BusinessException(ErrorCode.INVALID_ARGUMENT);
        return products.visibleSellerId(id).orElseThrow(()->new BusinessException(ErrorCode.NOT_FOUND));
    }
}
