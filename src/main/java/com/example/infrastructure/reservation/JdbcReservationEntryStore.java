package com.example.infrastructure.reservation;

import com.example.domain.code.Codes;
import com.example.domain.code.DepartureStatus;
import com.example.domain.code.Gender;
import com.example.domain.code.HoldStatus;
import com.example.domain.code.MemberStatus;
import com.example.domain.code.OutboundRequestStatus;
import com.example.domain.code.PaymentMethod;
import com.example.domain.code.PaymentOrderStatus;
import com.example.domain.code.PaymentStatus;
import com.example.domain.code.ReservationStatus;
import com.example.domain.code.TourType;
import com.example.domain.code.VirtualAccountStatus;
import com.example.domain.reservation.CardPaymentOrderStore;
import com.example.domain.reservation.ReservationEntryStore;
import com.example.domain.reservation.ReservationParty;
import com.example.domain.reservation.ReservationContact;
import com.example.domain.reservation.ReservationQuote;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;

/** JDBC access for starting a reservation hold. */
public final class JdbcReservationEntryStore implements ReservationEntryStore, CardPaymentOrderStore {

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
            rs.getString("phone"), rs.getString("email"),
            MemberStatus.ACTIVE.code().equals(rs.getString("status"))),
            memberId).stream().findFirst();
    }

    @Override
    public Optional<Departure> findDeparture(long departureId) {
        return jdbc.query("""
            SELECT d.departure_id, t.tour_name, d.departure_date, d.adult_price, d.child_price, d.remaining_seats,
                   d.status, t.tour_type
              FROM departure d
              JOIN tour t ON t.tour_id = d.tour_id
             WHERE d.departure_id = ?
            """, (rs, row) -> new Departure(rs.getLong("departure_id"), rs.getString("tour_name"),
            rs.getDate("departure_date").toLocalDate(), rs.getInt("adult_price"), rs.getInt("child_price"),
            rs.getInt("remaining_seats"), Codes.of(DepartureStatus.class, rs.getString("status")),
            Codes.of(TourType.class, rs.getString("tour_type"))),
            departureId).stream().findFirst();
    }

    @Override
    public Optional<ActiveHold> findActiveHold(long memberId) {
        return jdbc.query("""
            SELECT reservation_hold_id, departure_id, adult_seats, child_seats, session_hash, expires_at, in_payment
              FROM reservation_hold
             WHERE member_id = ? AND status = ?
            """, (rs, row) -> new ActiveHold(rs.getLong("reservation_hold_id"), rs.getLong("departure_id"),
            rs.getInt("adult_seats"), rs.getInt("child_seats"), rs.getString("session_hash"),
            rs.getTimestamp("expires_at").toInstant(), rs.getBoolean("in_payment")),
            memberId, HoldStatus.ACTIVE.code()).stream().findFirst();
    }

    @Override
    public Optional<ActiveHold> findActiveHoldById(long reservationHoldId) {
        return jdbc.query("""
            SELECT reservation_hold_id, departure_id, adult_seats, child_seats, session_hash, expires_at, in_payment
              FROM reservation_hold
             WHERE reservation_hold_id = ? AND status = ?
            """, (rs, row) -> new ActiveHold(rs.getLong("reservation_hold_id"), rs.getLong("departure_id"),
            rs.getInt("adult_seats"), rs.getInt("child_seats"), rs.getString("session_hash"),
            rs.getTimestamp("expires_at").toInstant(), rs.getBoolean("in_payment")),
            reservationHoldId, HoldStatus.ACTIVE.code()).stream().findFirst();
    }

    @Override
    public int availableAccountCount() {
        return jdbc.queryForObject("SELECT count(*) FROM virtual_account WHERE status = ?", Integer.class,
            VirtualAccountStatus.AVAILABLE.code());
    }

    @Override
    public List<Long> availableAccountIds() {
        return jdbc.queryForList(
            "SELECT virtual_account_id FROM virtual_account WHERE status = ? ORDER BY virtual_account_id",
            Long.class, VirtualAccountStatus.AVAILABLE.code());
    }

    @Override
    public boolean accountAvailable(long virtualAccountId) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
            "SELECT EXISTS (SELECT 1 FROM virtual_account WHERE virtual_account_id = ? AND status = ?)",
            Boolean.class, virtualAccountId, VirtualAccountStatus.AVAILABLE.code()));
    }

    @Override
    public Optional<Reservation> createReservation(String reservationNo, long memberId, long departureId,
                                                    ReservationParty party, ReservationQuote quote,
                                                    ReservationContact contact, PaymentMethod paymentMethod,
                                                    LocalDate paymentDueDate, String actor) {
        return jdbc.query("""
            INSERT INTO reservation (reservation_no, member_id, departure_id, adult_count, child_count, infant_count,
                                     total_price, exclusive_price, tax_amount, tax_rate,
                                     contact_phone, contact_email, payment_method, payment_due_date,
                                     representative_name, representative_postal_code, representative_address,
                                     created_by, updated_by)
            SELECT ?, member_id, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?,
                   last_name || first_name, postal_code, address, ?, ?
              FROM member WHERE member_id = ?
            ON CONFLICT ON CONSTRAINT uq_reservation_no DO NOTHING
            RETURNING reservation_id, reservation_no
            """, (rs, row) -> new Reservation(rs.getLong("reservation_id"), rs.getString("reservation_no").trim()),
            reservationNo, departureId, party.adults(), party.children(), party.infants(), quote.amounts().inclusive(),
            quote.amounts().exclusive(), quote.amounts().tax(), quote.rate(),
            contact.phone(), contact.email(), paymentMethod.code(),
            paymentDueDate == null ? null : Date.valueOf(paymentDueDate), actor, actor, memberId)
            .stream().findFirst();
    }

    @Override
    public void createParticipants(long reservationId, List<Participant> participants, String actor) {
        jdbc.batchUpdate("""
            INSERT INTO participant (reservation_id, display_order, last_name, first_name, last_name_kana,
                                     first_name_kana, gender, birth_date, participant_type, created_by, updated_by)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """, participants, participants.size(), (statement, participant) -> {
            statement.setLong(1, reservationId);
            statement.setInt(2, participant.order());
            statement.setString(3, participant.lastName());
            statement.setString(4, participant.firstName());
            statement.setString(5, participant.lastNameKana());
            statement.setString(6, participant.firstNameKana());
            statement.setString(7, participant.gender().name());
            statement.setDate(8, Date.valueOf(participant.birthDate()));
            statement.setString(9, participant.type().name());
            statement.setString(10, actor);
            statement.setString(11, actor);
        });
    }

    @Override
    public void createUnpaidPayment(long reservationId, int amount, String actor) {
        jdbc.update("""
            INSERT INTO payment (reservation_id, payment_method, amount, paid_amount, status, created_by, updated_by)
            VALUES (?, ?, ?, 0, ?, ?, ?)
            """, reservationId, PaymentMethod.BANK_TRANSFER.code(), amount, PaymentStatus.UNPAID.code(), actor, actor);
    }

    @Override
    public void createPaidCardPayment(long reservationId, int amount, String paymentOrderNo, String cardPaymentNo,
                                      Instant confirmedAt, String actor) {
        jdbc.update("""
            INSERT INTO payment (reservation_id, payment_method, amount, paid_amount, status, payment_order_no,
                                 card_payment_no, payment_confirmed_at, created_by, updated_by)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """, reservationId, PaymentMethod.CARD.code(), amount, amount, PaymentStatus.PAID.code(),
            paymentOrderNo, cardPaymentNo, Timestamp.from(confirmedAt), actor, actor);
    }

    @Override
    public boolean assignVirtualAccount(long virtualAccountId, long reservationId, Instant assignedAt, String actor) {
        if (jdbc.update("""
            UPDATE virtual_account
               SET status = ?, reservation_id = ?, updated_at = clock_timestamp(), updated_by = ?
             WHERE virtual_account_id = ? AND status = ?
            """, VirtualAccountStatus.ASSIGNED.code(), reservationId, actor, virtualAccountId,
            VirtualAccountStatus.AVAILABLE.code()) != 1) {
            return false;
        }
        jdbc.update("""
            INSERT INTO account_assignment (virtual_account_id, reservation_id, assigned_at, created_by, updated_by)
            VALUES (?, ?, ?, ?, ?)
            """, virtualAccountId, reservationId, Timestamp.from(assignedAt), actor, actor);
        return true;
    }

    @Override
    public boolean convertHold(long reservationHoldId, String actor) {
        return jdbc.update("""
            UPDATE reservation_hold
               SET status = ?, ended_at = clock_timestamp(), updated_at = clock_timestamp(),
                   updated_by = ?
             WHERE reservation_hold_id = ? AND status = ? AND NOT in_payment
            """, HoldStatus.CONVERTED.code(), actor, reservationHoldId, HoldStatus.ACTIVE.code()) == 1;
    }

    @Override
    public boolean convertPaymentHold(long reservationHoldId, String actor) {
        return jdbc.update("""
            UPDATE reservation_hold
               SET status = ?, in_payment = FALSE, ended_at = clock_timestamp(),
                   updated_at = clock_timestamp(), updated_by = ?
             WHERE reservation_hold_id = ? AND status = ? AND in_payment
            """, HoldStatus.CONVERTED.code(), actor, reservationHoldId, HoldStatus.ACTIVE.code()) == 1;
    }

    @Override
    public boolean setHoldInPayment(long reservationHoldId, boolean inPayment, String actor) {
        return jdbc.update("""
            UPDATE reservation_hold
               SET in_payment = ?, updated_at = clock_timestamp(), updated_by = ?
             WHERE reservation_hold_id = ? AND status = ? AND in_payment = ?
            """, inPayment, actor, reservationHoldId, HoldStatus.ACTIVE.code(), !inPayment) == 1;
    }

    @Override
    public boolean releaseHoldAndRestoreSeats(long reservationHoldId, long departureId, int seats, String actor) {
        if (releaseHold(reservationHoldId, actor)) {
            return restoreSeats(departureId, seats, actor);
        }
        return false;
    }

    @Override
    public Optional<Completion> findCompletion(String reservationNo) {
        return jdbc.query("""
            SELECT r.member_id, r.reservation_no, t.tour_name, d.departure_date, r.total_price,
                   r.exclusive_price, r.tax_amount, r.tax_rate,
                   r.payment_method, r.payment_due_date, va.account_number,
                   EXISTS (SELECT 1 FROM outbound_request o
                            WHERE o.request_key = 'reservation-confirmed:' || r.reservation_id
                             AND o.status = ?) AS confirmation_email_sent
              FROM reservation r
              JOIN departure d ON d.departure_id = r.departure_id
              JOIN tour t ON t.tour_id = d.tour_id
              LEFT JOIN virtual_account va ON va.reservation_id = r.reservation_id AND va.status = ?
             WHERE r.reservation_no = ? AND r.status = ?
            """, (rs, row) -> new Completion(rs.getLong("member_id"), rs.getString("reservation_no").trim(),
            rs.getString("tour_name"), rs.getDate("departure_date").toLocalDate(), rs.getInt("total_price"),
            PaymentMethod.valueOf(rs.getString("payment_method")),
            rs.getDate("payment_due_date") == null ? null : rs.getDate("payment_due_date").toLocalDate(),
            rs.getString("account_number"), rs.getBoolean("confirmation_email_sent"), rs.getInt("exclusive_price"),
            rs.getInt("tax_amount"), rs.getBigDecimal("tax_rate")),
            OutboundRequestStatus.DONE.code(), VirtualAccountStatus.ASSIGNED.code(), reservationNo,
            ReservationStatus.RESERVED.code()).stream().findFirst();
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
               SET status = ?, ended_at = clock_timestamp(), updated_at = clock_timestamp(),
                   updated_by = ?
             WHERE reservation_hold_id = ? AND status = ? AND NOT in_payment
            """, HoldStatus.RELEASED.code(), actor, reservationHoldId, HoldStatus.ACTIVE.code()) == 1;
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

    @Override
    public Optional<Order> find(String paymentOrderNo) {
        return jdbc.query("""
            SELECT po.payment_order_no, po.operation_key, po.reservation_hold_id, po.reservation_id, po.amount,
                   po.status, po.card_payment_no, po.reservation_input::text AS reservation_input,
                   r.reservation_no
              FROM payment_order po
              LEFT JOIN reservation r ON r.reservation_id = po.reservation_id
             WHERE payment_order_no = ?
            """, (rs, row) -> new Order(rs.getString("payment_order_no"), rs.getString("operation_key"),
            rs.getObject("reservation_hold_id", Long.class), rs.getObject("reservation_id", Long.class),
            rs.getInt("amount"), PaymentOrderStatus.valueOf(rs.getString("status")),
            rs.getString("card_payment_no"), rs.getString("reservation_input"), rs.getString("reservation_no")),
            paymentOrderNo)
            .stream().findFirst();
    }

    @Override
    public Optional<Order> latestForHold(long reservationHoldId) {
        return jdbc.query("""
            SELECT po.payment_order_no, po.operation_key, po.reservation_hold_id, po.reservation_id, po.amount,
                   po.status, po.card_payment_no, po.reservation_input::text AS reservation_input,
                   r.reservation_no
              FROM payment_order po
              LEFT JOIN reservation r ON r.reservation_id = po.reservation_id
             WHERE po.reservation_hold_id = ?
             ORDER BY po.created_at DESC, po.payment_order_no DESC
             LIMIT 1
            """, (rs, row) -> new Order(rs.getString("payment_order_no"), rs.getString("operation_key"),
            rs.getObject("reservation_hold_id", Long.class), rs.getObject("reservation_id", Long.class),
            rs.getInt("amount"), PaymentOrderStatus.valueOf(rs.getString("status")),
            rs.getString("card_payment_no"), rs.getString("reservation_input"), rs.getString("reservation_no")),
            reservationHoldId)
            .stream().findFirst();
    }

    @Override
    public int countByOperationKey(String operationKey) {
        return jdbc.queryForObject("SELECT count(*) FROM payment_order WHERE operation_key = ?",
            Integer.class, operationKey);
    }

    @Override
    public boolean create(Order order, String actor) {
        jdbc.update("""
            INSERT INTO payment_order (payment_order_no, operation_key, reservation_hold_id, reservation_id,
                                       amount, status, card_payment_no, reservation_input, created_by, updated_by)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?, ?)
            """, order.paymentOrderNo(), order.operationKey(), order.reservationHoldId(), order.reservationId(),
            order.amount(), order.status().name(), order.cardPaymentNo(), order.reservationInput(), actor, actor);
        return true;
    }

    @Override
    public boolean updateResult(String paymentOrderNo, PaymentOrderStatus status, String cardPaymentNo,
                                Long reservationId, Instant settledAt, String actor) {
        return jdbc.update("""
            UPDATE payment_order
               SET status = ?, card_payment_no = ?, reservation_id = ?, settled_at = ?,
                   updated_at = clock_timestamp(), updated_by = ?
             WHERE payment_order_no = ?
            """, status.name(), cardPaymentNo, reservationId,
            settledAt == null ? null : Timestamp.from(settledAt), actor, paymentOrderNo) == 1;
    }
}
