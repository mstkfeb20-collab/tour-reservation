package com.example.infrastructure.outbound;

import com.example.domain.code.Codes;
import com.example.domain.code.OutboundRequestStatus;
import com.example.domain.code.OutboundRequestType;
import com.example.domain.outbound.NewOutboundRequest;
import com.example.domain.outbound.OutboundRequest;
import com.example.domain.outbound.OutboundRequestStore;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/** 送信要求のJDBC実装。状態の更新は「いまの状態」を WHERE に入れ、競合した側は 0 件更新になる（S-11-001/D-05016/2）。 */
public final class JdbcOutboundRequestStore implements OutboundRequestStore {

    private static final String COLUMNS = "request_id, request_key, request_type, refund_id, payment_order_no, "
        + "payload::text AS payload, status, attempt_count, next_attempt_at, result_code, completed_at";

    private static final RowMapper<OutboundRequest> MAPPER = JdbcOutboundRequestStore::map;

    private final JdbcTemplate jdbc;

    public JdbcOutboundRequestStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static OutboundRequest map(ResultSet rs, int row) throws SQLException {
        long refund = rs.getLong("refund_id");
        Long refundId = rs.wasNull() ? null : refund;
        return new OutboundRequest(
            rs.getObject("request_id", UUID.class), rs.getString("request_key"),
            Codes.of(OutboundRequestType.class, rs.getString("request_type")), refundId,
            rs.getString("payment_order_no"), rs.getString("payload"),
            Codes.of(OutboundRequestStatus.class, rs.getString("status")), rs.getInt("attempt_count"),
            instant(rs.getTimestamp("next_attempt_at")), rs.getString("result_code"),
            instant(rs.getTimestamp("completed_at")));
    }

