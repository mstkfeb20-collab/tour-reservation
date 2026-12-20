package com.example.infrastructure.session;

import com.example.domain.code.Codes;
import com.example.domain.code.SessionEndReason;
import com.example.domain.code.SessionStatus;
import com.example.domain.session.SessionStore;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;

/** 共有DBセッションのJDBC実装。時刻はDB時刻（clock_timestamp()）。アプリ2台の時計に依存しない（S-16-019）。 */
public final class JdbcSessionStore implements SessionStore {

    private final JdbcTemplate jdbc;

    public JdbcSessionStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<LockedSession> lockForRequest(String sessionHash) {
        return jdbc.query(
            "SELECT session_hash, member_id, status, last_activity_at, created_at, clock_timestamp() AS db_now "
                + "FROM app_session WHERE session_hash = ? FOR UPDATE",
            (rs, row) -> {
                long member = rs.getLong("member_id");
                Long memberId = rs.wasNull() ? null : member;
                return new LockedSession(rs.getString("session_hash"), memberId,
                    Codes.of(SessionStatus.class, rs.getString("status")),
                    rs.getTimestamp("last_activity_at").toInstant(), rs.getTimestamp("created_at").toInstant(),
                    rs.getTimestamp("db_now").toInstant());
            }, sessionHash).stream().findFirst();
    }

    @Override
    public void create(String sessionHash, Long memberId, String actor) {
        jdbc.update("INSERT INTO app_session (session_hash, member_id, created_by, updated_by) VALUES (?, ?, ?, ?)",
            sessionHash, memberId, actor, actor);
    }

    @Override
    public boolean recordActivity(String sessionHash, Instant activityTime, String actor) {
        return jdbc.update(
            "UPDATE app_session SET last_activity_at = ?, updated_at = clock_timestamp(), updated_by = ? "
                + "WHERE session_hash = ? AND status = ? AND last_activity_at < ?",
            Timestamp.from(activityTime), actor, sessionHash, SessionStatus.ACTIVE.code(),
            Timestamp.from(activityTime)) == 1;
    }

    @Override
    public boolean end(String sessionHash, SessionEndReason reason, String actor) {
        return jdbc.update(
            "UPDATE app_session SET status = ?, end_reason = ?, ended_at = clock_timestamp(), "
                + "updated_at = clock_timestamp(), updated_by = ? WHERE session_hash = ? AND status = ?",
            SessionStatus.ENDED.code(), reason.code(), actor, sessionHash, SessionStatus.ACTIVE.code()) == 1;
    }
}
