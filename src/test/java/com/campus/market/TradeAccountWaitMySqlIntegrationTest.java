package com.campus.market;

import java.util.concurrent.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.auth.SessionUser;
import com.campus.market.common.status.Role;
import com.campus.market.module.trade.repository.TradeRepository;
import com.campus.market.module.trade.service.TradeStateService;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;

@SpringBootTest(properties={
    "spring.datasource.url=jdbc:mysql://${DB_HOST:127.0.0.1}:${DB_PORT:3306}/campus_market_b1_test?useUnicode=true&characterEncoding=UTF-8&connectionTimeZone=Asia/Shanghai",
    "spring.datasource.driver-class-name=com.mysql.cj.jdbc.Driver",
    "spring.flyway.enabled=true","spring.sql.init.mode=never",
    "market.preview-seed=false","market.product-images.cleanup-enabled=false"})
@ActiveProfiles("mysql")
@EnabledIfSystemProperty(named="b2.review.mysql",matches="true")
class TradeAccountWaitMySqlIntegrationTest {
    static final long PRODUCT=850010,SELLER=850001,BUYER=850002;
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    @Autowired TradeStateService states;
    @Autowired PlatformTransactionManager transactions;
    @MockitoSpyBean TradeRepository trades;

    @BeforeAll static void guard(@Autowired JdbcTemplate jdbc) {
        assertThat(jdbc.queryForObject("SELECT DATABASE()",String.class)).isEqualTo("campus_market_b1_test");
        assertThat(jdbc.queryForObject("SELECT @@transaction_isolation",String.class)).isEqualTo("REPEATABLE-READ");
        jdbc.update("INSERT IGNORE INTO meeting_areas(id,name) VALUES(1,'B2并发回归区域')");
    }
    @BeforeEach void fixtures() {
        clean();
        jdbc.update("""
            INSERT INTO users(id,account,password_hash,nickname,enabled) VALUES
            (850001,'review_seller','TEST_ONLY','并发卖家',TRUE),(850002,'review_buyer','TEST_ONLY','并发买家',TRUE)
            """);
        jdbc.update("""
            INSERT INTO products(id,seller_id,title,category_id,area_id,price,description,audit_status,trade_status)
            VALUES(850010,850001,'等待停用回归商品',1,1,8,'独立测试夹具','APPROVED','ON_SALE')
            """);
    }
    @AfterEach void clean() {
        reset(trades);
        jdbc.update("UPDATE products SET current_order_id=NULL WHERE id IN(850010,850011)");
        jdbc.update("DELETE FROM order_action_logs WHERE order_id IN(SELECT id FROM orders WHERE product_id IN(850010,850011))");
        jdbc.update("DELETE FROM orders WHERE product_id IN(850010,850011)");
        jdbc.update("DELETE FROM products WHERE id IN(850010,850011)");
        jdbc.update("DELETE FROM users WHERE id IN(850001,850002)");
    }

    @ParameterizedTest
    @CsvSource({"buyer,false","seller,false","buyer,true","seller,true","buyer-credentials,false","buyer-credentials,true"})
    void revocationWhileProductLockIsHeldCannotUseAnOldAccountSnapshot(String party,boolean outerTransaction) throws Exception {
        var entered=new CountDownLatch(1);
        doAnswer(call->{entered.countDown();return call.callRealMethod();}).when(trades).lockProduct(PRODUCT);
        var executor=Executors.newSingleThreadExecutor();
        try(var holder=dataSource.getConnection()) {
            holder.setAutoCommit(false);
            try(var statement=holder.prepareStatement("SELECT id FROM products WHERE id=? FOR UPDATE")) {
                statement.setLong(1,PRODUCT);
                try(var row=statement.executeQuery()) {assertThat(row.next()).isTrue();}
            }
            var order=executor.submit(()->{
                try {
                    var actor=new SessionUser(BUYER,"并发买家",Role.USER);
                    if(outerTransaction) {
                        var tx=new TransactionTemplate(transactions);
                        tx.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
                        tx.execute(status->states.createOrder(actor,PRODUCT));
                    } else states.createOrder(actor,PRODUCT);
                    return (ErrorCode)null;
                } catch(com.campus.market.common.exception.BusinessException exception) {return exception.error();}
            });
            assertThat(entered.await(5,TimeUnit.SECONDS)).as("下单已完成首次身份读取并进入商品锁等待点").isTrue();
            assertThat(order.isDone()).isFalse();
            long disabled=party.equals("seller")?SELLER:BUYER;
            String revokeSql=party.equals("buyer-credentials")
                ? "UPDATE users SET credential_version=credential_version+1 WHERE id=?"
                : "UPDATE users SET enabled=FALSE WHERE id=?";
            assertThat(jdbc.update(revokeSql,disabled)).isEqualTo(1);
            // The administrative UPDATE has committed before the product lock is released.
            holder.commit();
            assertThat(order.get(10,TimeUnit.SECONDS)).isEqualTo(party.equals("seller")?ErrorCode.STATE_CONFLICT:ErrorCode.LOGIN_REQUIRED);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM orders WHERE product_id=850010",Long.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM order_action_logs WHERE actor_id=850002",Long.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT trade_status FROM products WHERE id=850010",String.class)).isEqualTo("ON_SALE");
            assertThat(jdbc.queryForObject("SELECT current_order_id FROM products WHERE id=850010",Long.class)).isNull();
        } finally {
            executor.shutdownNow();
            assertThat(executor.awaitTermination(10,TimeUnit.SECONDS)).isTrue();
        }
    }
    @Test void oppositeParticipantsOnDifferentProductsUseOneAccountLockOrder() throws Exception {
        jdbc.update("""
            INSERT INTO products(id,seller_id,title,category_id,area_id,price,description,audit_status,trade_status)
            VALUES(850011,850002,'另一件并发商品',1,1,9,'独立测试夹具','APPROVED','ON_SALE')
            """);
        var bothProductsLocked=new CyclicBarrier(2);
        doAnswer(call->{
            var product=call.callRealMethod();
            bothProductsLocked.await(5,TimeUnit.SECONDS);
            return product;
        }).when(trades).lockProduct(anyLong());
        var executor=Executors.newFixedThreadPool(2);
        try {
            var first=executor.submit(()->states.createOrder(new SessionUser(BUYER,"并发买家",Role.USER),PRODUCT));
            var second=executor.submit(()->states.createOrder(new SessionUser(SELLER,"并发卖家",Role.USER),850011));
            assertThat(first.get(10,TimeUnit.SECONDS).orderId()).isPositive();
            assertThat(second.get(10,TimeUnit.SECONDS).orderId()).isPositive();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM orders WHERE product_id IN(850010,850011)",Long.class)).isEqualTo(2);
        } finally {
            executor.shutdownNow();
            assertThat(executor.awaitTermination(10,TimeUnit.SECONDS)).isTrue();
        }
    }

}
