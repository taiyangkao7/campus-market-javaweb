package com.campus.market;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties={
    "spring.datasource.url=jdbc:mysql://${DB_HOST:127.0.0.1}:${DB_PORT:3306}/campus_market_b1_test?connectionTimeZone=Asia/Shanghai",
    "spring.datasource.driver-class-name=com.mysql.cj.jdbc.Driver","spring.flyway.enabled=true",
    "spring.sql.init.mode=never","market.preview-seed=false","market.product-images.cleanup-enabled=false"})
@ActiveProfiles(value="mysql",inheritProfiles=false)
@EnabledIfSystemProperty(named="trade.moderation.entries.mysql",matches="true")
class TradeModerationEntryMySqlIntegrationTest extends TradeModerationEntryWebIntegrationTest {
    @BeforeAll static void guard(@Autowired JdbcTemplate jdbc) {
        assertThat(jdbc.queryForObject("SELECT DATABASE()",String.class)).isEqualTo("campus_market_b1_test");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE version='013' AND success=TRUE",Long.class)).isEqualTo(1);
    }
}
