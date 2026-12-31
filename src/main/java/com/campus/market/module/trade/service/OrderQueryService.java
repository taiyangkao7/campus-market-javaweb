package com.campus.market.module.trade.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.auth.*;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.common.page.*;
import com.campus.market.common.status.OrderStatus;
import com.campus.market.module.trade.repository.OrderRepository;
import com.campus.market.module.trade.repository.ReviewRepository;

@Service
@Transactional(readOnly=true)
public class OrderQueryService {
    private final OrderRepository orders;
    private final ActorAccess access;
    private final ReviewRepository reviews;
    public OrderQueryService(OrderRepository orders,ActorAccess access,ReviewRepository reviews) {this.orders=orders;this.access=access;this.reviews=reviews;}
    public PageResult<OrderRepository.OwnOrder> mine(SessionUser actor,Integer page,OrderStatus status) {
        return orders.mine(access.active(actor).id(),PageRequest.of(page,null),status);
    }
    public OrderRepository.Detail detail(SessionUser actor,long id) {
        var user=access.active(actor);
        if(id<=0) throw new BusinessException(ErrorCode.INVALID_ARGUMENT);
        var order=orders.find(id).orElseThrow(()->new BusinessException(ErrorCode.NOT_FOUND));
        if(order.buyerId()!=user.id() && order.sellerId()!=user.id()) throw new BusinessException(ErrorCode.FORBIDDEN);
        return new OrderRepository.Detail(orders.ownView(id,user.id()),orders.pending(id,user.id()),orders.logs(order),reviews.forOrder(id));
    }
}
