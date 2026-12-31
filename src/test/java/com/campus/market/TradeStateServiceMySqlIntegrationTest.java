package com.campus.market;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:mysql://"
        + "${DB_HOST:127.0.0.1}:${DB_PORT:3306}"
        + "/campus_market_b1_test"
        + "?useUnicode=true&characterEncoding=UTF-8"
        + "&connectionTimeZone=Asia/Shanghai",
    "spring.datasource.driver-class-name=com.mysql.cj.jdbc.Driver",
    "spring.flyway.enabled=true",
    "spring.sql.init.mode=never",
    "market.preview-seed=false"
})
@ActiveProfiles(value = "mysql", inheritProfiles = false)
@EnabledIfSystemProperty(named = "b1.mysql", matches = "true")
class TradeStateServiceMySqlIntegrationTest
    extends TradeStateServiceIntegrationTest {

    @BeforeAll
    static void prepareMySql(@Autowired JdbcTemplate jdbc) {
        String database = jdbc.queryForObject(
            "SELECT DATABASE()", String.class);

        if (!"campus_market_b1_test".equals(database)) {
            throw new IllegalStateException("当前连接不是B1测试库");
        }

        String version = jdbc.queryForObject(
            "SELECT VERSION()", String.class);

        jdbc.update("""
                INSERT IGNORE INTO meeting_areas (id, name)
                VALUES (1, 'B1交易测试区域')
                """);

        System.out.println("B1_MYSQL_DATABASE=" + database);
        System.out.println("B1_MYSQL_VERSION=" + version);
    }
}
