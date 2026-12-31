package com.campus.market.module.trade.integration;
import org.springframework.stereotype.Component;
import com.campus.market.common.auth.SessionUser;
import com.campus.market.module.trade.service.TradeStateService;
@Component
public class OrderPurchase implements ProductPurchase {
    private final TradeStateService states;
    public OrderPurchase(TradeStateService states) {this.states=states;}
    @Override public Receipt create(SessionUser actor,long productId) {
        return new Receipt(states.createOrder(actor,productId).orderId());
    }
}
