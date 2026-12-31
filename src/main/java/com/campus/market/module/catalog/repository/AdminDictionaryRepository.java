package com.campus.market.module.catalog.repository;

import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** 后台分类 / 校园区域维护。表名与商品外键列由 {@link com.campus.market.module.catalog.service.AdminDictionaryService.Kind} 白名单给出，不接受请求参数拼接。 */
@Repository
public class AdminDictionaryRepository {
    private final JdbcTemplate jdbc;

    public AdminDictionaryRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    /** 一行字典数据；productCount 表示有多少件商品正在引用它（删除限制的依据）。 */
    public record Row(long id, String name, boolean enabled, int productCount) { }

    private static final String SELECT = "SELECT d.id, d.name, d.enabled,"
            + " (SELECT COUNT(*) FROM products p WHERE p.%s = d.id) AS product_count FROM %s d";

    public List<Row> list(String table, String productColumn) {
        return jdbc.query(SELECT.formatted(productColumn, table) + " ORDER BY d.id", AdminDictionaryRepository::map);
    }

    public Optional<Row> find(String table, String productColumn, long id) {
        return jdbc.query(SELECT.formatted(productColumn, table) + " WHERE d.id = ?",
                AdminDictionaryRepository::map, id).stream().findFirst();
    }

    private static Row map(java.sql.ResultSet rs, int index) throws java.sql.SQLException {
        return new Row(rs.getLong("id"), rs.getString("name"), rs.getBoolean("enabled"), rs.getInt("product_count"));
    }

    public boolean nameTaken(String table, String name, Long excludeId) {
        Integer count = excludeId == null
                ? jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE name = ?", Integer.class, name)
                : jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE name = ? AND id <> ?",
                        Integer.class, name, excludeId);
        return count != null && count > 0;
    }

    public int insert(String table, String name) {
        return jdbc.update("INSERT INTO " + table + " (name) VALUES (?)", name);
    }

    public int rename(String table, long id, String name) {
        return jdbc.update("UPDATE " + table + " SET name = ? WHERE id = ?", name, id);
    }

    public int setEnabled(String table, long id, boolean enabled) {
        return jdbc.update("UPDATE " + table + " SET enabled = ? WHERE id = ?", enabled, id);
    }

    public int delete(String table, long id) {
        return jdbc.update("DELETE FROM " + table + " WHERE id = ?", id);
    }
}
