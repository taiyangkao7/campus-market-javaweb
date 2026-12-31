package com.campus.market;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.auth.SessionUser;
import com.campus.market.common.exception.BusinessException;
import com.campus.market.common.status.Role;
import com.campus.market.module.trade.service.TradeStateService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 审核退回问题二：管理员在「等待商品行锁」期间被停用，释放锁后不得继续执行强制下架。
 * 用两条真实连接制造竞争：A 持商品行锁 → B 调 forceOff 阻塞 → A 停用管理员并提交 → B 醒来必须被拒。
 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:force_off_revocation_test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=15000")
@ActiveProfiles("preview")
class ForceOffRevocationTest {

    @Autowired DataSource dataSource;
    @Autowired JdbcTemplate jdbc;
    @Autowired TradeStateService states;

    @BeforeEach
    void seed() {
        jdbc.update("DELETE FROM product_reports");
        jdbc.update("DELETE FROM product_messages");
        jdbc.update("DELETE FROM favorites");
        jdbc.update("DELETE FROM orders");
        jdbc.update("DELETE FROM products");
        jdbc.update("DELETE FROM users");
        jdbc.update("DELETE FROM categories WHERE id >= 900");
        jdbc.update("DELETE FROM meeting_areas WHERE id >= 900");
        jdbc.update("INSERT INTO categories (id, name, enabled) VALUES (901, '下架测试分类', TRUE)");
        jdbc.update("INSERT INTO meeting_areas (id, name, enabled) VALUES (911, '下架测试区域', TRUE)");
        jdbc.update("INSERT INTO users (id, account, password_hash, nickname, role, enabled) VALUES "
                + "(2, 'revokeadmin', 'x', '管理员', 'ADMIN', TRUE), "
                + "(3, 'sellersb', 'x', '卖家', 'USER', TRUE)");
        jdbc.update("INSERT INTO products (id, seller_id, title, category_id, area_id, price, description, audit_status, trade_status) "
                + "VALUES (601, 3, '被举报商品', 901, 911, 9.00, '描述', 'APPROVED', 'ON_SALE')");
    }

    @Test
    void administratorDisabledWhileWaitingForProductLockCannotForceOff() throws Exception {
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try (Connection holder = dataSource.getConnection()) {
            holder.setAutoCommit(false);
            try (PreparedStatement lock = holder.prepareStatement("SELECT id FROM products WHERE id = 601 FOR UPDATE")) {
                lock.executeQuery();
            }

            Future<?> call = pool.submit(() -> {
                assertThatThrownBy(() -> states.forceOffShelf(new SessionUser(2, "管理员", Role.ADMIN, 0), 601, "等待期间被停用"))
                        .isInstanceOfSatisfying(BusinessException.class,
                                e -> assertThat(e.error()).isEqualTo(ErrorCode.LOGIN_REQUIRED));
                return null;
            });

            Thread.sleep(600);
            assertThat(call.isDone()).as("forceOff 应当阻塞在商品行锁等待上").isFalse();

            try (Statement disable = holder.createStatement()) {
                disable.executeUpdate("UPDATE users SET enabled = FALSE WHERE id = 2");
            }
            holder.commit();

            call.get(10, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        assertThat(jdbc.queryForObject("SELECT audit_status FROM products WHERE id = 601", String.class))
                .as("下架没有执行").isEqualTo("APPROVED");
    }
}
