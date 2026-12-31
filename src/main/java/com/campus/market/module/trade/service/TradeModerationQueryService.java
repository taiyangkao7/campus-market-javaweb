package com.campus.market.module.trade.service;

import java.util.Arrays;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.auth.*;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.common.page.*;
import com.campus.market.common.status.*;
import com.campus.market.module.trade.repository.TradeModerationRepository;

/** 管理交易处置的只读查询；写入沿用TradeStateService。 */
@Service
public class TradeModerationQueryService {
    private final ActorAccess access;
    private final TradeModerationRepository rows;
    public TradeModerationQueryService(ActorAccess access,TradeModerationRepository rows) {
        this.access=access;this.rows=rows;
    }
    public record ProductPage(TradeModerationRepository.ProductFilters filters,PageResult<TradeModerationRepository.ListedProduct> products) {}
    @Transactional(readOnly=true)
    public ProductPage products(SessionUser actor,String tradeStatus,String auditStatus,Long productId,String keyword,Integer page) {
        access.admin(actor);
        if(!valid(tradeStatus,ProductTradeStatus.values()) || !valid(auditStatus,AuditStatus.values()) ||
                (productId!=null && productId<=0)) throw invalid();
        String term=keyword==null?"":keyword.strip();
        if(term.length()>100 || (keyword!=null && keyword.codePoints().anyMatch(Character::isISOControl))) throw invalid();
        var paging=PageRequest.of(page,null);
        var filters=new TradeModerationRepository.ProductFilters(tradeStatus,auditStatus,productId,term);
        return new ProductPage(filters,rows.products(filters,paging));
    }
    private static boolean valid(String value,Enum<?>[] allowed) {
        return "all".equals(value) || Arrays.stream(allowed).anyMatch(item->item.name().equals(value));
    }
    private static BusinessException invalid() {return new BusinessException(ErrorCode.INVALID_ARGUMENT);}
}
