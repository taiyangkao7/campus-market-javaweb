package com.campus.market.module.wanted.dto;
import java.math.BigDecimal;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.*;

public class WantedForm {
    @NotBlank(message="请输入求购标题") @Size(max=120,message="标题不能超过120字")
    @Pattern(regexp="[^\\p{Cntrl}]*",message="标题不能含控制字符")
    private String title;
    @NotNull(message="请选择分类") @Positive private Long categoryId;
    @NotNull(message="请输入预算") @DecimalMin(value="0",message="预算不能为负数")
    @Digits(integer=8,fraction=2,message="预算最多8位整数和2位小数") private BigDecimal budget;
    @NotNull(message="请选择校园区域") @Positive private Long areaId;
    @NotBlank(message="请填写需求描述") @Size(max=2000,message="描述不能超过2000字")
    @Pattern(regexp="[\\P{Cntrl}\\r\\n]*",message="描述不能含非法控制字符")
    private String description;
    public String getTitle() { return title; }
    public void setTitle(String value) { title=clean(value); }
    public Long getCategoryId() { return categoryId; }
    public void setCategoryId(Long value) { categoryId=value; }
    public BigDecimal getBudget() { return budget; }
    public void setBudget(BigDecimal value) { budget=value; }
    public Long getAreaId() { return areaId; }
    public void setAreaId(Long value) { areaId=value; }
    public String getDescription() { return description; }
    public void setDescription(String value) { description=clean(value); }
    @JsonAnySetter public void unknown(String field,Object value) { throw new IllegalArgumentException("Unknown field"); }
    private static String clean(String value) { return value == null ? null : value.strip(); }
}
