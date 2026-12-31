package com.campus.market.module.trade.service;

import java.util.Objects;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.auth.ActorAccess;
import com.campus.market.common.auth.SessionUser;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.module.catalog.repository.PublicProductRepository;
import com.campus.market.module.catalog.service.PublicProductService;
import com.campus.market.module.trade.integration.ProductPurchase;

@Service
public class PurchaseEntryService {
    private final ObjectProvider<ProductPurchase> purchases;
    private final PublicProductService products;
    private final PublicProductRepository repository;
    private final ActorAccess access;

    public PurchaseEntryService(ObjectProvider<ProductPurchase> purchases, PublicProductService products,
            PublicProductRepository repository, ActorAccess access) {
        this.purchases=purchases; this.products=products; this.repository=repository; this.access=access;
    }

    public record State(boolean available, boolean ownProduct) {}

    public State state(SessionUser actor, long productId) {
        boolean own=actor!=null && repository.visibleSellerId(productId)
                .filter(id -> id==access.active(actor).id()).isPresent();
        return new State(purchases.getIfAvailable()!=null,own);
    }

    public long create(SessionUser actor, long productId) {
        SessionUser verified=access.active(actor);
        products.detail(productId);
        long seller=repository.visibleSellerId(productId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if(seller==verified.id()) throw new BusinessException(ErrorCode.FORBIDDEN);
        ProductPurchase service=purchases.getIfAvailable();
        if(service==null) throw new BusinessException(ErrorCode.MODULE_UNAVAILABLE);
        // B must repeat identity/ownership/state checks under its transaction lock.
        var receipt=Objects.requireNonNull(service.create(verified,productId));
        if(receipt.orderId()<1) throw new IllegalStateException("Invalid order receipt");
        return receipt.orderId();
    }
}
