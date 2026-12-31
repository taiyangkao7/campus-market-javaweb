package com.campus.market;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.env.MapPropertySource;
import static org.assertj.core.api.Assertions.*;

class TradeHttpConnectionSettingsTest {
    @Test void independentFlywayAndDatasourceReceiveTheSameExplicitCredentials() {
        try(var context=new GenericApplicationContext()) {
            new TradeHttpConnectionSettings("isolated_http_user","synthetic-secret").initialize(context);
            var environment=context.getEnvironment();
            assertThat(environment.getProperty("spring.datasource.username")).isEqualTo("isolated_http_user");
            assertThat(environment.getProperty("spring.flyway.user")).isEqualTo("isolated_http_user");
            assertThat(environment.getProperty("spring.datasource.password")).isEqualTo("synthetic-secret");
            assertThat(environment.getProperty("spring.flyway.password")).isEqualTo("synthetic-secret");
        }
    }
    @Test void ambientFlywayCredentialsCannotOverrideTheGuardedTestAccount() {
        try(var context=new GenericApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("ambient-test-values",Map.of(
                "spring.flyway.user","unrelated-user","spring.flyway.password","unrelated-password",
                "spring.datasource.username","unrelated-user","spring.datasource.password","unrelated-password")));
            new TradeHttpConnectionSettings("test-user","test-secret").initialize(context);
            assertThat(context.getEnvironment().getProperty("spring.flyway.user")).isEqualTo("test-user");
            assertThat(context.getEnvironment().getProperty("spring.datasource.password")).isEqualTo("test-secret");
        }
    }
    @Test void privateBootstrapPasswordCanBeExplicitlyEmpty() {
        try(var context=new GenericApplicationContext()) {
            new TradeHttpConnectionSettings("root","").initialize(context);
            assertThat(context.getEnvironment().getProperty("spring.flyway.password")).isEmpty();
            assertThat(context.getEnvironment().getProperty("spring.datasource.password")).isEmpty();
        }
    }
    @Test void credentialsDoNotReplaceUrlOrSchemaProtection() {
        try(var context=new GenericApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("unsafe-urls",Map.of(
                "spring.datasource.url","jdbc:mysql://127.0.0.1:3306/campus_market?connectionTimeZone=Asia/Shanghai",
                "spring.flyway.url","jdbc:mysql://127.0.0.1:3306/campus_market?connectionTimeZone=Asia/Shanghai")));
            new TradeHttpConnectionSettings("test-user","test-secret").initialize(context);
            assertThatThrownBy(()->new TradeHttpDatabaseGuard().initialize(context)).isInstanceOf(IllegalArgumentException.class);
        }
    }
    @Test void invalidCredentialsAreRejectedWithoutPrintingTheirValues() {
        assertThatThrownBy(()->new TradeHttpConnectionSettings(" ","secret-do-not-echo"))
            .isInstanceOf(IllegalArgumentException.class).hasMessageNotContaining("secret-do-not-echo");
        assertThatThrownBy(()->new TradeHttpConnectionSettings("test-user",null)).isInstanceOf(IllegalArgumentException.class);
    }
}
