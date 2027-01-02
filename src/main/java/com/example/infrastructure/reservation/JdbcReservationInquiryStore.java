package com.example.infrastructure.reservation;

import com.example.domain.code.Codes;
import com.example.domain.code.DepartureStatus;
import com.example.domain.code.Gender;
import com.example.domain.code.ParticipantType;
import com.example.domain.code.PaymentMethod;
import com.example.domain.code.PaymentStatus;
import com.example.domain.code.ReservationStatus;
import com.example.domain.code.TourType;
import com.example.domain.code.VirtualAccountStatus;
import com.example.domain.reservation.ReservationInquiryStore;
import com.example.domain.reservation.TaxAmounts;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;

public final class JdbcReservationInquiryStore implements ReservationInquiryStore {
    private final JdbcTemplate jdbc;

    public JdbcReservationInquiryStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<Summary> list(long memberId, LocalDate today, long offset, int limit) {
        return jdbc.query("""
            SELECT r.reservation_id, r.reservation_no, t.tour_name, t.tour_type, d.departure_date,
                   r.adult_count, r.child_count, r.infant_count, r.total_price, r.status AS reservation_status,
                   r.payment_method, p.status AS payment_status, p.paid_amount, d.status AS departure_status
              FROM reservation r
              JOIN departure d ON d.departure_id = r.departure_id
              JOIN tour t ON t.tour_id = d.tour_id
              JOIN payment p ON p.payment_id = (SELECT MAX(p2.payment_id) FROM payment p2
                                                 WHERE p2.reservation_id = r.reservation_id)
             WHERE r.member_id = ?
             ORDER BY CASE WHEN r.status = ? OR d.departure_date < ? THEN 1 ELSE 0 END,
                      d.departure_date, r.reservation_id
             LIMIT ? OFFSET ?
            """, (rs, row) -> summary(rs), memberId, ReservationStatus.RESERVATION_CANCELLED.code(), today,
            limit, offset);
    }

    @Override
    public Optional<Detail> find(long memberId, long reservationId) {
        return jdbc.query("""
            SELECT r.reservation_id, r.reservation_no, t.tour_name, t.tour_type, d.departure_date,
                   r.adult_count, r.child_count, r.infant_count, r.total_price, r.status AS reservation_status,
                   r.payment_method, p.status AS payment_status, p.paid_amount, d.status AS departure_status
              FROM reservation r
              JOIN departure d ON d.departure_id = r.departure_id
              JOIN tour t ON t.tour_id = d.tour_id
              JOIN payment p ON p.payment_id = (SELECT MAX(p2.payment_id) FROM payment p2
                                                 WHERE p2.reservation_id = r.reservation_id)
             WHERE r.member_id = ? AND r.reservation_id = ?
            """, (rs, row) -> summary(rs), memberId, reservationId).stream().findFirst().map(reservation -> {
                var details = jdbc.query("""
                    SELECT r.contact_phone, r.contact_email, r.payment_due_date, va.account_number,
                           r.exclusive_price, r.tax_amount, r.tax_rate
                      FROM reservation r
                      LEFT JOIN virtual_account va ON va.reservation_id = r.reservation_id AND va.status = ?
                     WHERE r.member_id = ? AND r.reservation_id = ?
                    """, (rs, row) -> new Detail(reservation, rs.getString("contact_phone"),
                        rs.getString("contact_email"),
                        rs.getDate("payment_due_date") == null ? null : rs.getDate("payment_due_date").toLocalDate(),
                        rs.getString("account_number"), List.of(),
                        new TaxAmounts(reservation.totalPrice(), rs.getInt("exclusive_price"), rs.getInt("tax_amount")),
                        rs.getBigDecimal("tax_rate")),
                    VirtualAccountStatus.ASSIGNED.code(), memberId, reservationId);
                return details.stream().findFirst().map(detail -> new Detail(reservation, detail.contactPhone(),
                    detail.contactEmail(), detail.paymentDueDate(), detail.accountNumber(),
                    participants(memberId, reservationId), detail.amounts(), detail.taxRate())).orElse(null);
            });
    }

    private List<Participant> participants(long memberId, long reservationId) {
        return jdbc.query("""
            SELECT p.last_name, p.first_name, p.last_name_kana, p.first_name_kana, p.gender,
                   p.birth_date, p.participant_type
              FROM participant p JOIN reservation r ON r.reservation_id = p.reservation_id
             WHERE r.member_id = ? AND r.reservation_id = ?
             ORDER BY p.display_order
            """, (rs, row) -> new Participant(rs.getString("last_name"), rs.getString("first_name"),
            rs.getString("last_name_kana"), rs.getString("first_name_kana"),
            Codes.of(Gender.class, rs.getString("gender")), rs.getDate("birth_date").toLocalDate(),
            Codes.of(ParticipantType.class, rs.getString("participant_type"))), memberId, reservationId);
    }

    private static Summary summary(ResultSet rs) throws SQLException {
        return new Summary(rs.getLong("reservation_id"), rs.getString("reservation_no"), rs.getString("tour_name"),
            rs.getDate("departure_date").toLocalDate(), Codes.of(TourType.class, rs.getString("tour_type")),
            rs.getInt("adult_count"), rs.getInt("child_count"), rs.getInt("infant_count"), rs.getInt("total_price"),
            Codes.of(ReservationStatus.class, rs.getString("reservation_status")),
            Codes.of(PaymentMethod.class, rs.getString("payment_method")),
            Codes.of(PaymentStatus.class, rs.getString("payment_status")), rs.getInt("paid_amount"),
            Codes.of(DepartureStatus.class, rs.getString("departure_status")));
    }
}
