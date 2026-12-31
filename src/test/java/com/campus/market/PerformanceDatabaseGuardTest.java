package com.campus.market;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class PerformanceDatabaseGuardTest {
    private static final String PREFIX = "jdbc:mysql://127.0.0.1:";
    private static final String SUFFIX = "/campus_market_b_performance_test?connectionTimeZone=Asia/Shanghai";

    @Test void acceptsOnlyTheDedicatedLocalSchema() {
        assertThatCode(() -> PerformanceDatabaseGuard.validate(PREFIX + "3306" + SUFFIX)).doesNotThrowAnyException();
        assertThatCode(() -> PerformanceDatabaseGuard.validate(PREFIX + "3307" + SUFFIX)).doesNotThrowAnyException();
    }
    @Test void rejectsApplicationOtherTestAndRemoteDatabases() {
        for (String url : new String[]{PREFIX + "3306/campus_market?connectionTimeZone=Asia/Shanghai",
                PREFIX + "3306/campus_market_b1_test?connectionTimeZone=Asia/Shanghai",
                "jdbc:mysql://example.org:3306" + SUFFIX, "jdbc:h2:mem:preview", ""}) {
            assertThatThrownBy(() -> PerformanceDatabaseGuard.validate(url)).isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> PerformanceDatabaseGuard.validate(null)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void rejectsConnectionOverridesAndMultipleHosts() {
        for (String url : new String[]{PREFIX + "3306" + SUFFIX + "&sessionVariables=sql_mode=''",
                "jdbc:mysql://127.0.0.1:3306,example.org:3306" + SUFFIX,
                PREFIX + "3306/campus_market_b_performance_test/../campus_market?connectionTimeZone=Asia/Shanghai"}) {
            assertThatThrownBy(() -> PerformanceDatabaseGuard.validate(url)).isInstanceOf(IllegalArgumentException.class);
        }
    }
    @Test void rejectsInvalidPorts() {
        for (String port : new String[]{"0", "65536", "999999", "abc", "-1"}) {
            assertThatThrownBy(() -> PerformanceDatabaseGuard.validate(PREFIX + port + SUFFIX))
                .isInstanceOf(IllegalArgumentException.class);
        }
    }
}
