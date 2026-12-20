package com.example.infrastructure.auth;

import com.example.domain.auth.CredentialStore;
import com.example.domain.code.MemberStatus;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;

/** 認証用の会員行のJDBC実装。時刻はDB時刻（clock_timestamp()）。 */
public final class JdbcCredentialStore implements CredentialStore {

    private final JdbcTemplate jdbc;

    public JdbcCredentialStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Credential> lockByEmail(String normalizedEmail) {
        return jdbc.query(
            "SELECT member_id, password_hash, failed_login_count, locked_until, clock_timestamp() AS db_now "
                + "FROM member WHERE email = ? FOR UPDATE",
            (rs, row) -> {
                Timestamp lockedUntil = rs.getTimestamp("locked_until");
                return new Credential(rs.getLong("member_id"), rs.getString("password_hash"),
                    rs.getInt("failed_login_count"), lockedUntil == null ? null : lockedUntil.toInstant(),
                    rs.getTimestamp("db_now").toInstant());
            }, normalizedEmail).stream().findFirst();
    }

    @Override
    public void recordFailure(long memberId, int failedCount, Instant lockedUntil, String actor) {
        jdbc.update(
            "UPDATE member SET failed_login_count = ?, locked_until = ?, status = ?, "
                + "updated_at = clock_timestamp(), updated_by = ? WHERE member_id = ?",
            failedCount, lockedUntil == null ? null : Timestamp.from(lockedUntil),
            lockedUntil == null ? MemberStatus.ACTIVE.code() : MemberStatus.LOCKED.code(), actor, memberId);
    }

    @Override
    public void clearFailures(long memberId, String actor) {
        jdbc.update(
            "UPDATE member SET failed_login_count = 0, locked_until = NULL, status = ?, "
                + "updated_at = clock_timestamp(), updated_by = ? WHERE member_id = ?",
            MemberStatus.ACTIVE.code(), actor, memberId);
    }
}
