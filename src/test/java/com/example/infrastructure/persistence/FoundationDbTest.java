package com.example.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.application.session.SessionCheck;
import com.example.application.session.SharedSessions;
import com.example.application.tx.TransactionBoundary;
import com.example.domain.code.ArrangementStatus;
import com.example.domain.code.Coded;
import com.example.domain.code.DepartureStatus;
import com.example.domain.code.OutboundRequestStatus;
import com.example.domain.code.OutboundRequestType;
import com.example.domain.code.PaymentStatus;
import com.example.domain.code.ReservationStatus;
import com.example.domain.code.SessionEndReason;
import com.example.domain.code.SessionStatus;
import com.example.domain.lock.LockKey;
import com.example.domain.lock.LockSession;
import com.example.domain.lock.LockTarget;
import com.example.domain.outbound.NewOutboundRequest;
import com.example.domain.outbound.OutboundRequestStore;
import com.example.domain.session.SessionStore;
import com.example.infrastructure.config.FoundationConfig;
import com.example.infrastructure.outbound.JdbcOutboundRequestStore;
import com.example.infrastructure.session.JdbcReceptionTokenStore;
import com.example.infrastructure.tx.JdbcRowLocker;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Import({FoundationConfig.class, JdbcReceptionTokenStore.class})
class FoundationDbTest extends PostgresTestBase {

    @Autowired TransactionBoundary tx;
    @Autowired SharedSessions sessions;
    @Autowired SessionStore sessionStore;
    @Autowired OutboundRequestStore outboundStore;

    private static Set<String> codes(Class<? extends Enum<?>> type) {
        return Arrays.stream(type.getEnumConstants()).map(e -> (Coded) e).filter(Coded::persisted)
            .map(Coded::code).collect(Collectors.toSet());
    }

    private Set<String> checkValues(String constraint) {
        String def = jdbc.queryForObject("SELECT pg_get_constraintdef(oid) FROM pg_constraint WHERE conname = ?",
            String.class, constraint);
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("'([A-Z_]+)'").matcher(def);
        Set<String> values = new java.util.HashSet<>();
        while (m.find()) {
            values.add(m.group(1));
        }
        return values;
    }

    @Test
    @DisplayName("コード定義の列挙型は DDL の CHECK 制約の値と一致する（S-15-001）")
    void enumsMatchDdl() {
        assertThat(codes(OutboundRequestStatus.class)).isEqualTo(checkValues("ck_outbound_request_status"));
        assertThat(codes(OutboundRequestType.class)).isEqualTo(checkValues("ck_outbound_request_type"));
        assertThat(codes(SessionStatus.class)).isEqualTo(checkValues("ck_app_session_status"));
        assertThat(codes(SessionEndReason.class)).isEqualTo(checkValues("ck_app_session_end_reason"));
        assertThat(codes(com.example.domain.code.MemberStatus.class)).isEqualTo(checkValues("ck_member_status"));
        assertThat(codes(com.example.domain.code.Gender.class)).isEqualTo(checkValues("ck_member_gender"));
    }

    @Test
    @DisplayName("全テーブルが監査項目4列を持つ（D-05010/1）")
    void auditColumns() {
        List<String> missing = jdbc.queryForList(
            "SELECT t.table_name FROM information_schema.tables t WHERE t.table_schema = 'public' "
                + "AND t.table_type = 'BASE TABLE' AND t.table_name <> 'flyway_schema_history' "
                + "AND (SELECT count(*) FROM information_schema.columns c WHERE c.table_schema = 'public' "
                + "AND c.table_name = t.table_name "
                + "AND c.column_name IN ('created_at', 'updated_at', 'created_by', 'updated_by')) < 4",
            String.class);
        assertThat(missing).isEmpty();
    }

