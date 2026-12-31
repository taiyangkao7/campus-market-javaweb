package com.campus.market;

import org.junit.jupiter.api.Test;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.mock.env.MockEnvironment;
import static org.assertj.core.api.Assertions.*;

class TradeHttpDatabaseGuardTest {
    private static final String URL="jdbc:mysql://127.0.0.1:3307/campus_market_b_http_test?connectionTimeZone=Asia/Shanghai";
    @Test void acceptsOnlyDedicatedSchemaAndSameFlywayConnection() {
        assertThatCode(()->TradeHttpDatabaseGuard.validate(URL,null)).doesNotThrowAnyException();
        assertThatCode(()->TradeHttpDatabaseGuard.validate(URL,URL)).doesNotThrowAnyException();
    }
    @Test void rejectsBusinessOtherSchemaRemoteAndInvalidPorts() {
        for(String bad:new String[]{URL.replace("campus_market_b_http_test","campus_market"),
                URL.replace("campus_market_b_http_test","campus_market_b_performance_test"),URL.replace("127.0.0.1","example.org"),
                URL.replace(":3307",":0"),URL.replace(":3307",":65536"),URL+"&sessionVariables=sql_mode=''","jdbc:h2:mem:test",""})
            assertThatThrownBy(()->TradeHttpDatabaseGuard.validate(bad,null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->TradeHttpDatabaseGuard.validate(null,null)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void rejectsSeparateFlywayConnection() {
        assertThatThrownBy(()->TradeHttpDatabaseGuard.validate(URL,URL.replace("_b_http_test","")))
            .isInstanceOf(IllegalArgumentException.class);
    }
    @Test void rejectsSchemaOverridesBeforeRefresh() {
        for(String key:new String[]{"spring.flyway.schemas","spring.flyway.default-schema"}) {
            try(var context=new GenericApplicationContext()) {
                context.setEnvironment(new MockEnvironment().withProperty("spring.datasource.url",URL).withProperty(key,"campus_market"));
                assertThatThrownBy(()->new TradeHttpDatabaseGuard().initialize(context)).isInstanceOf(IllegalArgumentException.class);
                assertThat(context.isActive()).isFalse();
            }
        }
    }
}
