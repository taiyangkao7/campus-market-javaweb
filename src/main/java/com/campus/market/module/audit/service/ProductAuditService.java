package com.campus.market.module.audit.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.common.page.PageRequest;
import com.campus.market.common.page.PageResult;
import com.campus.market.common.status.AuditStatus;
import com.campus.market.module.audit.repository.ProductAuditRepository;
import com.campus.market.module.audit.repository.ProductAuditRepository.DetailRow;
import com.campus.market.module.audit.repository.ProductAuditRepository.Row;
import com.campus.market.module.trade.service.TradeStateService;
import com.campus.market.module.user.repository.UserIdentityRepository;

/** 商品审核业务：只处理待审核商品，已审结的重复操作按状态冲突处理。 */
@Service
public class ProductAuditService {
    private final ProductAuditRepository products;
    private final TradeStateService states;
    private final UserIdentityRepository identities;

    public ProductAuditService(ProductAuditRepository products,TradeStateService states,UserIdentityRepository identities) {
        this.products=products; this.states=states; this.identities=identities;
    }

    public PageResult<Row> list(AuditStatus status, PageRequest request) {
        return products.page(status, request);
    }

    /** 管理员专用详情：公开详情页过滤待审商品，这里不做可见性过滤。 */
    public DetailRow detail(long id) {
        if (id < 1) throw new BusinessException(ErrorCode.INVALID_ARGUMENT);
        return products.findAny(id).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    public void decide(long productId, boolean approved, long auditorId, String note) {
        var actor=identities.findEnabled(auditorId).orElseThrow(()->new BusinessException(ErrorCode.LOGIN_REQUIRED));
        states.reviewProduct(actor,productId,approved,note);
    }

    /** 强制下架：关闭未完成订单并与商品屏蔽在同一事务内完成，已完成订单保留。 */
    public void forceOff(long productId, long auditorId, String reason) {
        var actor=identities.findEnabled(auditorId).orElseThrow(()->new BusinessException(ErrorCode.LOGIN_REQUIRED));
        states.forceOffShelf(actor, productId, reason);
    }
}
