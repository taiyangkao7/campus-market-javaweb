package com.campus.market.module.message.service;

import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.auth.ActorAccess;
import com.campus.market.common.auth.SessionUser;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.module.catalog.repository.PublicProductRepository;
import com.campus.market.module.message.repository.ProductMessageRepository;
import com.campus.market.module.report.repository.ProductReportRepository;

/** 商品留言：发表与列表。留言内容 1–300 字，仅登录且启用中的用户可发。 */
@Service
public class ProductMessageService {
    private final ProductMessageRepository messages;
    private final ProductReportRepository products;
    private final PublicProductRepository publicProducts;
    private final ActorAccess access;

    public ProductMessageService(ProductMessageRepository messages, ProductReportRepository products,
                                 PublicProductRepository publicProducts, ActorAccess access) {
        this.messages = messages;
        this.products = products;
        this.publicProducts = publicProducts;
        this.access = access;
    }

    @Transactional(readOnly = true)
    public List<ProductMessageRepository.Row> list(long productId) {
        return messages.listVisible(productId);
    }

    @Transactional(readOnly = true)
    public ProductMessageRepository.Row require(long messageId) {
        return messages.find(messageId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    /**
     * 举报留言时的读取：留言未隐藏，且所属商品对普通用户可见。
     * 商品删除/驳回/下架后，留言举报入口与商品详情一样 404，不能绕过商品可见性边界。
     * 管理员调查另走 /admin/report/message/{id}。
     */
    @Transactional(readOnly = true)
    public ProductMessageRepository.Row requireReportable(long messageId) {
        var row = require(messageId);
        if (!publicProducts.isVisible(row.productId())) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
        return row;
    }

    @Transactional
    public long post(SessionUser actor, long productId, String content) {
        SessionUser author = access.active(actor);
        String text = content == null ? "" : content.strip();
        if (text.isEmpty() || text.length() > 300) { throw new BusinessException(ErrorCode.INVALID_ARGUMENT); }
        if (!products.productReportable(productId)) { throw new BusinessException(ErrorCode.NOT_FOUND); }
        return messages.insert(productId, author.id(), text);
    }
}
