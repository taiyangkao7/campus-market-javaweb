package com.campus.market.module.announcement.dto;
import java.time.OffsetDateTime;
public record PublicAnnouncement(long id, String title, String content, OffsetDateTime publishedAt) { }
