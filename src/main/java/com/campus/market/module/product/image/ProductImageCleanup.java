package com.campus.market.module.product.image;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.*;

@Configuration
@EnableScheduling
@ConditionalOnProperty(name="market.product-images.cleanup-enabled",havingValue="true",matchIfMissing=true)
public class ProductImageCleanup {
    private static final Logger log=LoggerFactory.getLogger(ProductImageCleanup.class);
    private final ProductImageService images;
    public ProductImageCleanup(ProductImageService images) { this.images=images; }
    @Scheduled(initialDelay=60000,fixedDelay=3600000)
    public void cleanup() {
        try { images.purgeExpired(); }
        catch(RuntimeException failure) { log.warn("Expired product image cleanup postponed: {}",failure.getClass().getSimpleName()); }
    }
}
