package com.campus.market.module.report.service;

import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.auth.ActorAccess;
import com.campus.market.common.auth.SessionUser;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.module.report.repository.ProductReportRepository;
import com.campus.market.module.report.repository.ProductReportRepository.AdminRow;

/**
 * 后台举报受理。与 {@link ProductReportService} 分开，避免测试用 Mock 替换提交边界时把受理服务一起替换掉。
 */
@Service
public class AdminReportService {
    public static final String PENDING = "PENDING";
    public static final String PROCESSED = "PROCESSED";
    public static final String DISMISSED = "DISMISSED";

    private final ProductReportRepository reports;
    private final ActorAccess access;
    private final com.campus.market.module.trade.service.TradeStateService states;

    public AdminReportService(ProductReportRepository reports, ActorAccess access,
                              com.campus.market.module.trade.service.TradeStateService states) {
        this.reports = reports;
        this.access = access;
        this.states = states;
    }

    @Transactional(readOnly = true)
    public List<AdminRow> list(String status) {
        if (status != null && !status.isEmpty()
                && !PENDING.equals(status) && !PROCESSED.equals(status) && !DISMISSED.equals(status)) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT);
        }
        return reports.list(status == null || status.isEmpty() ? null : status);
    }

    /**
     * 管理员证据入口：查看一条留言的原文与所属商品状态，不受商品可见性限制。
     * 普通用户入口 /message/{id}/report 仍然按商品可见性 404，两者边界分开。
     */
    @Transactional(readOnly = true)
    public ProductReportRepository.MessageEvidence messageEvidence(SessionUser actor, long messageId) {
        access.admin(actor);
        return reports.messageEvidence(messageId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    /**
     * 一键处置：强制下架被举报商品并标记举报为已处理，两步在同一事务内，任一步失败整体回滚。
     * 下架会关闭未完成订单、清空锁定关系并写管理关单与下架日志；已完成订单保持原状。
     */
    @Transactional
    public void handleAndBlock(SessionUser actor, long reportId, String note) {
        SessionUser handler = access.admin(actor);
        String text = note == null ? "" : note.strip();
        if (text.isEmpty() || text.length() > 300) { throw new BusinessException(ErrorCode.INVALID_ARGUMENT); }
        var row = reports.find(reportId).orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (!PENDING.equals(row.status())) { throw new BusinessException(ErrorCode.STATE_CONFLICT); }
        if (!"PRODUCT".equals(row.targetType())) {
            // 留言举报没有可下架的商品，只能走普通受理
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT);
        }
        states.forceOffShelf(handler, row.productId(), text);
        if (reports.handle(reportId, PROCESSED, handler.id(), text) != 1) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT);
        }
    }

    /**
     * 受理一条待处理举报。
     *
     * @param decision PROCESSED（已处理）或 DISMISSED（不成立）
     * @param note     处理说明，必填
     */
    @Transactional
    public void handle(SessionUser actor, long reportId, String decision, String note) {
        SessionUser handler = access.admin(actor);
        if (!PROCESSED.equals(decision) && !DISMISSED.equals(decision)) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT);
        }
        String text = note == null ? "" : note.strip();
        if (text.isEmpty() || text.length() > 300) { throw new BusinessException(ErrorCode.INVALID_ARGUMENT); }
        if (reports.handle(reportId, decision, handler.id(), text) != 1) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT);
        }
    }
}