    @Test
    @DisplayName("接続は READ COMMITTED・UTF8・日本時間（D-06009・D-14011）")
    void connectionSettings() {
        assertThat(jdbc.queryForObject("SHOW transaction_isolation", String.class)).isEqualTo("read committed");
        assertThat(jdbc.queryForObject("SHOW server_encoding", String.class)).isEqualTo("UTF8");
        assertThat(jdbc.queryForObject("SHOW TimeZone", String.class)).isEqualTo("Asia/Tokyo");
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("トランザクション境界は READ COMMITTED で、ロールバックしたら afterCommit は動かない")
    void boundaryBehaviour() {
        String level = tx.required(() -> jdbc.queryForObject("SHOW transaction_isolation", String.class));
        assertThat(level).isEqualTo("read committed");
        boolean[] ran = {false};
        assertThatThrownBy(() -> tx.required(() -> {
            tx.afterCommit(() -> ran[0] = true);
            throw new IllegalStateException("rollback");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(ran[0]).isFalse();
        tx.required(() -> {
            tx.afterCommit(() -> ran[0] = true);
            return null;
        });
        assertThat(ran[0]).isTrue();
        assertThatThrownBy(() -> tx.afterCommit(() -> { })).isInstanceOf(IllegalStateException.class);
        tx.required(() -> {
            assertThatThrownBy(() -> tx.requireNoTransaction()).isInstanceOf(IllegalStateException.class);
            return null;
        });
        tx.requireNoTransaction();
    }

    @Test
    @DisplayName("行ロックは存在する行に取れ、ない行は false。共通順どおりに取れる")
    void rowLocker() {
        long member = savedMember();
        long departure = savedDeparture();
        long reservation = savedReservation(member);
        String orderNo = paymentOrders.saveAndFlush(paymentOrder().build()).getPaymentOrderNo();
        JdbcRowLocker locker = new JdbcRowLocker(jdbc);
        LockSession session = new LockSession(locker);
        assertThat(session.lockAll(List.of(new LockKey(LockTarget.RESERVATION, reservation),
            new LockKey(LockTarget.MEMBER, member), new LockKey(LockTarget.DEPARTURE, departure),
            new LockKey(LockTarget.PAYMENT_ORDER, orderNo)))).isEmpty();
        assertThat(locker.lock(new LockKey(LockTarget.PAYMENT_ORDER, "not-found"))).isFalse();
        assertThat(locker.lock(new LockKey(LockTarget.PAYMENT, -1))).isFalse();
        for (LockTarget t : LockTarget.values()) {
            assertThat(locker.lock(new LockKey(t, -1))).isFalse();
        }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @Tag("S-26-004/D-15008/2")
    @DisplayName("退会と予約が同じ会員・予約を逆の順で触ろうとしても、共通順でロックするのでデッドロックしない")
    void withdrawalAndReservationDoNotDeadlock() throws Exception {
        long[] ids = tx.required(() -> {
            long m = savedMember();
            return new long[] {m, savedReservation(m)};
        });
        JdbcRowLocker locker = new JdbcRowLocker(jdbc);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<LockKey> a = List.of(new LockKey(LockTarget.RESERVATION, ids[1]), new LockKey(LockTarget.MEMBER, ids[0]));
            List<LockKey> b = List.of(new LockKey(LockTarget.MEMBER, ids[0]), new LockKey(LockTarget.RESERVATION, ids[1]));
            Future<?> f1 = pool.submit(() -> lockWhenStarted(start, locker, a));
            Future<?> f2 = pool.submit(() -> lockWhenStarted(start, locker, b));
            start.countDown();
            f1.get(20, TimeUnit.SECONDS);
            f2.get(20, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
            tx.required(() -> {
                jdbc.update("DELETE FROM reservation WHERE reservation_id = ?", ids[1]);
                jdbc.update("DELETE FROM member WHERE member_id = ?", ids[0]);
                return null;
            });
        }
    }

    private void lockWhenStarted(CountDownLatch start, JdbcRowLocker locker, List<LockKey> keys) {
        try {
            start.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        for (int i = 0; i < 20; i++) {
            tx.required(() -> {
                new LockSession(locker).lockAll(keys);
                return null;
            });
        }
    }

    @Test
    @Tag("REQ-22004")
    @Tag("S-26-004/D-15001/7")
    @DisplayName("送信要求: 同じキーは作り直さず、状態は条件付きで遷移し、競合した側は更新されない")
    void outboundTransitions() {
        JdbcOutboundRequestStore store = new JdbcOutboundRequestStore(jdbc);
        Instant now = Instant.now();
        var reg = store.register(NewOutboundRequest.mail("k-" + next(), "{\"a\":1}"), ACTOR);
        assertThat(reg.created()).isTrue();
        assertThat(store.register(NewOutboundRequest.mail(store.find(reg.requestId()).orElseThrow().requestKey(), "{}"),
            ACTOR)).isEqualTo(new OutboundRequestStore.Registration(reg.requestId(), false));
        assertThat(store.markDone(reg.requestId(), now, "OK", ACTOR)).isFalse();
        var claimed = store.claim(reg.requestId(), now, ACTOR).orElseThrow();
        assertThat(claimed.status()).isEqualTo(OutboundRequestStatus.SENDING);
        assertThat(claimed.attemptCount()).isEqualTo(1);
        assertThat(store.claim(reg.requestId(), now, ACTOR)).isEmpty();
        assertThat(store.markRetry(reg.requestId(), now.plusSeconds(1800), "NG", ACTOR)).isTrue();
        assertThat(store.findDue(now, 10)).doesNotContain(reg.requestId());
        assertThat(store.findDue(now.plusSeconds(1801), 10)).contains(reg.requestId());
        assertThat(store.claim(reg.requestId(), now, ACTOR)).isEmpty();
        store.claim(reg.requestId(), now.plusSeconds(1801), ACTOR).orElseThrow();
        assertThat(store.markUnknown(reg.requestId(), "T", ACTOR)).isTrue();
        assertThat(store.findDue(now.plusSeconds(99999), 10)).doesNotContain(reg.requestId());
        assertThat(store.resolveUnknownAsDone(reg.requestId(), now, ACTOR)).isTrue();
        var done = store.find(reg.requestId()).orElseThrow();
        assertThat(done.status()).isEqualTo(OutboundRequestStatus.DONE);
        assertThat(done.completedAt()).isNotNull();
        assertThat(done.payload()).contains("\"a\"");

        var r2 = store.register(NewOutboundRequest.mail("k-" + next(), "{}"), ACTOR);
        store.claim(r2.requestId(), now, ACTOR).orElseThrow();
        assertThat(store.markStopped(r2.requestId(), "NG", ACTOR)).isTrue();
        assertThat(store.find(r2.requestId()).orElseThrow().status()).isEqualTo(OutboundRequestStatus.STOPPED);

        var r3 = store.register(NewOutboundRequest.mail("k-" + next(), "{}"), ACTOR);
        store.claim(r3.requestId(), now, ACTOR).orElseThrow();
        assertThat(store.markInterruptedAsUnknown(now.minusSeconds(60), now, ACTOR)).isZero();
        assertThat(store.markInterruptedAsUnknown(Instant.now().plusSeconds(60), now, ACTOR)).isGreaterThanOrEqualTo(1);
        assertThat(store.resolveUnknownAsRetry(r3.requestId(), now, ACTOR)).isTrue();
        assertThat(store.find(r3.requestId()).orElseThrow().status()).isEqualTo(OutboundRequestStatus.RETRY);

        var withdrawalMail = store.register(NewOutboundRequest.mail("withdraw-mail:" + next(),
            "{\"template\":\"M-00012\",\"to\":\"withdrawn@example.com\"}"), ACTOR);
        store.claim(withdrawalMail.requestId(), now, ACTOR).orElseThrow();
        assertThat(store.markDone(withdrawalMail.requestId(), now, "MAIL_ACCEPTED", ACTOR)).isTrue();
        assertThat(store.find(withdrawalMail.requestId()).orElseThrow().payload())
            .doesNotContain("withdrawn@example.com");

        var stoppedWithdrawalMail = store.register(NewOutboundRequest.mail("withdraw-stopped:" + next(),
            "{\"template\":\"M-00012\",\"to\":\"stopped@example.com\"}"), ACTOR);
        store.claim(stoppedWithdrawalMail.requestId(), now, ACTOR).orElseThrow();
        assertThat(store.markStopped(stoppedWithdrawalMail.requestId(), "NG", ACTOR)).isTrue();
        assertThat(store.markHandled(stoppedWithdrawalMail.requestId(), now, ACTOR)).isTrue();
        assertThat(store.find(stoppedWithdrawalMail.requestId()).orElseThrow().payload())
            .doesNotContain("stopped@example.com");
        assertThat(jdbc.queryForObject("SELECT handled_at IS NOT NULL FROM outbound_request WHERE request_id = ?",
            Boolean.class, stoppedWithdrawalMail.requestId())).isTrue();
    }

    @Test
    @DisplayName("共有セッション: 作成・活動の反映・終了・失効の更新（DB時刻）")
    void sessionLifecycle() {
        String id = sessions.start(null, ACTOR);
        assertThat(sessions.check(id, ACTOR)).isEqualTo(new SessionCheck.Active(null));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM app_session WHERE session_hash = ?", Integer.class,
            id)).isZero();
        assertThat(sessions.end(id, SessionEndReason.LOGOUT, ACTOR)).isTrue();
        assertThat(sessions.check(id, ACTOR)).isEqualTo(new SessionCheck.Rejected(null));

        String id2 = sessions.start(null, ACTOR);
        jdbc.update("UPDATE app_session SET last_activity_at = clock_timestamp() - interval '31 minutes'");
        assertThat(sessions.check(id2, ACTOR)).isEqualTo(new SessionCheck.Rejected(SessionEndReason.IDLE_TIMEOUT));
        assertThat(jdbc.queryForObject("SELECT status FROM app_session WHERE end_reason = 'IDLE_TIMEOUT'",
            String.class)).isEqualTo("ENDED");

        String id3 = sessions.start(null, ACTOR);
        jdbc.update("UPDATE app_session SET created_at = clock_timestamp() - interval '12 hours' "
            + "WHERE status = 'ACTIVE'");
        assertThat(sessions.check(id3, ACTOR)).isEqualTo(new SessionCheck.Rejected(SessionEndReason.ABSOLUTE_TIMEOUT));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @Tag("S-26-002/D-15008")
    @DisplayName("同じセッションへの同時の要求は FOR UPDATE で直列になり、先の更新が確定してから後が読む")
    void sessionRequestsAreSerialized() throws Exception {
        String id = sessions.start(null, ACTOR);
        String hash = com.example.domain.session.SessionIds.hash(id);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch firstHolds = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try {
            Future<?> first = pool.submit(() -> tx.required(() -> {
                sessionStore.lockForRequest(hash).orElseThrow();
                firstHolds.countDown();
                try {
                    release.await(20, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                sessionStore.end(hash, SessionEndReason.LOGOUT, ACTOR);
                return null;
            }));
            assertThat(firstHolds.await(20, TimeUnit.SECONDS)).isTrue();
            Future<SessionCheck> second = pool.submit(() -> sessions.check(id, ACTOR));
            Thread.sleep(500);
            assertThat(second.isDone()).isFalse();
            release.countDown();
            first.get(20, TimeUnit.SECONDS);
            assertThat(second.get(20, TimeUnit.SECONDS)).isEqualTo(new SessionCheck.Rejected(null));
        } finally {
            pool.shutdownNow();
            tx.required(() -> jdbc.update("DELETE FROM app_session WHERE session_hash = ?", hash));
        }
    }

    @Test
    @DisplayName("測定: 共通部品を使った1トランザクションは 1 秒以内に終わる（D-06010/1）")
    void transactionIsFast() {
        long start = System.nanoTime();
        UUID id = outboundStoreRegister();
        long millis = (System.nanoTime() - start) / 1_000_000;
        System.out.println("transaction-measure: register+find " + millis + " ms");
        assertThat(id).isNotNull();
        assertThat(millis).isLessThan(1000);
        assertThat(List.of(ReservationStatus.values(), PaymentStatus.values(), DepartureStatus.values(),
            ArrangementStatus.values())).isNotEmpty();
    }

    private UUID outboundStoreRegister() {
        var reg = outboundStore.register(NewOutboundRequest.mail("m-" + next(), "{}"), ACTOR);
        outboundStore.find(reg.requestId()).orElseThrow();
        return reg.requestId();
    }
}
