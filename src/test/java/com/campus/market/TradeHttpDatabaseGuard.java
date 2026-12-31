package com.campus.market;

import java.util.regex.Pattern;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;

/** Validate before Flyway: this acceptance harness never connects to the member's application schema. */
public class TradeHttpDatabaseGuard implements ApplicationContextInitializer<ConfigurableApplicationContext> {
    static final String SCHEMA="campus_market_b_http_test";
    private static final Pattern URL=Pattern.compile("jdbc:mysql://127[.]0[.]0[.]1:([0-9]{1,5})/"+SCHEMA+"[?]connectionTimeZone=Asia/Shanghai");
    static void validate(String datasource,String flyway) {
        var match=URL.matcher(datasource==null?"":datasource);
        if(!match.matches() || Integer.parseInt(match.group(1))<1 || Integer.parseInt(match.group(1))>65535
                || (flyway!=null && !flyway.isBlank() && !datasource.equals(flyway)))
            throw new IllegalArgumentException("HTTP交易验收只允许本机独立库 campus_market_b_http_test，Flyway必须使用同一库。");
    }
    @Override public void initialize(ConfigurableApplicationContext context) {
        var environment=context.getEnvironment();
        validate(environment.getProperty("spring.datasource.url"),environment.getProperty("spring.flyway.url"));
        for(String name:new String[]{"spring.flyway.schemas","spring.flyway.default-schema"}) {
            String value=environment.getProperty(name);
            if(value!=null && !value.isBlank() && !value.equals(SCHEMA))
                throw new IllegalArgumentException("禁止通过Flyway schema配置切换验收数据库。");
        }
    }
}
