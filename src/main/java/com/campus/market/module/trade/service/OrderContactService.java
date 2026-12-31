package com.campus.market.module.trade.service;

import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.*;
import com.campus.market.common.auth.SessionUser;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.common.status.OrderStatus;
import com.campus.market.module.trade.repository.TradeRepository;

@Service
public class OrderContactService {
    private final TradeStateService states;
    private final TradeRepository trades;
    private final JdbcTemplate jdbc;
    public OrderContactService(TradeStateService states,TradeRepository trades,JdbcTemplate jdbc) {
        this.states=states;this.trades=trades;this.jdbc=jdbc;
    }
    public record Contact(long orderId,String counterpartyNickname,String contact) {}
    // This read deliberately obtains the same short-lived locks as a state change.
    @Transactional(rollbackFor=Exception.class)
    public Contact get(SessionUser actor,long orderId) {
        var locked=states.lockOrder(actor,orderId);var order=locked.order();
        if(order.status()!=OrderStatus.WAITING_HANDOVER
                || trades.lockEnabledParticipants(order.buyerId(),order.sellerId()).size()!=2)
            throw new BusinessException(ErrorCode.FORBIDDEN);
        var p=locked.product();
        if(p.deleted() || p.auditStatus()!=com.campus.market.common.status.AuditStatus.APPROVED
                || p.tradeStatus()!=com.campus.market.common.status.ProductTradeStatus.ORDERED
                || !Long.valueOf(orderId).equals(p.currentOrderId())) throw new BusinessException(ErrorCode.FORBIDDEN);
        long other=actor.id()==order.buyerId()?order.sellerId():order.buyerId();
        return jdbc.query("SELECT nickname,contact FROM users WHERE id=? AND enabled=TRUE",(rs,n)->
            new Contact(orderId,rs.getString("nickname"),rs.getString("contact")),other).stream().findFirst()
            .orElseThrow(()->new BusinessException(ErrorCode.FORBIDDEN));
    }
}
