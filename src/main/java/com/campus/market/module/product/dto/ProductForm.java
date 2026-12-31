package com.campus.market.module.product.dto;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.*;

public class ProductForm {

    @NotBlank(message = "请输入商品标题")
    @Size(max = 120, message = "标题不能超过120字")
    @Pattern(
        regexp = "[^\\p{Cntrl}]*",
        message = "标题不能含控制字符")
    private String title;

    @NotNull(message = "请选择商品分类")
    @Positive(message = "商品分类编号不正确")
    private Long categoryId;

    @NotNull(message = "请选择校园区域")
    @Positive(message = "校园区域编号不正确")
    private Long areaId;

    @Min(value=1,message="楼栋请选择1至15栋")
    @Max(value=15,message="楼栋请选择1至15栋")
    @com.fasterxml.jackson.databind.annotation.JsonDeserialize(using=BuildingNumber.class)
    private Integer building;

    @NotNull(message = "请输入商品价格")
    @DecimalMin(value = "0", message = "价格不能为负数")
    @Digits(
        integer = 8,
        fraction = 2,
        message = "价格最多8位整数和2位小数")
    private BigDecimal price;

    @NotBlank(message = "请填写商品成色")
    @Size(max = 40, message = "成色说明不能超过40字")
    @Pattern(
        regexp = "[^\\p{Cntrl}]*",
        message = "成色说明不能含控制字符")
    private String conditionText;

    @NotBlank(message = "请填写商品描述")
    @Size(max = 2000, message = "商品描述不能超过2000字")
    @Pattern(
        regexp = "[\\P{Cntrl}\\r\\n]*",
        message = "商品描述不能含非法控制字符")
    private String description;

    @Size(max = 500, message = "图片路径过长")
    @Pattern(
        regexp = "[^\\p{Cntrl}]*",
        message = "图片路径不正确")
    private String imagePath;

    @Size(max = 5, message = "每件商品最多5张图片")
    private List<@NotBlank @Size(max = 160) String> imagePaths = new ArrayList<>();

    public List<String> getImagePaths() { return imagePaths; }
    public void setImagePaths(List<String> values) {
        imagePaths = values == null ? new ArrayList<>() : new ArrayList<>(values);
    }


    @Size(max = 80, message = "课程名称不能超过80字")
    @Pattern(
        regexp = "[^\\p{Cntrl}]*",
        message = "课程名称不能含控制字符")
    private String courseName;

    @Size(max = 80, message = "专业名称不能超过80字")
    @Pattern(
        regexp = "[^\\p{Cntrl}]*",
        message = "专业名称不能含控制字符")
    private String major;

    @Size(max = 40, message = "教材版本不能超过40字")
    @Pattern(
        regexp = "[^\\p{Cntrl}]*",
        message = "教材版本不能含控制字符")
    private String edition;

    @Size(max = 20, message = "ISBN不能超过20个字符")
    @Pattern(
        regexp = "[^\\p{Cntrl}]*",
        message = "ISBN不能含控制字符")
    private String isbn;

    public String getTitle() { return title; }
    public void setTitle(String value) { title = clean(value); }

    public Long getCategoryId() { return categoryId; }
    public void setCategoryId(Long value) { categoryId = value; }

    public Long getAreaId() { return areaId; }
    public void setAreaId(Long value) { areaId = value; }

    public Integer getBuilding() { return building; }
    public void setBuilding(Integer value) { building=value; }

    public BigDecimal getPrice() { return price; }
    public void setPrice(BigDecimal value) { price = value; }

    public String getConditionText() { return conditionText; }
    public void setConditionText(String value) {
        conditionText = clean(value);
    }

    public String getDescription() { return description; }
    public void setDescription(String value) {
        description = clean(value);
    }

    public String getImagePath() { return imagePath; }
    public void setImagePath(String value) {
        imagePath = clean(value);
    }

    public String getCourseName() { return courseName; }
    public void setCourseName(String value) {
        courseName = clean(value);
    }

    public String getMajor() { return major; }
    public void setMajor(String value) { major = clean(value); }

    public String getEdition() { return edition; }
    public void setEdition(String value) { edition = clean(value); }

    public String getIsbn() { return isbn; }
    public void setIsbn(String value) { isbn = clean(value); }

    @JsonAnySetter
    public void unknown(String field, Object value) {
        throw new IllegalArgumentException("Unknown field");
    }

    private static String clean(String value) {
        if (value == null) {
            return null;
        }
        String cleaned = value.strip();
        return cleaned.isEmpty() ? null : cleaned;
    }

    public static class BuildingNumber extends com.fasterxml.jackson.databind.JsonDeserializer<Integer> {
        @Override public Integer deserialize(com.fasterxml.jackson.core.JsonParser p,
                com.fasterxml.jackson.databind.DeserializationContext c) throws java.io.IOException {
            if(!p.isExpectedNumberIntToken()) throw com.fasterxml.jackson.databind.JsonMappingException.from(p,"Integer building required");
            return p.getIntValue();
        }
    }
}
