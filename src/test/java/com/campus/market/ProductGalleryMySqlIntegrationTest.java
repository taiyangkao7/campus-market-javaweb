package com.campus.market;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/** Opt-in: the existing isolated B1 test database, never campus_market. */
@SpringBootTest(properties={
    "spring.datasource.url=jdbc:mysql://${DB_HOST:127.0.0.1}:${DB_PORT:3306}/campus_market_b1_test?useUnicode=true&characterEncoding=UTF-8&connectionTimeZone=Asia/Shanghai",
    "spring.datasource.driver-class-name=com.mysql.cj.jdbc.Driver",
    "spring.flyway.enabled=true","spring.sql.init.mode=never",
    "market.preview-seed=false","market.product-images.cleanup-enabled=false"})
@ActiveProfiles(value="mysql",inheritProfiles=false)
@EnabledIfSystemProperty(named="b2.mysql",matches="true")
class ProductGalleryMySqlIntegrationTest extends ProductGalleryIntegrationTest {
    @BeforeAll static void guard(@Autowired JdbcTemplate jdbc) {
        String database=jdbc.queryForObject("SELECT DATABASE()",String.class);
        if(!"campus_market_b1_test".equals(database)) throw new IllegalStateException("当前连接不是隔离测试库");
        jdbc.update("INSERT IGNORE INTO meeting_areas(id,name) VALUES(1,'B2多图测试区域')");
        System.out.println("B2_MYSQL_DATABASE="+database);
        System.out.println("B2_MYSQL_VERSION="+jdbc.queryForObject("SELECT VERSION()",String.class));
    }
}
