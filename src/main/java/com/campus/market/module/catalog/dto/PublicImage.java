package com.campus.market.module.catalog.dto;
public final class PublicImage {
    public static final String PLACEHOLDER = "/images/product-placeholder.svg";
    private PublicImage() { }
    public static String safeUrl(String path) {
        // Accept same-origin generated paths only; no schemes, remote tracking or traversal.
        if (path != null && path.matches("/(images/[A-Za-z0-9_/-]+\\.(?i:png|jpe?g|webp|gif|svg)|uploads/[A-Za-z0-9_/-]+\\.(?i:png|jpe?g|webp|gif))")
                && !path.contains("//")) return path;
        return PLACEHOLDER;
    }
}
