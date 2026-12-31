package com.campus.market.module.trade.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.dao.DuplicateKeyException;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.auth.*;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.common.page.*;
import com.campus.market.common.status.OrderStatus;
import com.campus.market.module.trade.repository.*;

@Service
public class ReviewService {
    private final TradeStateService states;
    private final ReviewRepository reviews;
    private final TradeRepository products;
    private final OrderRepository orders;
    private final TradeModerationRepository moderation;
    private final ActorAccess access;
    public ReviewService(TradeStateService states,ReviewRepository reviews,TradeRepository products,
            OrderRepository orders,TradeModerationRepository moderation,ActorAccess access) {
        this.states=states;this.reviews=reviews;this.products=products;this.orders=orders;this.moderation=moderation;this.access=access;
    }
    public record Created(long reviewId) {}
    public record SellerOverview(long sellerId,String sellerNickname,ReviewRepository.Summary summary) {}
    public record SellerPage(SellerOverview seller,PageResult<ReviewRepository.PublicReview> reviews) {}
    @Transactional(rollbackFor=Exception.class)
    public Created create(SessionUser actor,long orderId,Integer score,String value) {
        String content=TradeStateService.reason(value);
        if(score==null || score<1 || score>5) throw fail(ErrorCode.INVALID_ARGUMENT);
        var locked=states.lockOrder(actor,orderId);var order=locked.order();
        if(actor.id()!=order.buyerId()) throw fail(ErrorCode.FORBIDDEN);
        if(order.status()!=OrderStatus.COMPLETED) throw fail(ErrorCode.STATE_CONFLICT);
        try {
            long id=reviews.insert(orderId,actor.id(),score,content);
            if(orders.log(orderId,actor.id(),"CREATE_REVIEW",order.status(),order.status(),null)!=1) throw fail(ErrorCode.STATE_CONFLICT);
            return new Created(id);
        } catch(DuplicateKeyException failure) {throw fail(ErrorCode.STATE_CONFLICT);}
    }
    @Transactional(readOnly=true)
    public PageResult<ReviewRepository.OwnReview> mine(SessionUser actor,Integer page) {
        return reviews.mine(access.active(actor).id(),PageRequest.of(page,null));
    }
    @Transactional(readOnly=true)
    public PageResult<ReviewRepository.ReceivedReview> received(SessionUser actor,Integer page) {
        return reviews.received(access.active(actor).id(),PageRequest.of(page,null));
    }
    @Transactional(readOnly=true)
    public PageResult<ReviewRepository.PublicReview> publicForSeller(long id,Integer page) {
        if(id<=0) throw fail(ErrorCode.INVALID_ARGUMENT);
        if(!reviews.sellerExists(id)) throw fail(ErrorCode.NOT_FOUND);
        return reviews.publicForSeller(id,PageRequest.of(page,null));
    }
    @Transactional(readOnly=true)
    public java.util.Optional<SellerOverview> publicOverview(long id) {
        if(id<=0) throw fail(ErrorCode.INVALID_ARGUMENT);
        return reviews.sellerNickname(id).map(name->new SellerOverview(id,name,reviews.publicSummary(id)));
    }
    @Transactional(readOnly=true)
    public SellerPage sellerPage(long id,Integer page) {
        var paging=PageRequest.of(page,null);
        var seller=publicOverview(id).orElseThrow(()->fail(ErrorCode.NOT_FOUND));
        return new SellerPage(seller,reviews.publicForSeller(id,paging));
    }
    @Transactional(readOnly=true)
    public PageResult<ReviewRepository.AdminReview> administration(SessionUser actor,String visibility,Long orderId,Integer page) {
        access.admin(actor);
        if(!java.util.Set.of("all","visible","hidden").contains(visibility==null?"":visibility) || (orderId!=null && orderId<=0))
            throw fail(ErrorCode.INVALID_ARGUMENT);
        return reviews.administration(visibility,orderId,PageRequest.of(page,null));
    }
    @Transactional(readOnly=true)
    public ReviewRepository.Evidence evidence(SessionUser actor,long id) {
        access.admin(actor);
        if(id<=0) throw fail(ErrorCode.INVALID_ARGUMENT);
        return reviews.evidence(id,false).orElseThrow(()->fail(ErrorCode.NOT_FOUND));
    }
    @Transactional(rollbackFor=Exception.class)
    public Created hide(SessionUser actor,long id,String value) {
        String note=TradeStateService.reason(value);access.admin(actor);
        if(id<=0) throw fail(ErrorCode.INVALID_ARGUMENT);
        var hint=reviews.evidence(id,false).orElseThrow(()->fail(ErrorCode.NOT_FOUND));
        products.lockProduct(hint.productId()).orElseThrow(()->fail(ErrorCode.NOT_FOUND));
        states.lockAdministrator(actor);
        orders.lock(hint.orderId()).orElseThrow(()->fail(ErrorCode.NOT_FOUND));
        var review=reviews.evidence(id,true).orElseThrow(()->fail(ErrorCode.NOT_FOUND));
        if(review.productId()!=hint.productId() || review.orderId()!=hint.orderId()) throw fail(ErrorCode.STATE_CONFLICT);
        if(!review.hidden()) {
            if(reviews.hide(id,actor.id(),note)!=1 || moderation.log(review.productId(),review.orderId(),id,actor.id(),"HIDE_REVIEW",note)!=1)
                throw fail(ErrorCode.STATE_CONFLICT);
        }
        return new Created(id);
    }
    private static BusinessException fail(ErrorCode code) {return new BusinessException(code);}
}
