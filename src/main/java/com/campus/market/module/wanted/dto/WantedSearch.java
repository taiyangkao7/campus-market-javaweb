package com.campus.market.module.wanted.dto;
import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import jakarta.validation.constraints.*;
import com.campus.market.common.page.PageRequest;

public record WantedSearch(@Size(max=80) String keyword,@Positive Long categoryId,@Positive Long areaId,
        @DecimalMin("0") @Digits(integer=8,fraction=2) BigDecimal minBudget,
        @DecimalMin("0") @Digits(integer=8,fraction=2) BigDecimal maxBudget,@Positive Integer page) {
    public WantedSearch { keyword=keyword == null || keyword.isBlank() ? null : keyword.strip(); }
    @AssertTrue(message="最低预算不能高于最高预算")
    public boolean isBudgetRangeValid() { return minBudget == null || maxBudget == null || minBudget.compareTo(maxBudget)<=0; }
    public PageRequest paging() { return PageRequest.of(page,null); }
    public String url(int targetPage) {
        var values=new LinkedHashMap<String,Object>();
        values.put("keyword",keyword); values.put("categoryId",categoryId); values.put("areaId",areaId);
        values.put("minBudget",minBudget); values.put("maxBudget",maxBudget); values.put("page",targetPage);
        StringBuilder url=new StringBuilder("/wanted/list?");
        values.forEach((key,value) -> { if(value != null) { if(url.charAt(url.length()-1)!='?') url.append('&');
            url.append(key).append('=').append(URLEncoder.encode(value.toString(),StandardCharsets.UTF_8)); } });
        return url.toString();
    }
}
