package com.petcare.o2o.module.order;

import com.petcare.o2o.common.security.UserPrincipal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class OrderHistory {
    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final JdbcTemplate db;

    public OrderHistory(JdbcTemplate db) {
        this.db = db;
    }

    public record Entry(String actorName, String description, LocalDateTime createdAt) {}

    public void add(UUID orderId, UserPrincipal actor, String description) {
        LocalDateTime nowVn = LocalDateTime.now(VN_ZONE);
        db.update("""
            INSERT INTO order_history(order_id, actor_id, actor_name, description, created_at)
            VALUES (?, ?, ?, ?, ?)
            """, orderId, actor == null ? null : actor.getId(),
            actor == null ? "Hệ thống" : actor.getFullName(), description, Timestamp.valueOf(nowVn));
    }

    public List<Entry> list(UUID orderId) {
        return db.query("""
            SELECT actor_name, description, created_at FROM order_history
            WHERE order_id = ? ORDER BY id DESC
            """, (rs, i) -> new Entry(rs.getString(1), rs.getString(2),
            rs.getTimestamp(3).toLocalDateTime()), orderId);
    }
}
