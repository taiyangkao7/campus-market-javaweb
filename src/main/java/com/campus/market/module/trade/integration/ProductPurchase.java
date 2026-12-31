package com.campus.market.module.trade.integration;

import com.campus.market.common.auth.SessionUser;

/** B implements this boundary with the real transactional order service. */
public interface ProductPurchase {
    Receipt create(SessionUser actor, long productId);
    record Receipt(long orderId) {}
}
