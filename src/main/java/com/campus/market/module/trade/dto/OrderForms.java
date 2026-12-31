package com.campus.market.module.trade.dto;

import jakarta.validation.constraints.*;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.core.*;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import java.io.IOException;

/** IDs and prices belonging to other parties are deliberately absent. */
public final class OrderForms {
    private OrderForms() {}
    public record Create(@NotNull @Positive @JsonDeserialize(using=StrictId.class) Long productId) { @JsonAnySetter public void unknown(String name,Object value) { throw new IllegalArgumentException("Unexpected field"); } }
    public record Reason(@NotBlank @Size(max=300) String reason) { @JsonAnySetter public void unknown(String name,Object value) { throw new IllegalArgumentException("Unexpected field"); } }
    public record Change(@NotBlank String kind,@NotBlank @Size(max=300) String reason,
            @JsonDeserialize(using=StrictId.class) Long proposedAreaId,java.time.OffsetDateTime proposedTime,
            @Min(1) @Max(15) @JsonDeserialize(using=StrictBuilding.class) Integer proposedBuilding) { @JsonAnySetter public void unknown(String name,Object value) { throw new IllegalArgumentException("Unexpected field"); } }
    public record Review(@NotNull @Min(1) @Max(5) @JsonDeserialize(using=StrictScore.class) Integer score,@NotBlank @Size(max=300) String content) { @JsonAnySetter public void unknown(String name,Object value) { throw new IllegalArgumentException("Unexpected field"); } }
    public static class StrictScore extends JsonDeserializer<Integer> {
        @Override public Integer deserialize(JsonParser p,DeserializationContext c) throws IOException {
            if(!p.isExpectedNumberIntToken()) throw JsonMappingException.from(p,"Integer score required");
            return p.getIntValue();
        }
    }
    public static class StrictId extends JsonDeserializer<Long> {
        @Override public Long deserialize(JsonParser p,DeserializationContext c) throws IOException {
            if(!p.isExpectedNumberIntToken()) throw JsonMappingException.from(p,"Integer ID required");
            return p.getLongValue();
        }
    }
    public static class StrictBuilding extends JsonDeserializer<Integer> {
        @Override public Integer deserialize(JsonParser p,DeserializationContext c) throws IOException {
            if(!p.isExpectedNumberIntToken()) throw JsonMappingException.from(p,"Integer building required");
            return p.getIntValue();
        }
    }
}
