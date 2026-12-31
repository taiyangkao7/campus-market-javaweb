package com.campus.market;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/**
 * V016 的顺序守卫：外键 fk_product_reports_reporter 靠 uk_product_reports_pending 撑索引，
 * 必须先给 reporter_id 建独立索引，才能 DROP 旧唯一键，否则 MySQL 8 报 1553 并中断升级。
 * H2 不检查这条规则，所以用脚本顺序断言防止回归。
 */
class MigrationIndexOrderTest {

    private String read(String path) throws Exception {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(path)) {
            assertThat(in).as("classpath 资源缺失: " + path).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void v016CreatesReporterIndexBeforeDroppingThePendingUniqueKey() throws Exception {
        String sql = read("db/migration/V016__message_reports.sql");

        int addIndex = sql.indexOf("ADD INDEX ix_product_reports_reporter");
        int dropOld = sql.indexOf("DROP INDEX uk_product_reports_pending");

        assertThat(addIndex).as("V016 必须为 reporter_id 建独立索引，否则外键悬空").isGreaterThan(-1);
        assertThat(dropOld).as("V016 应删除旧唯一键").isGreaterThan(-1);
        assertThat(addIndex)
                .as("先建索引、再删旧唯一键；顺序颠倒会在真实 MySQL 上触发 1553")
                .isLessThan(dropOld);
    }

    @Test
    void v016KeepsTheNewPendingKeyUniqueness() throws Exception {
        String sql = read("db/migration/V016__message_reports.sql");
        assertThat(sql).contains("uk_product_reports_pending_key");
        assertThat(sql).contains("COALESCE(product_id, 0)").contains("COALESCE(message_id, 0)");
    }
}
