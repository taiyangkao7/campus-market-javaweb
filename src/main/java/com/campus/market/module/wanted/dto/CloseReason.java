package com.campus.market.module.wanted.dto;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.*;

public record CloseReason(@NotBlank @Size(max=300) @Pattern(regexp="[^\\p{Cntrl}]*") String reason) {
    public CloseReason { reason=reason==null ? null : reason.strip(); }
    @JsonAnySetter public void unknown(String field,Object value) { throw new IllegalArgumentException("Unknown field"); }
}
