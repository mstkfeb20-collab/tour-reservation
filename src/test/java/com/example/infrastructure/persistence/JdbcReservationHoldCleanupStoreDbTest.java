package com.example.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.application.job.JobContext;
import com.example.application.job.ReservationHoldCleanupJob;
import com.example.application.reservation.CardPaymentResultInquiry;
import com.example.domain.code.JobExecutionStatus;
import com.example.domain.job.JobId;
import com.example.domain.reservation.ReservationHoldCleanupStore;
import com.example.infrastructure.reservation.JdbcReservationEntryStore;
import com.example.infrastructure.reservation.JdbcReservationHoldCleanupStore;
import com.example.infrastructure.tx.JdbcRowLocker;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.Optional;
import java.util.function.Supplier;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Import({JdbcReservationHoldCleanupStore.class, JdbcRowLocker.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class JdbcReservationHoldCleanupStoreDbTest extends PostgresTestBase {

    private static final Instant NOW = Instant.parse("2027-01-02T00:00:00Z");

    @Autowired JdbcReservationHoldCleanupStore store;
    @Autowired PlatformTransactionManager transactionManager;

    @Test
    @Tag("REQ-22015")
    @Tag("REQ-23007")
    @Tag("S-26-015/D-15001/5")
    void J170の起動から期限切れ仮押さえの解放と残席回復まで処理する() {
        long memberId = savedMember();
        long departureId = savedDeparture();
        String hash = sessionHash();
        addSession(memberId, hash, "ACTIVE", NOW.minus(Duration.ofMinutes(30)),
            NOW.minus(Duration.ofHours(1)));
        long holdId = addHold(memberId, departureId, hash, false);
        CardPaymentResultInquiry noPayment = orderNo -> {
            throw new AssertionError("決済中でない対象は照会しない");
        };
        var job = new ReservationHoldCleanupJob(store, new JdbcReservationEntryStore(jdbc), noPayment,
            Clock.fixed(NOW, ZoneOffset.UTC));

        JobExecutionStatus result = job.run(new TestJobContext(new TransactionTemplate(transactionManager)));

        assertThat(result).isEqualTo(JobExecutionStatus.SUCCEEDED);
        assertThat(jdbc.queryForObject(
            "SELECT status FROM reservation_hold WHERE reservation_hold_id = ?", String.class, holdId))
            .isEqualTo("RELEASED");
        assertThat(jdbc.queryForObject(
            "SELECT remaining_seats FROM departure WHERE departure_id = ?", Integer.class, departureId))
            .isEqualTo(20);
    }

    @Test
    @Tag("REQ-22015")
    @Tag("REQ-23007")
    @Tag("S-26-015/D-15003/4")
    void 無操作30分と絶対期限12時間の境界で対象を選ぶ() {
        long departureId = savedDeparture();
        long idleBoundary = savedMember();
        long absoluteBoundary = savedMember();
        long stillActive = savedMember();
        long idleHold = addSessionAndHold(idleBoundary, departureId, NOW.minus(Duration.ofMinutes(30)),
            NOW.minus(Duration.ofHours(1)), false);
        long absoluteHold = addSessionAndHold(absoluteBoundary, departureId, NOW.minus(Duration.ofMinutes(1)),
            NOW.minus(Duration.ofHours(12)), false);
        long activeHold = addSessionAndHold(stillActive, departureId, NOW.minus(Duration.ofMinutes(30).minusSeconds(1)),
            NOW.minus(Duration.ofHours(1)), false);

        assertThat(store.findExpired(NOW)).extracting(ReservationHoldCleanupStore.Candidate::reservationHoldId)
            .contains(idleHold, absoluteHold)
            .doesNotContain(activeHold);
    }

    @Test
    @Tag("REQ-22015")
    @Tag("REQ-23007")
    @Tag("S-26-015/D-15003/2")
    void 再実行しても仮押さえと残席を一度だけ更新する() {
        long memberId = savedMember();
        long departureId = savedDeparture();
        String hash = sessionHash();
        addSession(memberId, hash, "ENDED", NOW.minus(Duration.ofHours(1)), NOW.minus(Duration.ofHours(2)));
        long holdId = addHold(memberId, departureId, hash, false);

        boolean first = new TransactionTemplate(transactionManager)
            .execute(status -> store.releaseIfExpired(holdId, NOW, ACTOR));
        boolean second = new TransactionTemplate(transactionManager)
            .execute(status -> store.releaseIfExpired(holdId, NOW, ACTOR));

        assertThat(first).isTrue();
        assertThat(second).isFalse();
        assertThat(jdbc.queryForObject(
            "SELECT remaining_seats FROM departure WHERE departure_id = ?", Integer.class, departureId))
            .isEqualTo(20);
        assertThat(jdbc.queryForObject(
            "SELECT status FROM reservation_hold WHERE reservation_hold_id = ?", String.class, holdId))
            .isEqualTo("RELEASED");
    }

    @Test
    @Tag("REQ-22015")
    @Tag("REQ-23007")
    @Tag("S-26-015/D-15003/4")
    void 決済中の期限切れ仮押さえは解放しない() {
        long memberId = savedMember();
        long departureId = savedDeparture();
        String hash = sessionHash();
        addSession(memberId, hash, "ENDED", NOW.minus(Duration.ofHours(1)), NOW.minus(Duration.ofHours(2)));
        long holdId = addHold(memberId, departureId, hash, true);

        boolean released = new TransactionTemplate(transactionManager)
            .execute(status -> store.releaseIfExpired(holdId, NOW, ACTOR));

        assertThat(released).isFalse();
        assertThat(jdbc.queryForObject(
            "SELECT remaining_seats FROM departure WHERE departure_id = ?", Integer.class, departureId))
            .isEqualTo(18);
        assertThat(jdbc.queryForObject(
            "SELECT status FROM reservation_hold WHERE reservation_hold_id = ?", String.class, holdId))
            .isEqualTo("ACTIVE");
    }

    @Test
    @Tag("REQ-22015")
    @Tag("REQ-23007")
    @Tag("S-26-015/D-15008/2")
    void 同時に再実行しても残席の二重回復が起きない() throws Exception {
        long memberId = savedMember();
        long departureId = savedDeparture();
        String hash = sessionHash();
        addSession(memberId, hash, "ENDED", NOW.minus(Duration.ofHours(1)), NOW.minus(Duration.ofHours(2)));
        long holdId = addHold(memberId, departureId, hash, false);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> releaseAfterBarrier(holdId, ready, start));
            var second = executor.submit(() -> releaseAfterBarrier(holdId, ready, start));
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            assertThat((Boolean.TRUE.equals(first.get(10, TimeUnit.SECONDS)) ? 1 : 0)
                + (Boolean.TRUE.equals(second.get(10, TimeUnit.SECONDS)) ? 1 : 0))
                .isEqualTo(1);
        }

        assertThat(jdbc.queryForObject(
            "SELECT remaining_seats FROM departure WHERE departure_id = ?", Integer.class, departureId))
            .isEqualTo(20);
    }

    private boolean releaseAfterBarrier(long holdId, CountDownLatch ready, CountDownLatch start) throws Exception {
        ready.countDown();
        if (!start.await(5, TimeUnit.SECONDS)) {
            throw new IllegalStateException("test start timed out");
        }
        return Boolean.TRUE.equals(new TransactionTemplate(transactionManager)
            .execute(status -> store.releaseIfExpired(holdId, NOW, ACTOR)));
    }

    private long addSessionAndHold(long memberId, long departureId, Instant lastActivity, Instant createdAt,
                                   boolean inPayment) {
        String hash = sessionHash();
        addSession(memberId, hash, "ACTIVE", lastActivity, createdAt);
        return addHold(memberId, departureId, hash, inPayment);
    }

    private void addSession(long memberId, String hash, String status, Instant lastActivity, Instant createdAt) {
        jdbc.update("""
            INSERT INTO app_session (session_hash, member_id, status, end_reason, last_activity_at, ended_at,
                                     created_at, created_by, updated_by)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
            """, hash, memberId, status, "ENDED".equals(status) ? "LOGOUT" : null,
            java.sql.Timestamp.from(lastActivity),
            "ENDED".equals(status) ? java.sql.Timestamp.from(lastActivity) : null,
            java.sql.Timestamp.from(createdAt), ACTOR, ACTOR);
    }

    private long addHold(long memberId, long departureId, String hash, boolean inPayment) {
        jdbc.update("UPDATE departure SET remaining_seats = remaining_seats - 2 WHERE departure_id = ?",
            departureId);
        return jdbc.queryForObject("""
            INSERT INTO reservation_hold (member_id, departure_id, adult_seats, child_seats, session_hash,
                                          in_payment, expires_at, created_by, updated_by)
            VALUES (?, ?, 2, 0, ?, ?, ?, ?, ?)
            RETURNING reservation_hold_id
            """, Long.class, memberId, departureId, hash, inPayment, java.sql.Timestamp.from(NOW.plusSeconds(3600)),
            ACTOR, ACTOR);
    }

    private static final class TestJobContext implements JobContext {
        private final TransactionTemplate transactions;

        private TestJobContext(TransactionTemplate transactions) {
            this.transactions = transactions;
        }

        @Override
        public JobId jobId() {
            return JobId.J170;
        }

        @Override
        public LocalDate businessDate() {
            return LocalDate.of(2027, 1, 2);
        }

        @Override
        public int runNo() {
            return 1;
        }

        @Override
        public boolean scheduled() {
            return true;
        }

        @Override
        public Optional<String> resumePoint() {
            return Optional.empty();
        }

        @Override
        public int deletedCount() {
            return 0;
        }

        @Override
        public void ensureActive() {
        }

        @Override
        public <T> T inTransaction(Supplier<T> work) {
            return transactions.execute(status -> work.get());
        }

        @Override
        public void saveProgress(String resumePoint, int deletedCount) {
        }
    }
}
