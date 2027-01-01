package com.example.infrastructure.banktransfer;

import com.example.application.job.JobBody;
import com.example.application.job.JobContext;
import com.example.application.outbound.OutboundMailPayload;
import com.example.domain.code.CancelReason;
import com.example.domain.code.Codes;
import com.example.domain.code.JobExecutionStatus;
import com.example.domain.code.MatchResult;
import com.example.domain.code.PaymentMethod;
import com.example.domain.code.PaymentStatus;
import com.example.domain.code.ReservationStatus;
import com.example.domain.code.VirtualAccountStatus;
import com.example.domain.job.JobId;
import com.example.domain.outbound.NewOutboundRequest;
import com.example.domain.outbound.OutboundRequestStore;
import com.example.domain.payment.BankTransferPaymentDecision;
import com.example.domain.payment.BankTransferPaymentRules;
import com.example.domain.time.BankCalendar;
import com.example.domain.time.BusinessTime;
import com.example.infrastructure.banktransfer.If11FixedWidthParser.If11Detail;
import com.example.infrastructure.report.R02CsvWriter;
import com.example.infrastructure.report.R02FileStore;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import org.springframework.jdbc.core.JdbcTemplate;

/** J110: ファイル全体を検証してから、明細ごとに実行権付きトランザクションで取り込む。 */
public final class BankTransferImportJob implements JobBody {

    private static final String ACTOR = "job:J110";

    private final If11Properties properties;
    private final If11FileParser parser;
    private final BankCalendar calendar;
    private final JdbcTemplate jdbc;
    private final OutboundRequestStore outbound;
    private final ReportOutput reportRows;

    public BankTransferImportJob(If11Properties properties, If11FileParser parser, BankCalendar calendar,
                                 JdbcTemplate jdbc, OutboundRequestStore outbound, Clock clock) {
        this(properties, parser, calendar, jdbc, outbound, output(properties, clock));
    }

    public BankTransferImportJob(If11Properties properties, If11FileParser parser, BankCalendar calendar,
                                 JdbcTemplate jdbc, OutboundRequestStore outbound,
                                 Consumer<List<R02CsvWriter.Row>> reportRows) {
        this(properties, parser, calendar, jdbc, outbound, (context, rows) -> reportRows.accept(rows));
    }

    private BankTransferImportJob(If11Properties properties, If11FileParser parser, BankCalendar calendar,
                                  JdbcTemplate jdbc, OutboundRequestStore outbound,
                                  ReportOutput reportRows) {
        this.properties = properties;
        this.parser = parser;
        this.calendar = calendar;
        this.jdbc = jdbc;
        this.outbound = outbound;
        this.reportRows = java.util.Objects.requireNonNull(reportRows);
    }

    @Override
    public JobId jobId() {
        return JobId.J110;
    }

