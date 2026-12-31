package com.campus.market;

import java.util.regex.Pattern;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;

/** Runs before the datasource/Flyway beans: the benchmark can never target the application database. */
public class PerformanceDatabaseGuard implements ApplicationContextInitializer<ConfigurableApplicationContext> {
    private static final Pattern URL = Pattern.compile(
        "jdbc:mysql://127[.]0[.]0[.]1:([0-9]{1,5})/campus_market_b_performance_test[?]connectionTimeZone=Asia/Shanghai");

    static void validate(String url) {
        var match = URL.matcher(url == null ? "" : url);
        if (!match.matches() || Integer.parseInt(match.group(1)) < 1 || Integer.parseInt(match.group(1)) > 65535) {
            throw new IllegalArgumentException("性能测试只允许本机独立库 campus_market_b_performance_test，禁止指向业务库。");
        }
    }

    @Override public void initialize(ConfigurableApplicationContext context) {
        validate(context.getEnvironment().getProperty("spring.datasource.url"));
    }
}
