package com.petcare.o2o.module.supportchat;

import com.petcare.o2o.module.supportchat.SupportChatDtos.Conversation;
import com.petcare.o2o.module.supportchat.SupportChatDtos.Message;
import com.petcare.o2o.module.supportchat.SupportChatDtos.Agent;
import com.petcare.o2o.module.supportchat.SupportChatDtos.Alert;
import com.petcare.o2o.module.supportchat.SupportChatDtos.Filter;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class SupportChatRepository {
    private static final String SUMMARY = """
        SELECT c.id, u.full_name, c.updated_at, c.last_message_number,
               m.body AS last_body, support.sender_name AS support_name,
               support.sender_role AS support_role, c.assignment_version, c.assigned_at,
               c.resolved_at, c.last_reply_at, agent.full_name AS agent_name, agent.role AS agent_role,
               (c.assigned_to = :viewer) AS assigned_to_me,
               (CASE WHEN :customer THEN c.last_support_number ELSE c.last_customer_number END
                   > COALESCE(read_marker.last_read_number, 0) OR (c.handoff_pending AND c.assigned_to = :viewer)) AS unread
        FROM support_conversations c
        JOIN users u ON u.id = c.customer_id
        LEFT JOIN users agent ON agent.id = c.assigned_to
        LEFT JOIN support_messages m ON m.conversation_id = c.id AND m.message_number = c.last_message_number
        LEFT JOIN support_messages support
          ON support.conversation_id = c.id AND support.message_number = c.last_support_number
        LEFT JOIN support_read_markers read_marker
          ON read_marker.conversation_id = c.id AND read_marker.reader_id = :viewer
        """;

    record Actor(UUID id, String name, String role, boolean active) {
        boolean customer() { return "CUSTOMER".equals(role); }
        boolean support() { return "STAFF".equals(role) || "ADMIN".equals(role); }
    }

    record Position(long last, UUID owner, long version, boolean resolved) {}

    private final JdbcClient sql;

    SupportChatRepository(JdbcClient sql) {
        this.sql = sql;
    }

    Optional<Actor> findActor(UUID id, boolean lock) {
        String statement = "SELECT id, full_name, role, active FROM users WHERE id = :id";
        return sql.sql(lock ? statement + " FOR UPDATE" : statement).param("id", id)
            .query((rs, row) -> new Actor(id, rs.getString("full_name"), rs.getString("role"),
                rs.getBoolean("active"))).optional();
    }

    Optional<UUID> findByCustomer(UUID customerId) {
        return sql.sql("SELECT id FROM support_conversations WHERE customer_id = :customer")
            .param("customer", customerId).query(UUID.class).optional();
    }

    Optional<Conversation> customerSummary(Actor actor) {
        return summaries(actor, "WHERE c.customer_id = :viewer").query(this::mapConversation).optional();
    }

    Optional<Conversation> summary(Actor actor, UUID id) {
        return summaries(actor, "WHERE c.id = :id").param("id", id).query(this::mapConversation).optional();
    }

    List<Agent> agents() {
        return sql.sql("""
            SELECT id, full_name, role FROM users WHERE active = true AND role IN ('STAFF','ADMIN')
            ORDER BY full_name, id
            """).query((rs, row) -> new Agent(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3))).list();
    }

    // A separate lightweight query covers all inbox pages. Never include message bodies in alerts.
    List<Alert> alerts(Actor actor) {
        String incoming = actor.customer() ? "c.last_support_number" : "c.last_customer_number";
        String scope = actor.customer() ? "c.customer_id = :viewer" :
            "c.resolved_at IS NULL AND c.last_customer_number > c.last_support_number"
            + ("ADMIN".equals(actor.role()) ? "" : " AND (c.assigned_to IS NULL OR c.assigned_to = :viewer)");
        return sql.sql("""
            SELECT c.id, m.message_number, m.sender_name,
                   CASE WHEN c.handoff_pending AND c.assigned_to = :viewer THEN c.assigned_at ELSE m.created_at END AS sent_at,
                   CASE WHEN c.handoff_pending AND c.assigned_to = :viewer THEN c.assignment_version END AS handoff
            FROM support_conversations c
            JOIN support_messages m ON m.conversation_id = c.id AND m.message_number = %s
            LEFT JOIN support_read_markers r ON r.conversation_id = c.id AND r.reader_id = :viewer
            WHERE (%s AND m.message_number > COALESCE(r.last_read_number, 0))
               OR (c.handoff_pending AND c.assigned_to = :viewer AND :support)
            ORDER BY sent_at DESC, c.id DESC LIMIT 10
            """.formatted(incoming, scope)).param("viewer", actor.id()).param("support", actor.support())
            .query((rs, row) -> new Alert(rs.getObject(1, UUID.class), rs.getLong(2), rs.getString(3),
                rs.getObject(4, OffsetDateTime.class).toInstant(), rs.getObject(5, Long.class))).list();
    }

    List<Conversation> inbox(Actor actor, long offset, int limit, Filter filter) {
        String where = switch (filter) {
            case ALL -> "";
            case WAITING -> "WHERE c.resolved_at IS NULL AND c.assigned_to IS NULL ";
            case MINE -> "WHERE c.assigned_to = :viewer ";
            case IN_PROGRESS -> "WHERE c.assigned_to IS NOT NULL ";
            case RESOLVED -> "WHERE c.resolved_at IS NOT NULL ";
        };
        return summaries(actor, where + "ORDER BY c.updated_at DESC, c.id DESC LIMIT :limit OFFSET :offset")
            .param("limit", limit).param("offset", offset).query(this::mapConversation).list();
    }

    private JdbcClient.StatementSpec summaries(Actor actor, String clause) {
        return sql.sql(SUMMARY + clause).param("customer", actor.customer()).param("viewer", actor.id());
    }

    private Conversation mapConversation(ResultSet rs, int row) throws SQLException {
        OffsetDateTime assigned = rs.getObject("assigned_at", OffsetDateTime.class);
        String status = rs.getObject("resolved_at") != null ? "RESOLVED" :
            rs.getString("agent_name") != null ? "IN_PROGRESS" : "WAITING";
        return new Conversation(rs.getObject("id", UUID.class), rs.getString("full_name"),
            rs.getObject("updated_at", OffsetDateTime.class).toInstant(), rs.getLong("last_message_number"),
            rs.getString("last_body"), rs.getString("support_name"), rs.getString("support_role"),
            status, rs.getLong("assignment_version"), rs.getString("agent_name"), rs.getString("agent_role"),
            rs.getBoolean("assigned_to_me"), assigned == null ? null : assigned.toInstant(),
            "IN_PROGRESS".equals(status) && rs.getObject("last_reply_at") == null, rs.getBoolean("unread"));
    }

    UUID create(UUID customerId) {
        UUID id = UUID.randomUUID();
        sql.sql("INSERT INTO support_conversations (id, customer_id, updated_at) VALUES (:id, :customer, :now)")
            .param("id", id).param("customer", customerId).param("now", OffsetDateTime.now(ZoneOffset.UTC)).update();
        return id;
    }

    boolean exists(UUID id) {
        return sql.sql("SELECT id FROM support_conversations WHERE id = :id")
            .param("id", id).query(UUID.class).optional().isPresent();
    }

    Optional<Position> lockConversation(UUID id) {
        return sql.sql("SELECT last_message_number, assigned_to, assignment_version, resolved_at FROM support_conversations WHERE id = :id FOR UPDATE")
            .param("id", id).query((rs, row) -> new Position(rs.getLong(1), rs.getObject(2, UUID.class),
                rs.getLong(3), rs.getObject(4) != null)).optional();
    }

    // All transitions run inside the same transaction as lockConversation().
    void changeOwner(UUID id, UUID actor, UUID owner, String action, Position position) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        long version = position.version() + 1;
        sql.sql("""
            UPDATE support_conversations SET assigned_to = :owner, assigned_at = :assigned,
                resolved_at = :resolved, handoff_pending = :handoff, last_reply_at = NULL, assignment_version = :version, updated_at = :now
            WHERE id = :id
            """).param("owner", owner).param("assigned", owner == null ? null : now)
            .param("handoff", "TRANSFER".equals(action))
            .param("resolved", "RESOLVE".equals(action) ? now : null)
            .param("version", version).param("now", now).param("id", id).update();
        sql.sql("""
            INSERT INTO support_conversation_events
                (conversation_id, assignment_version, action, actor_id, assignee_id, created_at)
            VALUES (:id, :version, :action, :actor, :owner, :now)
            """).param("id", id).param("version", version).param("action", action)
            .param("actor", actor).param("owner", owner).param("now", now).update();
    }

    List<UUID> expiredAssignments() {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        return sql.sql("""
            SELECT c.id FROM support_conversations c JOIN users u ON u.id = c.assigned_to
            WHERE u.active = false OR u.role NOT IN ('STAFF','ADMIN')
                OR (c.last_reply_at IS NULL AND c.assigned_at <= :first)
                OR (c.last_reply_at IS NOT NULL AND c.updated_at <= :idle)
            ORDER BY c.id LIMIT 100 FOR UPDATE OF c
            """).param("first", now.minusMinutes(5)).param("idle", now.minusMinutes(10))
            .query(UUID.class).list();
    }

    Optional<Message> findMessageByRequest(UUID id, UUID sender, UUID clientId) {
        return sql.sql("""
            SELECT * FROM support_messages
            WHERE conversation_id = :id AND sender_id = :sender AND client_message_id = :client
            """).param("id", id).param("sender", sender).param("client", clientId)
            .query((rs, row) -> mapMessage(rs, sender)).optional();
    }

    Message insertMessage(UUID id, long number, Actor actor, UUID clientId, String body) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        sql.sql("""
            INSERT INTO support_messages (
                conversation_id, message_number, sender_id, sender_name, sender_role, body, created_at, client_message_id
            ) VALUES (:id, :number, :sender, :name, :role, :body, :now, :client)
            """).param("id", id).param("number", number).param("sender", actor.id()).param("name", actor.name())
            .param("role", actor.role()).param("body", body).param("now", now).param("client", clientId).update();
        sql.sql("""
            UPDATE support_conversations
            SET last_message_number = :number,
                last_customer_number = CASE WHEN :customer THEN :number ELSE last_customer_number END,
                last_support_number = CASE WHEN :customer THEN last_support_number ELSE :number END,
                handoff_pending = CASE WHEN :customer THEN handoff_pending ELSE FALSE END,
                last_reply_at = CASE WHEN :customer THEN last_reply_at ELSE :now END,
                updated_at = :now
            WHERE id = :id
            """).param("number", number).param("customer", actor.customer()).param("now", now).param("id", id).update();
        return new Message(number, actor.name(), actor.role(), body, now.toInstant(), true);
    }

    List<Message> messages(UUID id, UUID viewer, Long before, Long after, int limit) {
        String statement = "SELECT * FROM support_messages WHERE conversation_id = :id";
        if (before != null) statement += " AND message_number < :cursor";
        if (after != null) statement += " AND message_number > :cursor";
        statement += after != null ? " ORDER BY message_number ASC" : " ORDER BY message_number DESC";
        JdbcClient.StatementSpec query = sql.sql(statement + " LIMIT :limit").param("id", id).param("limit", limit);
        if (before != null || after != null) query.param("cursor", before != null ? before : after);
        return query.query((rs, row) -> mapMessage(rs, viewer)).list();
    }

    private Message mapMessage(ResultSet rs, UUID viewer) throws SQLException {
        return new Message(rs.getLong("message_number"), rs.getString("sender_name"),
            rs.getString("sender_role"), rs.getString("body"),
            rs.getObject("created_at", OffsetDateTime.class).toInstant(),
            viewer.equals(rs.getObject("sender_id", UUID.class)));
    }

    void acknowledgeHandoff(UUID id) {
        sql.sql("UPDATE support_conversations SET handoff_pending = false WHERE id = :id AND handoff_pending")
            .param("id", id).update();
    }

    // Called while holding the conversation lock. A delayed acknowledgment cannot move the marker back.
    void markRead(UUID id, UUID actor, long through) {
        Optional<Long> current = sql.sql("""
            SELECT last_read_number FROM support_read_markers WHERE conversation_id = :id AND reader_id = :viewer
            """).param("id", id).param("viewer", actor).query(Long.class).optional();
        if (current.isEmpty()) {
            sql.sql("""
                INSERT INTO support_read_markers (conversation_id, reader_id, last_read_number)
                VALUES (:id, :viewer, :through)
                """).param("id", id).param("viewer", actor).param("through", through).update();
        } else if (through > current.orElseThrow()) {
            sql.sql("""
                UPDATE support_read_markers SET last_read_number = :through
                WHERE conversation_id = :id AND reader_id = :viewer
                """).param("id", id).param("viewer", actor).param("through", through).update();
        }
    }
}
