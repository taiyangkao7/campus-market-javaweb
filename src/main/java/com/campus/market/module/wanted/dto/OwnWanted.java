package com.campus.market.module.wanted.dto;
import java.time.OffsetDateTime;
import com.campus.market.common.status.WantedStatus;

public record OwnWanted(PublicWanted post,WantedStatus status,OffsetDateTime updatedAt,
                        OffsetDateTime resolvedAt,OffsetDateTime closedAt,String closeReason) { }
