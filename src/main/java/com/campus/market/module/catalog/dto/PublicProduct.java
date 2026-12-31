package com.campus.market.module.catalog.dto;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** Explicit public projection. Never add seller account, contact or password fields. */
public record PublicProduct(long id, String title, long categoryId, String categoryName,
        long areaId, String areaName, BigDecimal price, String conditionText,
        String description, String imageUrl, String courseName, String major,
        String edition, String isbn, String sellerNickname, OffsetDateTime publishedAt,
        long favoriteCount,Integer building) {
    public boolean hasTextbookFields() { return courseName != null || major != null || edition != null || isbn != null; }
}
