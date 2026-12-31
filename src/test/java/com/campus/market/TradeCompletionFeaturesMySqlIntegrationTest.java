package com.campus.market;

import javax.sql.DataSource;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.module.trade.repository.TradeRepository;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(properties={
    "spring.datasource.url=jdbc:mysql://${DB_HOST:127.0.0.1}:${DB_PORT:3306}/campus_market_b1_test?connectionTimeZone=Asia/Shanghai",
    "spring.datasource.driver-class-name=com.mysql.cj.jdbc.Driver","spring.flyway.enabled=true",
    "spring.sql.init.mode=never","market.preview-seed=false","market.product-images.cleanup-enabled=false"})
@ActiveProfiles(value="mysql",inheritProfiles=false)
@EnabledIfSystemProperty(named="b456.mysql",matches="true")
class TradeCompletionFeaturesMySqlIntegrationTest extends TradeCompletionFeaturesIntegrationTest {
    @Autowired DataSource dataSource;@MockitoSpyBean TradeRepository tradeRows;
    @BeforeEach @AfterEach void resetTrades() {reset(tradeRows);}
    @BeforeAll static void guard(@Autowired JdbcTemplate jdbc) {
        assertThat(jdbc.queryForObject("SELECT DATABASE()",String.class)).isEqualTo("campus_market_b1_test");
        assertThat(jdbc.queryForObject("SELECT @@transaction_isolation",String.class)).isEqualTo("REPEATABLE-READ");
        jdbc.update("INSERT IGNORE INTO meeting_areas(id,name) VALUES(1,'测试交接区')");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE version='011' AND success=TRUE",Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE version='012' AND success=TRUE",Long.class)).isEqualTo(1);
    }
    @ParameterizedTest @CsvSource({"admin,false","admin,true","counterparty,false","counterparty,true","buyer,true"})
    void revocationDuringProductWaitUsesCurrentAccountRows(String who,boolean credentials) throws Exception {
        long id=waiting();var entered=new CountDownLatch(1);
        doAnswer(call->{entered.countDown();return call.callRealMethod();}).when(tradeRows).lockProduct(PRODUCT);
        long target=who.equals("admin")?ADMIN.id():who.equals("counterparty")?SELLER.id():BUYER.id();
        var pool=Executors.newSingleThreadExecutor();
        try(var lock=dataSource.getConnection()) {
            lock.setAutoCommit(false);
            try(var s=lock.prepareStatement("SELECT id FROM products WHERE id=? FOR UPDATE")) {
                s.setLong(1,PRODUCT);try(var rows=s.executeQuery()){assertThat(rows.next()).isTrue();}
            }
            var action=pool.submit(()->{
                try {
                    if(who.equals("admin")) states.forceOffShelf(ADMIN,PRODUCT,"违规");
                    else if(who.equals("buyer")) states.requestAppointment(BUYER,id,AREA,future(1),"预约");
                    else contacts.get(BUYER,id);
                    return (ErrorCode)null;
                } catch(BusinessException failure) {return failure.error();}
            });
            assertThat(entered.await(5,TimeUnit.SECONDS)).isTrue();assertThat(action.isDone()).isFalse();
            jdbc.update(credentials?"UPDATE users SET credential_version=credential_version+1 WHERE id=?":"UPDATE users SET enabled=FALSE WHERE id=?",target);
            lock.commit();
            // A counterparty credential change does not disable their current profile; only account disabling revokes it.
            ErrorCode expected=who.equals("counterparty")?(credentials?null:ErrorCode.FORBIDDEN):ErrorCode.LOGIN_REQUIRED;
            assertThat(action.get(15,TimeUnit.SECONDS)).isEqualTo(expected);productState("ORDERED",id);
            assertThat(number("SELECT COUNT(*) FROM trade_moderation_logs WHERE product_id=?",PRODUCT)).isZero();
        } finally {pool.shutdownNow();assertThat(pool.awaitTermination(10,TimeUnit.SECONDS)).isTrue();}
    }
}
