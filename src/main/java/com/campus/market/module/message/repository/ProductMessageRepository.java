package com.campus.market.module.message.repository;

import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;
import com.campus.market.common.api.ErrorCode;
import com.campus.market.common.exception.BusinessException;

/** 商品留言的读写（表 product_messages 由 V004 建立，本轮补上使用方）。 */
@Repository
public class ProductMessageRepository {
    private final JdbcTemplate jdbc;

    public ProductMessageRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record Row(long id, long productId, String author, String content, Timestamp createdAt) { }

    public List<Row> listVisible(long productId) {
        return jdbc.query("SELECT m.id, m.product_id, u.nickname AS author, m.content, m.created_at"
                + " FROM product_messages m JOIN users u ON u.id = m.author_id"
                + " WHERE m.product_id = ? AND m.hidden = FALSE"
                + " ORDER BY m.created_at ASC, m.id ASC LIMIT 100",
                (rs, n) -> new Row(rs.getLong("id"), rs.getLong("product_id"), rs.getString("author"),
                        rs.getString("content"), rs.getTimestamp("created_at")),
                productId);
    }

    public java.util.Optional<Row> find(long messageId) {
        return jdbc.query("SELECT m.id, m.product_id, u.nickname AS author, m.content, m.created_at"
                + " FROM product_messages m JOIN users u ON u.id = m.author_id WHERE m.id = ? AND m.hidden = FALSE",
                (rs, n) -> new Row(rs.getLong("id"), rs.getLong("product_id"), rs.getString("author"),
                        rs.getString("content"), rs.getTimestamp("created_at")),
                messageId).stream().findFirst();
    }

    public long insert(long productId, long authorId, String content) {
        GeneratedKeyHolder holder = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                    "INSERT INTO product_messages (product_id, author_id, content) VALUES (?, ?, ?)",
                    new String[] {"id"});
            statement.setLong(1, productId);
            statement.setLong(2, authorId);
            statement.setString(3, content);
            return statement;
        }, holder);
        Number key = holder.getKey();
        if (key == null) { throw new BusinessException(ErrorCode.SYSTEM_ERROR); }
        return key.longValue();
    }
}
