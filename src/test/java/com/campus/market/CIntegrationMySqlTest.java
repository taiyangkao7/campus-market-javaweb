package com.campus.market;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(properties={
    "spring.datasource.url=jdbc:mysql://127.0.0.1:${DB_PORT}/campus_market_c_integration_test?connectionTimeZone=Asia/Shanghai",
    "spring.flyway.enabled=true","spring.sql.init.mode=never","market.preview-seed=false",
    "market.product-images.cleanup-enabled=false","market.product-images.directory=target/c-integration-uploads"})
@ActiveProfiles(value="mysql",inheritProfiles=false)
@EnabledIfSystemProperty(named="c.mysql",matches="true")
class CIntegrationMySqlTest extends CIntegrationTest {
    @BeforeAll static void prepare(@Autowired JdbcTemplate jdbc) {
        if(!"campus_market_c_integration_test".equals(jdbc.queryForObject("SELECT DATABASE()",String.class)))
            throw new IllegalStateException("Not the isolated C integration database");
        jdbc.update("INSERT IGNORE INTO meeting_areas(id,name) VALUES(1,'integration area')");
    }
}
