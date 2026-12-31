package com.campus.market.module.product.service;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.auth.*;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.common.page.*;
import com.campus.market.common.status.*;
import com.campus.market.module.product.dto.ProductForm;
import com.campus.market.module.product.repository.ProductRepository;
import com.campus.market.module.product.image.ProductImageService;
import com.campus.market.module.trade.service.TradeStateService;

@Service
@Validated
public class ProductService {
    private final ProductRepository products;
    private final ActorAccess access;
    private final ProductImageService images;
    private final TradeStateService states;
    public ProductService(ProductRepository products,ActorAccess access,ProductImageService images,TradeStateService states) {
        this.products=products; this.access=access; this.images=images; this.states=states;
    }
    public record State(long productId,AuditStatus auditStatus,ProductTradeStatus tradeStatus) {}

    // Only initializes a new product. Transitions of existing products/orders
    // remain in the shared TradeStateService when editing/moderation is added.
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public State create(SessionUser actor,@Valid @NotNull ProductForm form) {
        access.active(actor);
        if(!products.lockEnabledDictionaries(form.getCategoryId(),form.getAreaId()))
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT);
        var verified=access.active(actor);
        var paths=images.requireSelection(verified,images.selection(form.getImagePath(),form.getImagePaths()),null);
        long id=products.insert(verified.id(),form,paths.isEmpty()?null:paths.getFirst());
        images.synchronize(verified,paths,id);
        return new State(id,AuditStatus.PENDING,ProductTradeStatus.ON_SALE);
    }

    @Transactional(readOnly=true)
    public ProductForm editForm(SessionUser actor,long productId) {
        var verified=access.active(actor);
        var form=products.form(productId).orElseThrow(()->new BusinessException(ErrorCode.NOT_FOUND));
        if(form.sellerId()!=verified.id()) throw new BusinessException(ErrorCode.FORBIDDEN);
        if(form.deleted() || !form.editable()) throw new BusinessException(ErrorCode.STATE_CONFLICT);
        var result=form.form();
        result.setImagePaths(images.attached(verified,productId));
        return result;
    }

    @Transactional(readOnly=true)
    public java.util.List<String> gallery(SessionUser actor,long productId) {
        if(productId<=0) throw new BusinessException(ErrorCode.INVALID_ARGUMENT);
        access.active(actor);
        var item=products.form(productId).orElseThrow(()->new BusinessException(ErrorCode.NOT_FOUND));
        return images.viewerGallery(actor,productId,item.sellerId());
    }

    public TradeStateService.ProductState update(SessionUser actor,long id,@Valid @NotNull ProductForm form) {
        return states.updateProduct(actor,id,form);
    }

    @Transactional(readOnly=true)
    public PageResult<ProductRepository.OwnProduct> mine(SessionUser actor,Integer page) {
        var verified=access.active(actor);
        return products.mine(verified.id(),PageRequest.of(page,null));
    }
}
