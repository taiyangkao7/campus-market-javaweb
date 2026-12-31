package com.campus.market;

import java.util.Map;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;

/** In-memory credentials for this guarded test database, including Flyway's separate connection. */
final class TradeHttpConnectionSettings implements ApplicationContextInitializer<ConfigurableApplicationContext> {
    private final String username,password;
    TradeHttpConnectionSettings(String username,String password) {
        if(username==null || username.isBlank() || password==null)
            throw new IllegalArgumentException("独立验收库凭据不完整，请设置DB_USERNAME和DB_PASSWORD。");
        this.username=username;this.password=password;
    }
    @Override public void initialize(ConfigurableApplicationContext context) {
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("trade-test-connection-credentials",Map.of(
            "spring.datasource.username",username,"spring.datasource.password",password,
            "spring.flyway.user",username,"spring.flyway.password",password)));
    }
}
