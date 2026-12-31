package com.campus.market.module.wanted.dto;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record PublicWanted(long id,String title,long categoryId,String categoryName,BigDecimal budget,
                           long areaId,String areaName,String description,String ownerNickname,OffsetDateTime createdAt) { }
