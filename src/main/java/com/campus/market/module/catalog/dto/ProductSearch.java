package com.campus.market.module.catalog.dto;

import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import jakarta.validation.constraints.*;
import com.campus.market.common.page.PageRequest;

/** Only filtering fields; visibility is always imposed in the repository. */
public record ProductSearch(
        @Positive Long categoryId,
        @Size(max = 80) String keyword,
        @DecimalMin("0") @Digits(integer = 8, fraction = 2) BigDecimal minPrice,
        @DecimalMin("0") @Digits(integer = 8, fraction = 2) BigDecimal maxPrice,
        @Positive Long areaId,
        @Positive Integer page,
        String sort,
        @Size(max = 80) String courseName,
        @Size(max = 80) String major,
        @Size(max = 40) String edition) {
    public ProductSearch {
        keyword = clean(keyword); courseName = clean(courseName); major = clean(major); edition = clean(edition);
        sort = clean(sort);
        if (sort == null) sort = "latest";
    }
    @AssertTrue(message = "最低价格不能高于最高价格")
    public boolean isPriceRangeValid() { return minPrice == null || maxPrice == null || minPrice.compareTo(maxPrice) <= 0; }
    @AssertTrue(message = "请选择有效排序方式")
    public boolean isSortValid() { return "latest".equals(sort) || "popular".equals(sort); }
    public PageRequest paging() { return PageRequest.of(page, null); }
    public boolean filtered() {
        return categoryId != null || keyword != null || minPrice != null || maxPrice != null
                || areaId != null || courseName != null || major != null || edition != null;
    }
    public String url(String path, int targetPage) { return url(path, targetPage, sort, categoryId); }
    public String sortUrl(String path, String targetSort) { return url(path, 1, targetSort, categoryId); }
    public String categoryUrl(String path, Long targetCategory) { return url(path, 1, sort, targetCategory); }
    private String url(String path, int targetPage, String targetSort, Long targetCategory) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("keyword", keyword); values.put("categoryId", targetCategory);
        values.put("minPrice", minPrice); values.put("maxPrice", maxPrice); values.put("areaId", areaId);
        values.put("courseName", courseName); values.put("major", major); values.put("edition", edition);
        values.put("sort", targetSort); values.put("page", targetPage);
        StringBuilder url = new StringBuilder(path).append('?');
        values.forEach((key, value) -> {
            if (value != null) {
                if (url.charAt(url.length() - 1) != '?') url.append('&');
                url.append(key).append('=').append(URLEncoder.encode(value.toString(), StandardCharsets.UTF_8));
            }
        });
        return url.toString();
    }
    private static String clean(String value) { return value == null || value.isBlank() ? null : value.strip(); }
}
