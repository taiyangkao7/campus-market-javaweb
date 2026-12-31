package com.campus.market.module.product.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.*;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.*;
import com.campus.market.common.api.*;
import com.campus.market.common.auth.*;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.module.product.image.ProductImageService;

@Controller
public class ProductImageController {
    private final ProductImageService images;
    private final SessionManager sessions;
    public ProductImageController(ProductImageService images,SessionManager sessions) {
        this.images=images; this.sessions=sessions;
    }
    @ResponseBody
    @PostMapping(value="/api/products/images",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<ProductImageService.Uploaded> upload(
            @RequestParam("file") MultipartFile file,MultipartHttpServletRequest request) {
        boolean unknown=request.getParameterMap().keySet().stream().anyMatch(key->!key.equals("_csrf"));
        if(unknown || request.getMultiFileMap().size()!=1 || request.getFiles("file").size()!=1)
            throw new BusinessException(ErrorCode.INVALID_ARGUMENT);
        return ApiResponse.success(images.upload(sessions.require(request),file));
    }
    @PublicEndpoint
    @GetMapping("/uploads/products/{name}")
    public ResponseEntity<byte[]> read(@PathVariable String name,HttpServletRequest request) {
        var image=images.read(sessions.current(request),name);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(image.contentType()))
            .cacheControl(CacheControl.noStore())
            .header("X-Content-Type-Options","nosniff")
            .header("Content-Disposition","inline")
            .body(image.bytes());
    }
}
