package com.campus.market.module.report.integration;

import com.campus.market.common.auth.SessionUser;

/**
 * C's report module supplies one Spring bean implementing this boundary.
 * The implementation must recheck actor/product in its transaction, persist the
 * report, enforce PENDING uniqueness and return only after successful persistence.
 * See docs/ANNOUNCEMENT_REPORT_INTEGRATION.md. No production fallback is supplied.
 */
public interface ProductReportSubmission {
    /**
     * @param category 举报类别，{@code DANGEROUS}（危险商品）或 {@code OBSCENE}（淫秽物品），
     *                 由提交页面让举报人选择；商品详情页按该类别打红标。
     */
    Receipt submit(SessionUser actor, long productId, String reason, String category);

    record Receipt(long reportId) {
        public Receipt {
            if (reportId < 1) throw new IllegalArgumentException("Report id must be positive");
        }
    }
}
