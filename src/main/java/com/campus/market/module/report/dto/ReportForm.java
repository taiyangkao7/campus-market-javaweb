package com.campus.market.module.report.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public class ReportForm {
    @NotBlank(message="请选择举报类别")
    @Pattern(regexp="DANGEROUS|OBSCENE|QUALITY", message="举报类别只能是危险商品、淫秽物品或伪劣物品")
    private String category = "DANGEROUS";

    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category == null ? null : category.strip(); }

    @NotBlank(message="请填写举报原因")
    @Size(max=300, message="举报原因不能超过 300 字")
    @Pattern(regexp="[^\\p{Cntrl}&&[^\\r\\n]]*", message="举报原因包含不支持的字符")
    private String reason;

    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason == null ? null : reason.strip(); }
}
