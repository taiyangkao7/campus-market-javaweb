package com.campus.market.module.report.service;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.auth.ActorAccess;
import com.campus.market.common.auth.SessionUser;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.module.report.integration.ProductReportSubmission;
import com.campus.market.module.report.repository.ProductReportRepository;

/**
 * 留言举报。与 {@link ProductReportService} 分开：后者是 A 的 {@link ProductReportSubmission} 契约实现，
 * 测试会用 @MockitoBean 替换它，控制器不能依赖那个可被替换的具体类。
 */
@Service
public class MessageReportService {
    private final ProductReportRepository reports;
    private final ActorAccess access;

    public MessageReportService(ProductReportRepository reports, ActorAccess access) {
        this.reports = reports;
        this.access = access;
    }

    @Transactional
    public ProductReportSubmission.Receipt submit(SessionUser actor, long messageId, String reason, String category) {
        SessionUser reporter = access.active(actor);
        String text = reason == null ? "" : reason.strip();
        if (text.isEmpty() || text.length() > 300) { throw new BusinessException(ErrorCode.INVALID_ARGUMENT); }
        if (!"DANGEROUS".equals(category) && !"OBSCENE".equals(category) && !"QUALITY".equals(category)) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT);
        }
        if (messageId < 1 || !reports.messageReportable(messageId)) { throw new BusinessException(ErrorCode.NOT_FOUND); }
        if (reports.hasPending(reporter.id(), "MESSAGE", null, messageId)) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT);
        }
        try {
            return new ProductReportSubmission.Receipt(
                    reports.insert(reporter.id(), "MESSAGE", null, messageId, text, category));
        } catch (DuplicateKeyException concurrent) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT);
        }
    }

    @Transactional(readOnly = true)
    public java.util.Optional<Long> productOf(long messageId) { return reports.messageProduct(messageId); }
}
