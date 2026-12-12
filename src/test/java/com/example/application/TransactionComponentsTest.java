package com.example.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.application.tx.ConcurrentUpdateException;
import com.example.application.tx.LockedExecutor;
import com.example.application.tx.LockedOperation;
import com.example.application.tx.Retrier;
import com.example.application.tx.RetryPolicy;
import com.example.application.tx.TransientFailureException;
import com.example.domain.lock.LockKey;
import com.example.domain.lock.LockOrderViolationException;
import com.example.domain.lock.LockSession;
import com.example.domain.lock.LockTarget;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TransactionComponentsTest {

    private final FakeTransactionBoundary tx = new FakeTransactionBoundary();
    private final List<LockKey> locked = new ArrayList<>();

    private static LockKey key(LockTarget t, long id) {
        return new LockKey(t, id);
    }

    @Test
    @DisplayName("ロックの順は会員→出発日→セッション→仮押さえ→決済注文→予約→支払→振込口座→受付トークン（D-06007/7）")
    void lockOrder() {
        LockSession s = new LockSession(k -> locked.add(k));
        List<LockKey> failed = s.lockAll(List.of(key(LockTarget.PAYMENT, 2), key(LockTarget.MEMBER, 9),
            key(LockTarget.RESERVATION, 5), key(LockTarget.MEMBER, 3), key(LockTarget.MEMBER, 3),
            key(LockTarget.DEPARTURE, 1), key(LockTarget.HOLD, 1), key(LockTarget.VIRTUAL_ACCOUNT, 1),
            new LockKey(LockTarget.PAYMENT_ORDER, "order-b"), new LockKey(LockTarget.PAYMENT_ORDER, "order-a"),
            new LockKey(LockTarget.RECEPTION_TOKEN, "b".repeat(64)),
            new LockKey(LockTarget.SESSION, "a".repeat(64))));
        assertThat(failed).isEmpty();
        assertThat(locked).containsExactly(key(LockTarget.MEMBER, 3), key(LockTarget.MEMBER, 9),
            key(LockTarget.DEPARTURE, 1), new LockKey(LockTarget.SESSION, "a".repeat(64)),
            key(LockTarget.HOLD, 1), new LockKey(LockTarget.PAYMENT_ORDER, "order-a"),
            new LockKey(LockTarget.PAYMENT_ORDER, "order-b"), key(LockTarget.RESERVATION, 5), key(LockTarget.PAYMENT, 2),
            key(LockTarget.VIRTUAL_ACCOUNT, 1), new LockKey(LockTarget.RECEPTION_TOKEN, "b".repeat(64)));
        assertThat(new LockKey(LockTarget.SESSION, "a".repeat(64)).toString()).doesNotContain("a".repeat(64));
    }

    @Test
    @DisplayName("順に反するロックは拒み、同じ行の再取得は何もしない。取れなかった行は返す")
    void lockViolation() {
        LockSession s = new LockSession(k -> {
            locked.add(k);
            return k.id() != 7;
        });
        s.lock(key(LockTarget.RESERVATION, 1));
        assertThat(s.lock(key(LockTarget.RESERVATION, 1))).isTrue();
        assertThat(locked).hasSize(1);
        assertThatThrownBy(() -> s.lock(key(LockTarget.MEMBER, 1))).isInstanceOf(LockOrderViolationException.class);
        assertThatThrownBy(() -> s.lock(key(LockTarget.RESERVATION, 0)))
            .isInstanceOf(LockOrderViolationException.class);
        assertThat(new LockSession(k -> k.id() != 7)
            .lockAll(List.of(key(LockTarget.MEMBER, 7), key(LockTarget.MEMBER, 8))))
            .containsExactly(key(LockTarget.MEMBER, 7));
    }

    private LockedOperation<Integer, String> op(AtomicInteger reads, AtomicInteger changedTimes, int applies) {
        return new LockedOperation<>() {
            @Override
            public Integer read() {
                return reads.incrementAndGet();
            }

            @Override
            public Collection<LockKey> keys(Integer snapshot) {
                return List.of(key(LockTarget.RESERVATION, 1), key(LockTarget.MEMBER, 1));
            }

            @Override
            public boolean unchanged(Integer snapshot) {
                return snapshot > changedTimes.get();
            }

            @Override
            public String apply(Integer snapshot) {
                return "ok" + snapshot + "/" + applies;
            }
        };
    }

    @Test
    @DisplayName("読み取り→ロック→変化の確認→更新。ロックは共通順で、更新はトランザクション内")
    void lockedExecutorHappyPath() {
        LockedExecutor ex = new LockedExecutor(tx, k -> locked.add(k), 3);
        AtomicInteger reads = new AtomicInteger();
        assertThat(ex.execute(op(reads, new AtomicInteger(0), 1))).isEqualTo("ok1/1");
        assertThat(locked).containsExactly(key(LockTarget.MEMBER, 1), key(LockTarget.RESERVATION, 1));
        assertThat(tx.committed).isEqualTo(1);
    }

    @Test
    @DisplayName("ロックしてみて変わっていたら、ロールバックして読み取りからやり直す。上限を超えたら例外")
    void lockedExecutorRetries() {
        LockedExecutor ex = new LockedExecutor(tx, k -> locked.add(k), 3);
        AtomicInteger reads = new AtomicInteger();
        assertThat(ex.execute(op(reads, new AtomicInteger(2), 1))).isEqualTo("ok3/1");
        assertThat(reads.get()).isEqualTo(3);
        assertThat(tx.rolledBack).isEqualTo(2);

        AtomicInteger reads2 = new AtomicInteger();
        assertThatThrownBy(() -> ex.execute(op(reads2, new AtomicInteger(3), 1)))
            .isInstanceOf(ConcurrentUpdateException.class);
        assertThat(reads2.get()).isEqualTo(3);
    }

    @Test
    @DisplayName("トランザクションの中からは呼べない。試行回数は1以上")
    void lockedExecutorGuards() {
        LockedExecutor ex = new LockedExecutor(tx, k -> true, 1);
        assertThatThrownBy(() -> tx.required(() -> ex.execute(op(new AtomicInteger(), new AtomicInteger(), 1))))
            .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new LockedExecutor(tx, k -> true, 0)).isInstanceOf(IllegalArgumentException.class);
    }

    private final List<Duration> sleeps = new ArrayList<>();

    private Retrier retrier(int max) {
        return new Retrier(new RetryPolicy(max, Duration.ofMillis(100)), e -> e instanceof TransientFailureException,
            sleeps::add, tx);
    }

    @Test
    @DisplayName("一時的な障害は最大3回まで、100・200・400ミリ秒と倍にして待って再試行する（D-09005/2）")
    void retryBackoff() {
        AtomicInteger calls = new AtomicInteger();
        String result = retrier(3).runIdempotent(() -> {
            if (calls.incrementAndGet() < 4) {
                throw new TransientFailureException("net", null);
            }
            return "ok";
        });
        assertThat(result).isEqualTo("ok");
        assertThat(sleeps).containsExactly(Duration.ofMillis(100), Duration.ofMillis(200), Duration.ofMillis(400));
    }

    @Test
    @DisplayName("上限を超えたら最後の例外をそのまま投げる。再試行できない例外は1回で投げる")
    void retryGivesUp() {
        AtomicInteger calls = new AtomicInteger();
        assertThatThrownBy(() -> retrier(3).runIdempotent(() -> {
            calls.incrementAndGet();
            throw new TransientFailureException("net", null);
        })).isInstanceOf(TransientFailureException.class);
        assertThat(calls.get()).isEqualTo(4);

        AtomicInteger calls2 = new AtomicInteger();
        assertThatThrownBy(() -> retrier(3).runIdempotent(() -> {
            calls2.incrementAndGet();
            throw new IllegalArgumentException("入力エラー");
        })).isInstanceOf(IllegalArgumentException.class);
        assertThat(calls2.get()).isEqualTo(1);
    }

    @Test
    @DisplayName("トランザクションの中からは呼べない。再試行は3回を超えて指定できない")
    void retryGuards() {
        assertThatThrownBy(() -> tx.required(() -> retrier(1).runIdempotent(() -> "x")))
            .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new RetryPolicy(4, Duration.ofMillis(1))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RetryPolicy(-1, Duration.ofMillis(1)))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RetryPolicy(1, Duration.ZERO)).isInstanceOf(IllegalArgumentException.class);
        assertThat(new RetryPolicy(0, Duration.ofMillis(1)).maxRetries()).isZero();
        assertThat(new RetryPolicy(3, Duration.ofSeconds(1)).delayBeforeRetry(3)).isEqualTo(Duration.ofSeconds(4));
    }
}
