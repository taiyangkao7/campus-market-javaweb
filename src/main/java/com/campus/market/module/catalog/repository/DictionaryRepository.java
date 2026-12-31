package com.campus.market.module.catalog.repository;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class DictionaryRepository {
    private final JdbcTemplate jdbc;

    public DictionaryRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record Entry(long id, String name) { }

    public List<Entry> categories() {
        return jdbc.query("SELECT id, name FROM categories WHERE enabled = TRUE ORDER BY id",
                (rs, row) -> new Entry(rs.getLong("id"), rs.getString("name")));
    }

    public List<Entry> areas() {
        return jdbc.query("SELECT id, name FROM meeting_areas WHERE enabled = TRUE ORDER BY id",
                (rs, row) -> new Entry(rs.getLong("id"), rs.getString("name")));
    }
}
