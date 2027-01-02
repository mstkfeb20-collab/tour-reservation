package com.example.infrastructure.reservation;

import com.example.domain.code.Codes;
import com.example.domain.code.HoldStatus;
import com.example.domain.code.SessionStatus;
import com.example.domain.lock.LockKey;
import com.example.domain.lock.LockSession;
import com.example.domain.lock.LockTarget;
import com.example.domain.lock.RowLocker;
import com.example.domain.reservation.ReservationHoldCleanupStore;
import com.example.domain.session.SessionPolicy;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;

public final class JdbcReservationHoldCleanupStore implements ReservationHoldCleanupStore {

    private final JdbcTemplate jdbc;
    private final RowLocker locker;

    public JdbcReservationHoldCleanupStore(JdbcTemplate jdbc, RowLocker locker) {
        this.jdbc = jdbc;
        this.locker = locker;
    }

    @Override
    public List<Candidate> findExpired(Instant now) {
        Instant idleCutoff = now.minus(SessionPolicy.IDLE_TIMEOUT);
        Instant absoluteCutoff = now.minus(SessionPolicy.ABSOLUTE_TIMEOUT);
        return jdbc.query("""
            SELECT h.reservation_hold_id, h.in_payment
              FROM reservation_hold h
              LEFT JOIN app_session s ON s.session_hash = h.session_hash
             WHERE h.status = ?
               AND (h.session_hash IS NULL OR s.session_hash IS NULL OR s.status = ?
                    OR s.last_activity_at <= ? OR s.created_at <= ?)
             ORDER BY h.reservation_hold_id
            """, (rs, row) -> new Candidate(rs.getLong("reservation_hold_id"), rs.getBoolean("in_payment")),
            HoldStatus.ACTIVE.code(), SessionStatus.ENDED.code(), Timestamp.from(idleCutoff),
            Timestamp.from(absoluteCutoff));
    }

    @Override
    public boolean releaseIfExpired(long reservationHoldId, Instant now, String actor) {
        HoldRow initial = find(reservationHoldId);
        if (initial == null) {
            return false;
        }
        LockSession locks = new LockSession(locker);
        if (!locks.lock(new LockKey(LockTarget.DEPARTURE, initial.departureId()))) {
            return false;
        }
        if (initial.sessionHash() != null
            && !locks.lock(new LockKey(LockTarget.SESSION, initial.sessionHash()))) {
            return false;
        }
        if (!locks.lock(new LockKey(LockTarget.HOLD, reservationHoldId))) {
            return false;
        }
        HoldRow current = find(reservationHoldId);
        if (current == null || current.inPayment() || !expired(current, now)) {
            return false;
        }
        if (jdbc.update("""
            UPDATE reservation_hold
               SET status = ?, ended_at = clock_timestamp(), updated_at = clock_timestamp(), updated_by = ?
             WHERE reservation_hold_id = ? AND status = ? AND NOT in_payment
            """, HoldStatus.RELEASED.code(), actor, reservationHoldId, HoldStatus.ACTIVE.code()) != 1) {
            return false;
        }
        int seats = current.adultSeats() + current.childSeats();
        if (jdbc.update("""
            UPDATE departure
               SET remaining_seats = remaining_seats + ?, updated_at = clock_timestamp(), updated_by = ?
             WHERE departure_id = ?
            """, seats, actor, current.departureId()) != 1) {
            throw new IllegalStateException("仮押さえの解放後に残席を戻せませんでした");
        }
        return true;
    }

    private HoldRow find(long reservationHoldId) {
        return jdbc.query("""
            SELECT h.departure_id, h.adult_seats, h.child_seats, h.session_hash, h.in_payment,
                   h.status, s.status AS session_status, s.last_activity_at, s.created_at
              FROM reservation_hold h
              LEFT JOIN app_session s ON s.session_hash = h.session_hash
             WHERE h.reservation_hold_id = ?
            """, (rs, row) -> new HoldRow(rs.getLong("departure_id"), rs.getInt("adult_seats"),
            rs.getInt("child_seats"), rs.getString("session_hash"), rs.getBoolean("in_payment"),
            Codes.of(HoldStatus.class, rs.getString("status")),
            rs.getString("session_status") == null ? null
                : Codes.of(SessionStatus.class, rs.getString("session_status")),
            rs.getTimestamp("last_activity_at") == null ? null : rs.getTimestamp("last_activity_at").toInstant(),
            rs.getTimestamp("created_at") == null ? null : rs.getTimestamp("created_at").toInstant()),
            reservationHoldId).stream().findFirst().orElse(null);
    }

    private static boolean expired(HoldRow hold, Instant now) {
        return hold.status() == HoldStatus.ACTIVE
            && (hold.sessionStatus() == null || hold.sessionStatus() == SessionStatus.ENDED
                || SessionPolicy.expiredReason(hold.lastActivityAt(), hold.createdAt(), now) != null);
    }

    private record HoldRow(long departureId, int adultSeats, int childSeats, String sessionHash, boolean inPayment,
                           HoldStatus status, SessionStatus sessionStatus, Instant lastActivityAt, Instant createdAt) {
    }
}
