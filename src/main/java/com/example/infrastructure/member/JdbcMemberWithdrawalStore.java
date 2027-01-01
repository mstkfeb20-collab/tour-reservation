package com.example.infrastructure.member;

import com.example.domain.code.Codes;
import com.example.domain.code.ReservationStatus;
import com.example.domain.code.SessionEndReason;
import com.example.domain.code.SessionStatus;
import com.example.domain.member.MemberWithdrawalStore;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;

/** 会員退会データのJDBC実装。会員削除時の外部キーは履歴を残して会員IDを解除する。 */
public final class JdbcMemberWithdrawalStore implements MemberWithdrawalStore {

    private final JdbcTemplate jdbc;

    public JdbcMemberWithdrawalStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Snapshot> snapshot(long memberId) {
        List<Member> account = jdbc.query(
            "SELECT last_name, first_name, email, password_hash FROM member WHERE member_id = ?",
            (rs, row) -> new Member(rs.getString("last_name"), rs.getString("first_name"), rs.getString("email"),
                rs.getString("password_hash")), memberId);
        if (account.isEmpty()) {
            return Optional.empty();
        }
        List<Reservation> reservations = jdbc.query("""
            SELECT r.reservation_id, r.departure_id, r.reservation_no, r.status, d.departure_date, t.tour_name
            FROM reservation r
            JOIN departure d ON d.departure_id = r.departure_id
            JOIN tour t ON t.tour_id = d.tour_id
            WHERE r.member_id = ?
            ORDER BY r.reservation_id
            """, (rs, row) -> new Reservation(rs.getLong("reservation_id"), rs.getLong("departure_id"),
            rs.getString("reservation_no"), Codes.of(ReservationStatus.class, rs.getString("status")),
            rs.getDate("departure_date").toLocalDate(),
            rs.getString("tour_name")), memberId);
        List<Session> sessions = jdbc.query(
            "SELECT session_hash, status FROM app_session WHERE member_id = ? ORDER BY session_hash",
            (rs, row) -> new Session(rs.getString("session_hash"), rs.getString("status")), memberId);
        List<Hold> holds = jdbc.query(
            "SELECT reservation_hold_id, departure_id FROM reservation_hold WHERE member_id = ? "
                + "ORDER BY reservation_hold_id",
            (rs, row) -> new Hold(rs.getLong("reservation_hold_id"), rs.getLong("departure_id")), memberId);
        return Optional.of(new Snapshot(account.get(0), reservations, sessions, holds));
    }

    @Override
    public int endActiveSessions(long memberId, String actor) {
        return jdbc.update("""
            UPDATE app_session
            SET status = ?, end_reason = ?, ended_at = clock_timestamp(),
                updated_at = clock_timestamp(), updated_by = ?
            WHERE member_id = ? AND status = ?
            """, SessionStatus.ENDED.code(), SessionEndReason.WITHDRAWAL.code(), actor, memberId,
            SessionStatus.ACTIVE.code());
    }

    @Override
    public boolean deleteMember(long memberId) {
        return jdbc.update("DELETE FROM member WHERE member_id = ?", memberId) == 1;
    }
}
