package com.campus.market.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import com.campus.market.common.auth.AuthenticationInterceptor;

@Configuration
public class WebMvcConfig implements WebMvcConfigurer {
    private final AuthenticationInterceptor authentication;

    public WebMvcConfig(AuthenticationInterceptor authentication) { this.authentication = authentication; }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(authentication).excludePathPatterns("/error", "/css/**", "/js/**", "/images/**", "/favicon.ico");
    }
}
