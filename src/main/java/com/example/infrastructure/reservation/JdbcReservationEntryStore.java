package com.example.infrastructure.reservation;

import com.example.domain.code.Codes;
import com.example.domain.code.DepartureStatus;
import com.example.domain.code.Gender;
import com.example.domain.reservation.ReservationEntryStore;
import com.example.domain.reservation.ReservationParty;
import java.sql.Timestamp;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;

/** JDBC access for starting a reservation hold. */
public final class JdbcReservationEntryStore implements ReservationEntryStore {

    private final JdbcTemplate jdbc;

    public JdbcReservationEntryStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Member> findMember(long memberId) {
        return jdbc.query("""
            SELECT member_id, last_name, first_name, last_name_kana, first_name_kana, birth_date, gender, phone,
                   email, status
              FROM member
             WHERE member_id = ?
            """, (rs, row) -> new Member(rs.getLong("member_id"), rs.getString("last_name"),
            rs.getString("first_name"), rs.getString("last_name_kana"), rs.getString("first_name_kana"),
            rs.getDate("birth_date").toLocalDate(), Codes.of(Gender.class, rs.getString("gender")),
            rs.getString("phone"), rs.getString("email"), "ACTIVE".equals(rs.getString("status"))),
            memberId).stream().findFirst();
    }

    @Override
    public Optional<Departure> findDeparture(long departureId) {
        return jdbc.query("""
            SELECT d.departure_id, t.tour_name, d.departure_date, d.adult_price, d.child_price, d.remaining_seats,
                   d.status
              FROM departure d
              JOIN tour t ON t.tour_id = d.tour_id
             WHERE d.departure_id = ?
            """, (rs, row) -> new Departure(rs.getLong("departure_id"), rs.getString("tour_name"),
            rs.getDate("departure_date").toLocalDate(), rs.getInt("adult_price"), rs.getInt("child_price"),
            rs.getInt("remaining_seats"), Codes.of(DepartureStatus.class, rs.getString("status"))),
            departureId).stream().findFirst();
    }

    @Override
    public Optional<ActiveHold> findActiveHold(long memberId) {
        return jdbc.query("""
            SELECT reservation_hold_id, departure_id, adult_seats, child_seats, session_hash, expires_at, in_payment
              FROM reservation_hold
             WHERE member_id = ? AND status = 'ACTIVE'
            """, (rs, row) -> new ActiveHold(rs.getLong("reservation_hold_id"), rs.getLong("departure_id"),
            rs.getInt("adult_seats"), rs.getInt("child_seats"), rs.getString("session_hash"),
            rs.getTimestamp("expires_at").toInstant(), rs.getBoolean("in_payment")), memberId).stream().findFirst();
    }

    @Override
    public int availableAccountCount() {
        return jdbc.queryForObject("SELECT count(*) FROM virtual_account WHERE status = 'AVAILABLE'", Integer.class);
    }

    @Override
    public boolean takeSeats(long departureId, int seats, String actor) {
        return jdbc.update("""
            UPDATE departure
               SET remaining_seats = remaining_seats - ?, updated_at = clock_timestamp(), updated_by = ?
             WHERE departure_id = ? AND remaining_seats >= ?
            """, seats, actor, departureId, seats) == 1;
    }

    @Override
    public boolean restoreSeats(long departureId, int seats, String actor) {
        return jdbc.update("""
            UPDATE departure
               SET remaining_seats = remaining_seats + ?, updated_at = clock_timestamp(), updated_by = ?
             WHERE departure_id = ?
            """, seats, actor, departureId) == 1;
    }

    @Override
    public boolean releaseHold(long reservationHoldId, String actor) {
        return jdbc.update("""
            UPDATE reservation_hold
               SET status = 'RELEASED', ended_at = clock_timestamp(), updated_at = clock_timestamp(),
                   updated_by = ?
             WHERE reservation_hold_id = ? AND status = 'ACTIVE' AND NOT in_payment
            """, actor, reservationHoldId) == 1;
    }

    @Override
    public long createHold(long memberId, long departureId, ReservationParty party, String sessionHash,
                           java.time.Instant expiresAt, String actor) {
        return jdbc.queryForObject("""
            INSERT INTO reservation_hold (member_id, departure_id, adult_seats, child_seats, session_hash,
                                          expires_at, created_by, updated_by)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            RETURNING reservation_hold_id
            """, Long.class, memberId, departureId, party.adults(), party.children(), sessionHash,
            Timestamp.from(expiresAt), actor, actor);
    }
}
