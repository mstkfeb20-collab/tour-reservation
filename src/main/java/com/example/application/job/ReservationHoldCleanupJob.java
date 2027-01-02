package com.example.application.job;

import com.example.domain.code.JobExecutionStatus;
import com.example.domain.code.PaymentOrderStatus;
import com.example.domain.job.JobId;
import com.example.domain.reservation.CardPaymentOrderStore;
import com.example.domain.reservation.ReservationHoldCleanupStore;
import com.example.domain.job.LeaseLostException;
import com.example.application.reservation.CardPaymentResultInquiry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/** J170 期限切れ仮押さえの片付け。決済照会はDBトランザクションの外で行う。 */
public final class ReservationHoldCleanupJob implements JobBody {

    private static final String ACTOR = "job:J170";
    private static final Duration RUN_LIMIT = Duration.ofMinutes(4);

    private final ReservationHoldCleanupStore holds;
    private final CardPaymentOrderStore paymentOrders;
    private final CardPaymentResultInquiry paymentResults;
    private final Clock clock;

    public ReservationHoldCleanupJob(ReservationHoldCleanupStore holds, CardPaymentOrderStore paymentOrders,
                                     CardPaymentResultInquiry paymentResults, Clock clock) {
        this.holds = holds;
        this.paymentOrders = paymentOrders;
        this.paymentResults = paymentResults;
        this.clock = clock;
    }

    @Override
    public JobId jobId() {
        return JobId.J170;
    }

    @Override
    public JobExecutionStatus run(JobContext context) {
        Instant deadline = clock.instant().plus(RUN_LIMIT);
        RuntimeException failure = null;
        for (ReservationHoldCleanupStore.Candidate hold : holds.findExpired(clock.instant())) {
            context.ensureActive();
            if (!clock.instant().isBefore(deadline)) {
                return JobExecutionStatus.RETRYABLE;
            }
            try {
                if (hold.inPayment()) {
                    paymentOrders.latestForHold(hold.reservationHoldId())
                        .filter(order -> order.status() == PaymentOrderStatus.PENDING
                            || order.status() == PaymentOrderStatus.UNKNOWN)
                        .ifPresent(order -> paymentResults.inquireAndHandle(order.paymentOrderNo()));
                }
                context.inTransaction(() -> holds.releaseIfExpired(
                    hold.reservationHoldId(), clock.instant(), ACTOR));
            } catch (LeaseLostException e) {
                throw e;
            } catch (RuntimeException e) {
                if (failure == null) {
                    failure = e;
                }
            }
        }
        if (failure != null) {
            throw failure;
        }
        return JobExecutionStatus.SUCCEEDED;
    }
}
