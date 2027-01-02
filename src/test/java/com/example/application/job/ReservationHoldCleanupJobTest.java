package com.example.application.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.application.reservation.CardPaymentResultInquiry;
import com.example.application.reservation.ReservationConfirmationResult;
import com.example.application.MutableClock;
import com.example.domain.code.JobExecutionStatus;
import com.example.domain.code.PaymentOrderStatus;
import com.example.domain.job.JobId;
import com.example.domain.reservation.CardPaymentOrderStore;
import com.example.domain.reservation.ReservationHoldCleanupStore;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

class ReservationHoldCleanupJobTest {

    private static final Instant NOW = Instant.parse("2027-01-02T00:00:00Z");

    @Test
    @Tag("REQ-22015")
    @Tag("REQ-23007")
    @Tag("S-26-015/D-15001/1")
    void 期限切れで決済中でない仮押さえを解放する() {
        FakeHolds holds = new FakeHolds(new ReservationHoldCleanupStore.Candidate(17, false));
        FakeContext context = new FakeContext();

        JobExecutionStatus status = job(holds, new FakeOrders(), order -> null).run(context);

        assertThat(status).isEqualTo(JobExecutionStatus.SUCCEEDED);
        assertThat(holds.released).containsExactly(17L);
        assertThat(context.transactions).isEqualTo(1);
    }

    @Test
    @Tag("REQ-22015")
    @Tag("REQ-23007")
    @Tag("S-26-015/D-15001/2")
    void 決済中は結果を照会し不明なら仮押さえを解放しない() {
        FakeHolds holds = new FakeHolds(new ReservationHoldCleanupStore.Candidate(18, true));
        FakeOrders orders = new FakeOrders();
        orders.order = new CardPaymentOrderStore.Order("po-18", "op-18", 18L, null, 100,
            PaymentOrderStatus.PENDING, null, "{}", null);
        List<String> inquiries = new ArrayList<>();

        JobExecutionStatus status = job(holds, orders, order -> {
            inquiries.add(order);
            return new ReservationConfirmationResult.CardPending(order);
        }).run(new FakeContext());

        assertThat(status).isEqualTo(JobExecutionStatus.SUCCEEDED);
        assertThat(inquiries).containsExactly("po-18");
        assertThat(holds.attempted).containsExactly(18L);
        assertThat(holds.released).isEmpty();
    }

    @Test
    @Tag("REQ-22015")
    @Tag("REQ-23007")
    @Tag("S-26-015/D-15001/1")
    void 個別の片付け障害があっても他の対象を処理し再実行可能で終わる() {
        FakeHolds holds = new FakeHolds(new ReservationHoldCleanupStore.Candidate(19, false),
            new ReservationHoldCleanupStore.Candidate(20, false));
        holds.failFor = 19L;

        assertThatThrownBy(() -> job(holds, new FakeOrders(), order -> null).run(new FakeContext()))
            .isInstanceOf(IllegalStateException.class);

        assertThat(holds.released).containsExactly(20L);
    }

    private static ReservationHoldCleanupJob job(FakeHolds holds, FakeOrders orders,
                                                   CardPaymentResultInquiry inquiries) {
        return new ReservationHoldCleanupJob(holds, orders, inquiries,
            new MutableClock(NOW));
    }

    private static final class FakeHolds implements ReservationHoldCleanupStore {
        private final List<Candidate> candidates;
        private final List<Long> attempted = new ArrayList<>();
        private final List<Long> released = new ArrayList<>();
        private Long failFor;

        private FakeHolds(Candidate... candidates) {
            this.candidates = List.of(candidates);
        }

        @Override
        public List<Candidate> findExpired(Instant now) {
            return candidates;
        }

        @Override
        public boolean releaseIfExpired(long reservationHoldId, Instant now, String actor) {
            if (Long.valueOf(reservationHoldId).equals(failFor)) {
                throw new IllegalStateException("test failure");
            }
            attempted.add(reservationHoldId);
            if (candidates.stream().anyMatch(candidate -> candidate.reservationHoldId() == reservationHoldId
                && candidate.inPayment())) {
                return false;
            }
            released.add(reservationHoldId);
            return true;
        }
    }

    private static final class FakeOrders implements CardPaymentOrderStore {
        private Order order;

        @Override
        public Optional<Order> find(String paymentOrderNo) {
            return Optional.ofNullable(order);
        }

        @Override
        public Optional<Order> latestForHold(long reservationHoldId) {
            return Optional.ofNullable(order);
        }

        @Override
        public int countByOperationKey(String operationKey) {
            return 0;
        }

        @Override
        public boolean create(Order order, String actor) {
            return false;
        }

        @Override
        public boolean updateResult(String paymentOrderNo, PaymentOrderStatus status, String cardPaymentNo,
                                   Long reservationId, Instant settledAt, String actor) {
            return false;
        }
    }

    private static final class FakeContext implements JobContext {
        private int transactions;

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
            transactions++;
            return work.get();
        }

        @Override
        public void saveProgress(String resumePoint, int deletedCount) {
        }
    }
}
