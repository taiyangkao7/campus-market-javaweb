package com.campus.market;
import java.sql.Timestamp;
import java.util.concurrent.*;
import javax.sql.DataSource;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.module.trade.repository.TradeRepository;
import static org.mockito.Mockito.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import com.campus.market.module.statistics.repository.StatisticsChartRepository;
import static org.assertj.core.api.Assertions.*;
@SpringBootTest(properties={
    "spring.datasource.url=jdbc:mysql://${DB_HOST:127.0.0.1}:${DB_PORT:3306}/campus_market_b1_test?connectionTimeZone=Asia/Shanghai",
    "spring.datasource.driver-class-name=com.mysql.cj.jdbc.Driver","spring.flyway.enabled=true",
    "spring.sql.init.mode=never","market.preview-seed=false","market.product-images.cleanup-enabled=false"})
@ActiveProfiles(value="mysql",inheritProfiles=false)
@EnabledIfSystemProperty(named="b3.mysql",matches="true")
class OrderWorkflowMySqlIntegrationTest extends OrderWorkflowIntegrationTest {
    @Autowired StatisticsChartRepository statistics;
    @Autowired DataSource dataSource;
    @MockitoSpyBean TradeRepository tradeRows;
    @BeforeEach @AfterEach void resetTradeRows() {reset(tradeRows);}

    @BeforeAll static void guard(@Autowired JdbcTemplate jdbc) {
        assertThat(jdbc.queryForObject("SELECT DATABASE()",String.class)).isEqualTo("campus_market_b1_test");
        assertThat(jdbc.queryForObject("SELECT @@transaction_isolation",String.class)).isEqualTo("REPEATABLE-READ");
        jdbc.update("INSERT IGNORE INTO meeting_areas(id,name) VALUES(1,'B3隔离测试区域')");
        assertThat(jdbc.queryForObject("""
            SELECT DATETIME_PRECISION FROM information_schema.columns
            WHERE table_schema=DATABASE() AND table_name='products' AND column_name='sold_at'
            """,Integer.class)).isEqualTo(6);
    }
    void nextSecond() throws Exception {
        long end=System.nanoTime()+2_000_000_000L;
        while(System.currentTimeMillis()%1000>100 && System.nanoTime()<end) Thread.sleep(5);
    }
    @Test void realCompletionInTheResetSecondWritesMicrosecondsAndIsCounted() throws Exception {
        for(int i=0;i<3;i++) {
            long product=PRODUCT+i;if(i>0) product(product);
            long order=states.createOrder(BUYER,product).orderId();states.acceptOrder(SELLER,order);
            jdbc.update("UPDATE products SET created_at='2020-01-01 12:00:00' WHERE id=?",product);
            nextSecond();statistics.recordReset(ADMIN.id());Thread.sleep(2);states.completeOrder(BUYER,order);
            Timestamp sold=jdbc.queryForObject("SELECT sold_at FROM products WHERE id=?",Timestamp.class,product);
            Timestamp reset=statistics.lastResetAt();
            if(sold.toInstant().getEpochSecond()==reset.toInstant().getEpochSecond()) {
                assertThat(sold).isAfter(reset);assertThat(statistics.totalSold()).isEqualTo(1);
                assertThat(statistics.soldProductsCreatedBeforeReset()).isEqualTo(1);return;
            }
        }
        org.junit.jupiter.api.Assertions.fail("Could not arrange the same-second completion fixture");
    }
    @ParameterizedTest
    @CsvSource({"buyer,false","buyer,true","seller,false","seller,true"})
    void accountRevocationWhileWaitingBlocksTheNewActions(String party,boolean credentials) throws Exception {
        long id=create();
        boolean complete=party.equals("buyer");
        if(complete) states.acceptOrder(SELLER,id);
        var actor=complete?BUYER:SELLER;
        var entered=new CountDownLatch(1);
        doAnswer(call->{entered.countDown();return call.callRealMethod();}).when(tradeRows).lockProduct(PRODUCT);
        var pool=Executors.newSingleThreadExecutor();
        try(var holder=dataSource.getConnection()) {
            holder.setAutoCommit(false);
            try(var stmt=holder.prepareStatement("SELECT id FROM products WHERE id=? FOR UPDATE")) {
                stmt.setLong(1,PRODUCT);try(var row=stmt.executeQuery()){assertThat(row.next()).isTrue();}
            }
            var action=pool.submit(()->{
                try {if(complete) states.completeOrder(actor,id);else states.acceptOrder(actor,id);return (ErrorCode)null;}
                catch(BusinessException failure){return failure.error();}
            });
            assertThat(entered.await(5,TimeUnit.SECONDS)).isTrue();
            assertThat(action.isDone()).isFalse();
            jdbc.update(credentials?"UPDATE users SET credential_version=credential_version+1 WHERE id=?"
                :"UPDATE users SET enabled=FALSE WHERE id=?",actor.id());
            holder.commit();
            assertThat(action.get(10,TimeUnit.SECONDS)).isEqualTo(ErrorCode.LOGIN_REQUIRED);
            productState("ORDERED",id);
            assertThat(text("SELECT status FROM orders WHERE id=?",id)).isEqualTo(complete?"WAITING_HANDOVER":"PENDING_CONFIRMATION");
            assertThat(jdbc.queryForObject("SELECT sold_at FROM products WHERE id=?",Timestamp.class,PRODUCT)).isNull();
        } finally {pool.shutdownNow();assertThat(pool.awaitTermination(10,TimeUnit.SECONDS)).isTrue();}
    }
}
