package com.campus.market.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.web.ErrorResponder;

@Configuration
public class SecurityConfig {
    @Bean
    public HttpSessionCsrfTokenRepository csrfTokenRepository() { return new HttpSessionCsrfTokenRepository(); }

    @Bean
    public PasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(); }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, ErrorResponder errors,
                                                   HttpSessionCsrfTokenRepository csrfTokens) throws Exception {
        return http
                // MVC 拦截器对 Controller 默认要求登录，并从数据库复核账号启停及角色。
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                .csrf(csrf -> csrf.csrfTokenRepository(csrfTokens))
                .formLogin(form -> form.disable())
                .httpBasic(basic -> basic.disable())
                .logout(logout -> logout.disable())
                .requestCache(cache -> cache.disable())
                .exceptionHandling(exceptions -> exceptions.accessDeniedHandler((request, response, exception) ->
                        errors.send(request, response, exception instanceof CsrfException
                                ? ErrorCode.INVALID_CSRF : ErrorCode.FORBIDDEN)))
                .headers(headers -> headers.frameOptions(frame -> frame.deny()))
                .build();
    }
}
