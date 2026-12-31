package com.campus.market.module.favorite.dto;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record OwnFavorite(long favoriteId, long productId, boolean available, String unavailableReason,
                          String title, String imageUrl, BigDecimal price, OffsetDateTime createdAt) { }
