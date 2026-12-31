package com.campus.market.module.portal;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * 受控建立管理员账号（仅 preview 环境）。
 * 口令经环境变量 CAMPUS_ADMIN_ACCOUNT / CAMPUS_ADMIN_PASSWORD 传入，不写入源码与种子数据；
 * 库里已有管理员时不做任何事，避免覆盖真实口令。正式环境（mysql profile）不会加载本类。
 */
@Profile("preview")
@Component
public class PreviewAdminBootstrap implements ApplicationRunner {
    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwords;

    public PreviewAdminBootstrap(JdbcTemplate jdbc, PasswordEncoder passwords) {
        this.jdbc = jdbc;
        this.passwords = passwords;
    }

    @Override
    public void run(ApplicationArguments args) {
        String account = System.getenv("CAMPUS_ADMIN_ACCOUNT");
        String password = System.getenv("CAMPUS_ADMIN_PASSWORD");
        if (account == null || account.isBlank() || password == null || password.isBlank()) { return; }
        Integer admins = jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE role = 'ADMIN'", Integer.class);
        if (admins != null && admins > 0) { return; }
        Integer existing = jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE account = ?", Integer.class, account.strip());
        if (existing != null && existing > 0) { return; }
        jdbc.update("INSERT INTO users (account, password_hash, nickname, role, enabled) VALUES (?, ?, ?, 'ADMIN', TRUE)",
                account.strip(), passwords.encode(password), account.strip());
        System.out.println("[preview] 已按环境变量建立管理员账号：" + account.strip());
    }
}
