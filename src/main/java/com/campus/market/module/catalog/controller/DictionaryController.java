package com.campus.market.module.catalog.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import com.campus.market.common.api.ApiResponse;
import com.campus.market.common.auth.PublicEndpoint;
import com.campus.market.module.catalog.service.DictionaryService;

@RestController
public class DictionaryController {
    private final DictionaryService dictionaries;

    public DictionaryController(DictionaryService dictionaries) { this.dictionaries = dictionaries; }

    @PublicEndpoint
    @GetMapping("/api/public/dictionaries")
    public ApiResponse<DictionaryService.Dictionaries> available() {
        return ApiResponse.success(dictionaries.available());
    }
}
