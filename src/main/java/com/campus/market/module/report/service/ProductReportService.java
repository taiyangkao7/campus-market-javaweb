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
 * 举报落库：实现 A 的 {@link ProductReportSubmission} 边界（商品）。
 * 留言举报走 {@link #submitMessage}。同一人对同一对象只能有一条待处理举报，数据库唯一约束兜底并发。
 */
@Service
public class ProductReportService implements ProductReportSubmission {
    public static final String DANGEROUS = "DANGEROUS";
    public static final String OBSCENE = "OBSCENE";
    public static final String QUALITY = "QUALITY";

    private final ProductReportRepository reports;
    private final ActorAccess access;

    public ProductReportService(ProductReportRepository reports, ActorAccess access) {
        this.reports = reports;
        this.access = access;
    }

    @Override
    @Transactional
    public Receipt submit(SessionUser actor, long productId, String reason, String category) {
        SessionUser reporter = access.active(actor);
        String text = validate(reason, category);
        if (productId < 1 || !reports.lockReportableProduct(productId)) { throw new BusinessException(ErrorCode.NOT_FOUND); }
        if (reports.hasPending(reporter.id(), "PRODUCT", productId, null)) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT);
        }
        try {
            return new Receipt(reports.insert(reporter.id(), "PRODUCT", productId, null, text, category));
        } catch (DuplicateKeyException concurrent) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT);
        }
    }

    /** 举报一条商品留言。 */
    @Transactional
    public Receipt submitMessage(SessionUser actor, long messageId, String reason, String category) {
        SessionUser reporter = access.active(actor);
        String text = validate(reason, category);
        if (messageId < 1 || !reports.messageReportable(messageId)) { throw new BusinessException(ErrorCode.NOT_FOUND); }
        if (reports.hasPending(reporter.id(), "MESSAGE", null, messageId)) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT);
        }
        try {
            return new Receipt(reports.insert(reporter.id(), "MESSAGE", null, messageId, text, category));
        } catch (DuplicateKeyException concurrent) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT);
        }
    }

    @Transactional(readOnly = true)
    public java.util.Optional<Long> productOfMessage(long messageId) {
        return reports.messageProduct(messageId);
    }

    private static String validate(String reason, String category) {
        String text = reason == null ? "" : reason.strip();
        if (text.isEmpty() || text.length() > 300) { throw new BusinessException(ErrorCode.INVALID_ARGUMENT); }
        if (!DANGEROUS.equals(category) && !OBSCENE.equals(category) && !QUALITY.equals(category)) {
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT);
        }
        return text;
    }
}