    private static Instant instant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }

    private static Timestamp ts(Instant instant) {
        return Timestamp.from(instant);
    }

    @Override
    public Registration register(NewOutboundRequest request, String actor) {
        UUID id = UUID.randomUUID();
        int inserted = jdbc.update(
            "INSERT INTO outbound_request (request_id, request_key, request_type, refund_id, payment_order_no, "
                + "payload, created_by, updated_by) VALUES (?, ?, ?, ?, ?, ?::jsonb, ?, ?) "
                + "ON CONFLICT (request_key) DO NOTHING",
            id, request.requestKey(), request.type().code(), request.refundId(), request.paymentOrderNo(),
            request.payload(), actor, actor);
        if (inserted == 1) {
            return new Registration(id, true);
        }
        UUID existing = jdbc.queryForObject(
            "SELECT request_id FROM outbound_request WHERE request_key = ?", UUID.class, request.requestKey());
        return new Registration(existing, false);
    }

    @Override
    public boolean hasRecentRegistrationNotice(String email, Instant since) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS (SELECT 1 FROM outbound_request
                WHERE request_type = ? AND payload ->> 'template' = 'M-00002'
                AND payload ->> 'to' = ? AND created_at > ?)
            """, Boolean.class, OutboundRequestType.MAIL.code(), email, ts(since)));
    }

    @Override
    public int withdrawMemberMailRequests(long memberId, String email, Instant now, String actor) {
        List<UUID> ids = jdbc.queryForList("""
            SELECT request_id FROM outbound_request
            WHERE request_type = ? AND payload ->> 'template' IN ('M-00001', 'M-00002')
              AND ((payload ->> 'template' = 'M-00001' AND payload ->> 'memberId' = ?)
                OR (payload ->> 'template' = 'M-00002'
                  AND (request_key LIKE CONCAT('member-notice:', ?, ':%') OR payload ->> 'to' = ?)))
            ORDER BY request_id
            FOR UPDATE
            """, UUID.class, OutboundRequestType.MAIL.code(), Long.toString(memberId), Long.toString(memberId), email);
        int changed = 0;
        for (UUID id : ids) {
            changed += jdbc.update("""
                UPDATE outbound_request
                SET payload = payload - 'to' - 'lastName' - 'firstName' - 'email',
                    status = ?, result_code = CASE WHEN status = ? THEN result_code ELSE 'SKIPPED_WITHDRAWN' END,
                    completed_at = CASE WHEN status = ? THEN completed_at ELSE ? END,
                    updated_at = clock_timestamp(), updated_by = ?
                WHERE request_id = ?
                """, OutboundRequestStatus.DONE.code(), OutboundRequestStatus.DONE.code(),
                OutboundRequestStatus.DONE.code(), ts(now), actor, id);
        }
        return changed;
    }

    @Override
    public Optional<OutboundRequest> find(UUID requestId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM outbound_request WHERE request_id = ?", MAPPER, requestId)
            .stream().findFirst();
    }

    @Override
    public Optional<OutboundRequest> claim(UUID requestId, Instant now, String actor) {
        return jdbc.query(
            "UPDATE outbound_request SET status = ?, attempt_count = attempt_count + 1, "
                + "updated_at = clock_timestamp(), updated_by = ? "
                + "WHERE request_id = ? AND status IN (?, ?) "
                + "AND (next_attempt_at IS NULL OR next_attempt_at <= ?) RETURNING " + COLUMNS,
            MAPPER, OutboundRequestStatus.SENDING.code(), actor, requestId, OutboundRequestStatus.PENDING.code(),
            OutboundRequestStatus.RETRY.code(), ts(now)).stream().findFirst();
    }

    @Override
    public List<UUID> findDue(Instant now, int limit) {
        return jdbc.queryForList(
            "SELECT request_id FROM outbound_request WHERE status IN (?, ?) "
                + "AND (next_attempt_at IS NULL OR next_attempt_at <= ?) ORDER BY created_at, request_id LIMIT ?",
            UUID.class, OutboundRequestStatus.PENDING.code(), OutboundRequestStatus.RETRY.code(), ts(now), limit);
    }

    private static final String UPDATE_TAIL = ", updated_at = clock_timestamp(), updated_by = ? "
        + "WHERE request_id = ? AND status = ?";

    @Override
    public boolean markDone(UUID requestId, Instant now, String resultCode, String actor) {
        return jdbc.update("""
            UPDATE outbound_request
            SET status = ?, completed_at = ?, result_code = ?,
                payload = CASE WHEN payload ->> 'template' = 'M-00012' THEN payload - 'to' ELSE payload END,
                updated_at = clock_timestamp(), updated_by = ?
            WHERE request_id = ? AND status = ?
            """, OutboundRequestStatus.DONE.code(), ts(now), resultCode, actor, requestId,
            OutboundRequestStatus.SENDING.code()) == 1;
    }

    @Override
    public boolean markRetry(UUID requestId, Instant nextAttemptAt, String resultCode, String actor) {
        return jdbc.update("UPDATE outbound_request SET status = ?, next_attempt_at = ?, result_code = ?"
            + UPDATE_TAIL, OutboundRequestStatus.RETRY.code(), ts(nextAttemptAt), resultCode, actor, requestId,
            OutboundRequestStatus.SENDING.code()) == 1;
    }

    @Override
    public boolean markStopped(UUID requestId, String resultCode, String actor) {
        return jdbc.update("UPDATE outbound_request SET status = ?, result_code = ?" + UPDATE_TAIL,
            OutboundRequestStatus.STOPPED.code(), resultCode, actor, requestId,
            OutboundRequestStatus.SENDING.code()) == 1;
    }

    @Override
    public boolean markUnknown(UUID requestId, String resultCode, String actor) {
        return jdbc.update("UPDATE outbound_request SET status = ?, result_code = ?" + UPDATE_TAIL,
            OutboundRequestStatus.UNKNOWN.code(), resultCode, actor, requestId,
            OutboundRequestStatus.SENDING.code()) == 1;
    }

    @Override
    public boolean resolveUnknownAsDone(UUID requestId, Instant now, String actor) {
        return jdbc.update("""
            UPDATE outbound_request
            SET status = ?, completed_at = ?,
                payload = CASE WHEN payload ->> 'template' = 'M-00012' THEN payload - 'to' ELSE payload END,
                updated_at = clock_timestamp(), updated_by = ?
            WHERE request_id = ? AND status = ?
            """, OutboundRequestStatus.DONE.code(), ts(now), actor, requestId,
            OutboundRequestStatus.UNKNOWN.code()) == 1;
    }

    @Override
    public boolean markHandled(UUID requestId, Instant now, String actor) {
        return jdbc.update("""
            UPDATE outbound_request
            SET handled_at = ?,
                payload = CASE WHEN payload ->> 'template' = 'M-00012' THEN payload - 'to' ELSE payload END,
                updated_at = clock_timestamp(), updated_by = ?
            WHERE request_id = ? AND status IN (?, ?) AND handled_at IS NULL
            """,
            ts(now), actor, requestId, OutboundRequestStatus.STOPPED.code(),
            OutboundRequestStatus.UNKNOWN.code()) == 1;
    }

    @Override
    public boolean resolveUnknownAsRetry(UUID requestId, Instant now, String actor) {
        return jdbc.update("UPDATE outbound_request SET status = ?, next_attempt_at = ?" + UPDATE_TAIL,
            OutboundRequestStatus.RETRY.code(), ts(now), actor, requestId, OutboundRequestStatus.UNKNOWN.code()) == 1;
    }

    @Override
    public int markInterruptedAsUnknown(Instant threshold, Instant now, String actor) {
        return jdbc.update(
            "UPDATE outbound_request SET status = ?, updated_at = clock_timestamp(), updated_by = ? "
                + "WHERE status = ? AND updated_at < ?",
            OutboundRequestStatus.UNKNOWN.code(), actor, OutboundRequestStatus.SENDING.code(), ts(threshold));
    }
}
