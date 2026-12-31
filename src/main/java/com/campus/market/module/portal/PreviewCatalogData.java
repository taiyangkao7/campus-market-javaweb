package com.campus.market.module.portal;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.UUID;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Disposable H2 fixtures only; never runs in the MySQL profile. No usable demo login. */
@Component
@Profile("preview")
@ConditionalOnProperty(name = "market.preview-seed", havingValue = "true", matchIfMissing = true)
public class PreviewCatalogData implements ApplicationRunner {
    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwords;
    public PreviewCatalogData(JdbcTemplate jdbc, PasswordEncoder passwords) { this.jdbc = jdbc; this.passwords = passwords; }
    @Override @Transactional
    public void run(ApplicationArguments arguments) {
        if (jdbc.queryForObject("SELECT COUNT(*) FROM products", Long.class) > 0) return;
        for (int i = 1; i <= 4; i++) {
            jdbc.update("INSERT INTO users(id, account, password_hash, nickname, role, enabled) VALUES(?, ?, ?, ?, 'USER', FALSE)",
                    900000 + i, "preview_locked_" + i, passwords.encode(UUID.randomUUID().toString()), "校园示例同学" + i);
        }
        String[] titles = {"高等数学教材", "无线键盘", "护眼台灯", "羽毛球拍", "双肩书包", "蓝牙耳机",
                "线性代数教材", "便携鼠标", "宿舍收纳盒", "篮球", "帆布托特包", "桌面小风扇",
                "大学英语读写教程", "笔记本支架", "不锈钢保温杯", "跳绳", "概率论与数理统计", "考研英语词汇书"};
        String[] icons = {"book", "keyboard", "lamp", "racket", "bag", "earbuds"};
        int[] categories = {1, 2, 3, 4, 3, 2, 1, 2, 3, 4, 3, 2, 1, 2, 3, 4, 1, 1};
        int[] prices = {18, 65, 30, 45, 35, 80, 16, 25, 12, 40, 15, 28, 20, 32, 22, 10, 19, 14};
        LocalDateTime base = LocalDateTime.of(2026, 10, 1, 12, 0);
        for (int i = 0; i < titles.length; i++) {
            String image = i < 6 ? "/images/demo-" + icons[i] + ".svg" : (categories[i] == 1 ? "/images/demo-book.svg" : null);
            jdbc.update("""
                INSERT INTO products(id, seller_id, title, category_id, area_id, price, condition_text,
                    description, image_path, course_name, major, edition, audit_status, trade_status, published_at)
                VALUES(?, 900001, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'APPROVED', 'ON_SALE', ?)
                """, i + 1, titles[i], categories[i], i % 2 + 1, new BigDecimal(prices[i]), "九成新",
                    "校园闲置好物，保存完好。\n这是用于功能预览的示例商品，可体验搜索、筛选与详情。", image,
                    categories[i] == 1 ? (i == 0 ? "高等数学" : titles[i].replace("教材", "")) : null,
                    categories[i] == 1 ? "计算机科学与技术" : null, categories[i] == 1 ? "第八版" : null,
                    Timestamp.valueOf(base.minusHours(i)));
            for (int favorite = 0; favorite < (i + 1) % 4; favorite++)
                jdbc.update("INSERT INTO favorites(user_id, product_id) VALUES(?, ?)", 900002 + favorite, i + 1);
        }
        String[] audits = {"PENDING", "REJECTED", "BLOCKED", "APPROVED", "APPROVED", "APPROVED"};
        String[] trades = {"ON_SALE", "ON_SALE", "ON_SALE", "ORDERED", "SOLD", "OFF_SHELF"};
        for (int i = 0; i < audits.length; i++) {
            jdbc.update("INSERT INTO products(id, seller_id, title, category_id, area_id, price, description, audit_status, trade_status) VALUES(?, 900001, ?, 1, 1, 10, '非公开测试记录', ?, ?)",
                    19 + i, "不应公开的示例商品" + i, audits[i], trades[i]);
        }
        jdbc.update("INSERT INTO announcements(id,title,content,status,published_at) VALUES(1, ?, ?, 'PUBLISHED', ?)",
                "校园集市使用指南（示例）", "欢迎来到校园集市。\n\n使用关键词、分类和校园区域寻找需要的物品；教材还可以按课程、专业和版本筛选。\n\n线下交接请约在校园公共区域，并当面确认物品状况。", Timestamp.valueOf(base));
        jdbc.update("INSERT INTO announcements(id,title,content,status,published_at) VALUES(2, ?, ?, 'PUBLISHED', ?)",
                "让闲置教材继续发光（示例）", "课程结束后，给闲置教材一个新的去处。请如实描述版本、笔记和使用情况，方便同学挑选。", Timestamp.valueOf(base.minusDays(1)));
        jdbc.update("INSERT INTO announcements(id,title,content,status) VALUES(3,'未发布公告草稿','此内容不得公开','DRAFT')");
    }
}