    @Override
    public JobExecutionStatus run(JobContext context) {
        LocalDate date = context.businessDate();
        if (!calendar.isCalendarAvailable(date)) {
            throw new IllegalStateException("銀行営業日の暦がありません");
        }
        if (!calendar.isBusinessDay(date)) {
            context.ensureActive();
            reportRows.accept(context, List.of());
            return JobExecutionStatus.SUCCEEDED;
        }
        byte[] file;
        try {
            file = Files.readAllBytes(properties.inputFile(date));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        List<If11Detail> details = parser.parse(file).details();
        List<R02CsvWriter.Row> rows = new ArrayList<>();
        Set<DetailKey> reported = new HashSet<>();
        for (If11Detail detail : details) {
            R02CsvWriter.Row row = context.inTransaction(() -> {
                if (detail.cancellationOrCorrection()) {
                    return cancellationRow(detail);
                }
                if (reported.add(new DetailKey(detail.depositDate(), detail.accountNumber(), detail.inquiryNo()))) {
                    importDetail(detail);
                    return mismatchRow(detail);
                }
                return null;
            });
            if (row != null) {
                rows.add(row);
            }
        }
        context.ensureActive();
        reportRows.accept(context, List.copyOf(rows));
        return JobExecutionStatus.SUCCEEDED;
    }

    private static ReportOutput output(If11Properties properties, Clock clock) {
        R02FileStore store = new R02FileStore(properties.reportDirectoryPath(), clock, properties.reportPermissions());
        return (context, rows) -> store.write(context.businessDate(), rows, context::ensureActive);
    }

    @FunctionalInterface
    private interface ReportOutput {
        void accept(JobContext context, List<R02CsvWriter.Row> rows);
    }

    private R02CsvWriter.Row cancellationRow(If11Detail detail) {
        Account account = account(detail.accountNumber(), true);
        Assignment assignment = account == null ? null : assignment(account, detail.depositDate());
        List<ReportReservation> reservations = assignment == null || assignment.reservationId() == null ? List.of()
            : jdbc.query("SELECT reservation_no, total_price FROM reservation WHERE reservation_id = ?",
                (rs, row) -> new ReportReservation(rs.getString("reservation_no"), rs.getLong("total_price")),
                assignment.reservationId());
        ReportReservation reservation = reservations.isEmpty() ? null : reservations.getFirst();
        return new R02CsvWriter.Row(detail.depositDate(), detail.inquiryNo(), detail.accountNumber(),
            detail.remitterName(), detail.amount(), reservation == null ? null : reservation.number(),
            reservation == null ? null : reservation.totalPrice(), null, null,
            MatchResult.BANK_CORRECTION.label());
    }

    private R02CsvWriter.Row mismatchRow(If11Detail detail) {
        return jdbc.queryForObject("""
            SELECT b.match_result, r.reservation_no, r.total_price,
                (SELECT COALESCE(SUM(prior.amount), 0) FROM bank_deposit prior
                 WHERE prior.reservation_id = b.reservation_id AND prior.bank_deposit_id <= b.bank_deposit_id
                   AND prior.match_result IN (?, ?, ?)) AS paid
            FROM bank_deposit b LEFT JOIN reservation r ON r.reservation_id = b.reservation_id
            WHERE b.deposit_date = ? AND b.account_number = ? AND b.inquiry_no = ?
            """, (rs, row) -> {
                MatchResult result = Codes.of(MatchResult.class, rs.getString("match_result"));
                if (!result.isMismatch()) {
                    return null;
                }
                long totalValue = rs.getLong("total_price");
                Long total = rs.wasNull() ? null : totalValue;
                Long paid = result == MatchResult.UNDERPAID ? rs.getLong("paid") : null;
                return new R02CsvWriter.Row(detail.depositDate(), detail.inquiryNo(), detail.accountNumber(),
                    detail.remitterName(), detail.amount(), rs.getString("reservation_no"), total, paid,
                    paid == null ? null : Math.max(0, total - paid), result.label());
            }, MatchResult.UNDERPAID.code(), MatchResult.MATCHED.code(), MatchResult.OVERPAID.code(),
            detail.depositDate(), detail.accountNumber(), detail.inquiryNo());
    }

    private void importDetail(If11Detail detail) {
        Boolean imported = jdbc.queryForObject("""
            SELECT EXISTS (SELECT 1 FROM bank_deposit
                WHERE deposit_date = ? AND account_number = ? AND inquiry_no = ?)
            """, Boolean.class, detail.depositDate(), detail.accountNumber(), detail.inquiryNo());
        if (Boolean.TRUE.equals(imported)) {
            return;
        }
        Account account = account(detail.accountNumber(), false);
        Assignment assignment = account == null ? null : assignment(account, detail.depositDate());
        Reservation payment = assignment == null || assignment.reservationId() == null
            ? null : reservation(assignment.reservationId());
        if (account != null) {
            Account locked = account(detail.accountNumber(), true);
            if (!account.equals(locked) || !java.util.Objects.equals(assignment,
                assignment(locked, detail.depositDate()))) {
                throw new IllegalStateException("口座の割り当てが変わりました");
            }
        }
        BankTransferPaymentDecision decision = payment == null ? null : BankTransferPaymentRules.decide(
            detail.depositDate(), payment.departureDate(), detail.amount(), payment.paidAmount(), payment.totalPrice(),
            payment.reservationStatus(), payment.cancelReason(), payment.paymentStatus());
        MatchResult result = decision != null ? decision.matchResult()
            : assignment != null && assignment.reassignmentDay() ? MatchResult.REASSIGNMENT_DAY_DEPOSIT
            : MatchResult.UNASSIGNED_ACCOUNT;
        int inserted = jdbc.update("""
            INSERT INTO bank_deposit (inquiry_no, deposit_date, account_number, virtual_account_id, amount,
                remitter_name, match_result, reservation_id, import_job_id, created_by, updated_by)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT (deposit_date, account_number, inquiry_no) DO NOTHING
            """, detail.inquiryNo(), detail.depositDate(), detail.accountNumber(),
            account == null ? null : account.id(), detail.amount(), detail.remitterName(), result.code(),
            payment == null ? null : payment.reservationId(), jobId().name(), ACTOR, ACTOR);
        if (inserted == 0 || payment == null) {
            return;
        }
        boolean becamePaid = payment.paymentStatus() == PaymentStatus.UNPAID
            && decision.paymentStatus() == PaymentStatus.PAID;
        jdbc.update("""
            UPDATE payment SET paid_amount = ?, status = ?, payment_confirmed_at =
                CASE WHEN ? THEN clock_timestamp() ELSE payment_confirmed_at END,
                updated_at = clock_timestamp(), updated_by = ? WHERE payment_id = ?
            """, Math.toIntExact(decision.paidAmount()), decision.paymentStatus().code(), becamePaid, ACTOR,
            payment.paymentId());
        if (decision.refundAmount() > 0) {
            long recordedDeposits = jdbc.queryForObject("""
                SELECT COALESCE(SUM(amount), 0) FROM bank_deposit WHERE reservation_id = ?
                """, Long.class, payment.reservationId());
            long recordedRefunds = jdbc.queryForObject("""
                SELECT COALESCE(SUM(amount), 0) FROM refund WHERE payment_id = ?
                """, Long.class, payment.paymentId());
            if (Math.addExact(recordedRefunds, decision.refundAmount()) > recordedDeposits) {
                throw new IllegalStateException("返金額の合計が入金額を超えています");
            }
            jdbc.update("""
                INSERT INTO refund (payment_id, amount, reason, created_by, updated_by) VALUES (?, ?, ?, ?, ?)
                """, payment.paymentId(), Math.toIntExact(decision.refundAmount()), decision.refundReason().code(),
                ACTOR, ACTOR);
        }
        if (becamePaid) {
            if (payment.representativeName() == null || payment.representativeName().isBlank()) {
                throw new IllegalStateException("予約代表者が見つかりません");
            }
            outbound.register(NewOutboundRequest.mail("payment-confirmed:%d".formatted(payment.paymentId()),
                OutboundMailPayload.json("template", "M-00005", "reservationId", payment.reservationId(),
                    "to", payment.email(), "representativeName", payment.representativeName(),
                    "reservationNo", payment.reservationNo(), "tourName", payment.tourName(),
                    "departureDate", payment.departureDate().toString(), "amount", decision.paidAmount())), ACTOR);
        }
    }

    private Account account(String number, boolean lock) {
        List<Account> accounts = lock
            ? jdbc.query("SELECT virtual_account_id, status FROM virtual_account WHERE account_number = ? FOR UPDATE",
                (rs, row) -> new Account(rs.getLong("virtual_account_id"), rs.getString("status")), number)
            : jdbc.query("SELECT virtual_account_id, status FROM virtual_account WHERE account_number = ?",
                (rs, row) -> new Account(rs.getLong("virtual_account_id"), rs.getString("status")), number);
        return accounts.isEmpty() ? null : accounts.getFirst();
    }

    private Assignment assignment(Account account, LocalDate date) {
        List<AssignmentDate> history = jdbc.query("""
            SELECT reservation_id, assigned_at, released_on FROM account_assignment
            WHERE virtual_account_id = ? ORDER BY assigned_at, account_assignment_id
            """, (rs, row) -> new AssignmentDate(rs.getLong("reservation_id"),
                rs.getTimestamp("assigned_at").toInstant().atZone(BusinessTime.JST).toLocalDate(),
                rs.getObject("released_on", LocalDate.class)), account.id());
        AssignmentDate previous = null;
        for (AssignmentDate entry : history) {
            if (previous != null && entry.date().equals(date)) {
                return new Assignment(null, true);
            }
            if (entry.date().isAfter(date)) {
                break;
            }
            previous = entry;
        }
        if (previous == null || (VirtualAccountStatus.AVAILABLE.code().equals(account.status())
            && (previous.releasedOn() == null || date.isAfter(previous.releasedOn())))) {
            return null;
        }
        return new Assignment(previous.reservationId(), false);
    }

    private Reservation reservation(long reservationId) {
        return jdbc.queryForObject("""
            SELECT r.reservation_id, r.reservation_no, r.status AS reservation_status, r.cancel_reason,
                r.total_price, r.contact_email, d.departure_date, t.tour_name, p.payment_id, p.paid_amount,
                p.status AS payment_status,
                (SELECT last_name || first_name FROM participant WHERE reservation_id = r.reservation_id
                    ORDER BY display_order LIMIT 1) AS representative_name
            FROM reservation r JOIN departure d ON d.departure_id = r.departure_id
            JOIN tour t ON t.tour_id = d.tour_id
            JOIN payment p ON p.reservation_id = r.reservation_id AND p.payment_method = ?
            WHERE r.reservation_id = ? FOR UPDATE OF r, p
            """, (rs, row) -> {
                String cancel = rs.getString("cancel_reason");
                return new Reservation(rs.getLong("reservation_id"), rs.getString("reservation_no"),
                    Codes.of(ReservationStatus.class, rs.getString("reservation_status")),
                    cancel == null ? null : Codes.of(CancelReason.class, cancel),
                    rs.getLong("total_price"), rs.getString("contact_email"),
                    rs.getDate("departure_date").toLocalDate(), rs.getString("tour_name"), rs.getLong("payment_id"),
                    rs.getLong("paid_amount"), Codes.of(PaymentStatus.class, rs.getString("payment_status")),
                    rs.getString("representative_name"));
            }, PaymentMethod.BANK_TRANSFER.code(), reservationId);
    }

    private record Account(long id, String status) { }
    private record DetailKey(LocalDate date, String accountNumber, String inquiryNo) { }
    private record AssignmentDate(long reservationId, LocalDate date, LocalDate releasedOn) { }
    private record Assignment(Long reservationId, boolean reassignmentDay) { }
    private record ReportReservation(String number, long totalPrice) { }
    private record Reservation(long reservationId, String reservationNo, ReservationStatus reservationStatus,
                               CancelReason cancelReason, long totalPrice, String email, LocalDate departureDate,
                               String tourName, long paymentId, long paidAmount, PaymentStatus paymentStatus,
                               String representativeName) { }
}
