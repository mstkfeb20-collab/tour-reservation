package com.example.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.application.outbound.OutboundPolicy;
import com.example.application.outbound.OutboundRequests;
import com.example.domain.code.OutboundRequestStatus;
import com.example.domain.code.OutboundRequestType;
import com.example.domain.outbound.InquiryOutcome;
import com.example.domain.outbound.NewOutboundRequest;
import com.example.domain.outbound.OutboundRequest;
import com.example.domain.outbound.OutboundSender;
import com.example.domain.outbound.SendResult;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class OutboundRequestsTest {

    private static final Duration INTERVAL = Duration.ofMinutes(30);
    private static final String ACTOR = "test";

    private final FakeTransactionBoundary tx = new FakeTransactionBoundary();
    private final InMemoryOutboundStore store = new InMemoryOutboundStore();
    private final MutableClock clock = new MutableClock(Instant.parse("2025-01-01T00:00:00Z"));
    private final List<Boolean> txActiveAtSend = new ArrayList<>();
    private final List<String> logs = new ArrayList<>();
    private Function<OutboundRequest, SendResult> behavior = r -> new SendResult.Succeeded("OK");
    private OutboundRequests requests;

    @BeforeEach
    void setUp() {
        store.clockNow = clock.instant();
        OutboundSender sender = new OutboundSender() {
            @Override
            public OutboundRequestType type() {
                return OutboundRequestType.MAIL;
            }

            @Override
            public SendResult send(OutboundRequest request) {
                txActiveAtSend.add(tx.isActive());
                return behavior.apply(request);
            }
        };
        requests = new OutboundRequests(store, List.of(sender), tx, clock, new OutboundPolicy(4, INTERVAL),
            logs::add);
    }

    private UUID recordMail(String key) {
        return tx.required(() -> requests.record(NewOutboundRequest.mail(key, "{\"to\":\"x\"}"), ACTOR));
    }

    private OutboundRequest row(UUID id) {
        return store.find(id).orElseThrow();
    }

    @Test
    @DisplayName("コミット後に送り、送るときはトランザクションの外（D-06001/3）")
    void sendsAfterCommitOutsideTransaction() {
        UUID id = recordMail("k1");
        assertThat(txActiveAtSend).containsExactly(false);
        assertThat(row(id).status()).isEqualTo(OutboundRequestStatus.DONE);
        assertThat(row(id).attemptCount()).isEqualTo(1);
        assertThat(row(id).completedAt()).isEqualTo(clock.instant());
    }

    @Test
    @DisplayName("ロールバックすると要求も送信もなくなる")
    void rollbackSendsNothing() {
        assertThatThrownBy(() -> tx.required(() -> {
            requests.record(NewOutboundRequest.mail("k1", "{}"), ACTOR);
            throw new IllegalStateException("業務エラー");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(txActiveAtSend).isEmpty();
        assertThat(tx.rolledBack).isEqualTo(1);
    }

    @Test
    @DisplayName("トランザクションの外では記録できない")
    void recordRequiresTransaction() {
        assertThatThrownBy(() -> requests.record(NewOutboundRequest.mail("k", "{}"), ACTOR))
            .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("トランザクションの中では送信を呼べない")
    void dispatchRejectsTransaction() {
        UUID id = recordMail("k1");
        assertThatThrownBy(() -> tx.required(() -> requests.dispatch(id, ACTOR)))
            .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> tx.required(() -> requests.dispatchDue(10, ACTOR)))
            .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("同じ要求キーでは新しく作らず、再送もしない")
    void idempotentKey() {
        UUID first = recordMail("same");
        UUID second = recordMail("same");
        assertThat(second).isEqualTo(first);
        assertThat(store.rows).hasSize(1);
        assertThat(txActiveAtSend).hasSize(1);
    }

    @Test
    @DisplayName("届かなかったら再送待ちにして、次回予定を間隔だけ先にする")
    void notDeliveredGoesToRetry() {
        behavior = r -> new SendResult.NotDelivered("NG");
        UUID id = recordMail("k1");
        assertThat(row(id).status()).isEqualTo(OutboundRequestStatus.RETRY);
        assertThat(row(id).nextAttemptAt()).isEqualTo(clock.instant().plus(INTERVAL));
        assertThat(row(id).resultCode()).isEqualTo("NG");
        assertThat(requests.dispatchDue(10, ACTOR)).isZero();
        clock.advance(INTERVAL);
        assertThat(requests.dispatchDue(10, ACTOR)).isEqualTo(1);
        assertThat(row(id).attemptCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("初回＋再送4回の5回目で届かなければ自動再送を停止する")
    void stopsAfterLimit() {
        behavior = r -> new SendResult.NotDelivered("NG");
        UUID id = recordMail("k1");
        for (int i = 0; i < 3; i++) {
            clock.advance(INTERVAL);
            requests.dispatchDue(10, ACTOR);
            assertThat(row(id).status()).isEqualTo(OutboundRequestStatus.RETRY);
        }
        clock.advance(INTERVAL);
        requests.dispatchDue(10, ACTOR);
        assertThat(row(id).attemptCount()).isEqualTo(5);
        assertThat(row(id).status()).isEqualTo(OutboundRequestStatus.STOPPED);
        clock.advance(INTERVAL);
        assertThat(requests.dispatchDue(10, ACTOR)).isZero();
    }

    @Test
    @DisplayName("結果不明は再送しない")
    void unknownIsNotResent() {
        behavior = r -> new SendResult.Unknown("TIMEOUT");
        UUID id = recordMail("k1");
        assertThat(row(id).status()).isEqualTo(OutboundRequestStatus.UNKNOWN);
        clock.advance(Duration.ofDays(1));
        assertThat(requests.dispatchDue(10, ACTOR)).isZero();
        assertThat(txActiveAtSend).hasSize(1);
    }

    @Test
    @DisplayName("送信側が例外を出したら結果不明にする")
    void senderExceptionIsUnknown() {
        behavior = r -> {
            throw new IllegalStateException("boom");
        };
        UUID id = recordMail("k1");
        assertThat(row(id).status()).isEqualTo(OutboundRequestStatus.UNKNOWN);
        assertThat(row(id).resultCode()).isEqualTo("SENDER_ERROR");
    }

    @Test
    @DisplayName("送信先がない種別は結果不明にする")
    void missingSenderIsUnknown() {
        UUID id = tx.required(() -> requests.record(NewOutboundRequest.refund("r1", 1L, "{}"), ACTOR));
        assertThat(row(id).status()).isEqualTo(OutboundRequestStatus.UNKNOWN);
    }

    @Test
    @DisplayName("コミット後の想定外の例外は記録し、業務のコミットは残す")
    void afterCommitFailureIsLogged() {
        InMemoryOutboundStore failing = new InMemoryOutboundStore() {
            @Override
            public java.util.Optional<OutboundRequest> claim(UUID id, Instant now, String actor) {
                throw new IllegalStateException("db down");
            }
        };
        OutboundRequests r = new OutboundRequests(failing, List.of(), tx, clock, new OutboundPolicy(4, INTERVAL),
            logs::add);
        tx.required(() -> r.record(NewOutboundRequest.mail("k", "{}"), ACTOR));
        assertThat(logs).hasSize(1);
        assertThat(failing.rows).hasSize(1);
        assertThat(tx.committed).isEqualTo(1);
    }

    @Test
    @DisplayName("送信中に止まった要求は結果不明にし、新しい送信中は触らない")
    void recoverInterrupted() {
        UUID old = recordMail("old");
        behavior = r -> new SendResult.Succeeded("OK");
        store.rows.put(old, withStatus(row(old), OutboundRequestStatus.SENDING));
        store.updatedAt.put(old, clock.instant());
        clock.advance(Duration.ofMinutes(10));
        UUID recent = recordMail("recent");
        store.rows.put(recent, withStatus(row(recent), OutboundRequestStatus.SENDING));
        store.updatedAt.put(recent, clock.instant());
        clock.advance(Duration.ofMinutes(10));
        assertThat(requests.recoverInterrupted(Duration.ofMinutes(15), ACTOR)).isEqualTo(1);
        assertThat(row(old).status()).isEqualTo(OutboundRequestStatus.UNKNOWN);
        assertThat(row(recent).status()).isEqualTo(OutboundRequestStatus.SENDING);
    }

    private static OutboundRequest withStatus(OutboundRequest r, OutboundRequestStatus s) {
        return new OutboundRequest(r.requestId(), r.requestKey(), r.type(), r.refundId(), r.paymentOrderNo(),
            r.payload(), s, r.attemptCount(), r.nextAttemptAt(), r.resultCode(), r.completedAt());
    }

    @Test
    @DisplayName("結果不明は、照会で成立と分かれば完了、未成立と分かれば再送待ち、不明のままなら変えない")
    void resolveUnknown() {
        behavior = r -> new SendResult.Unknown("T");
        UUID a = recordMail("a");
        UUID b = recordMail("b");
        UUID c = recordMail("c");
        assertThat(requests.resolveUnknown(a, InquiryOutcome.CONFIRMED_ACCEPTED, ACTOR)).isTrue();
        assertThat(row(a).status()).isEqualTo(OutboundRequestStatus.DONE);
        assertThat(row(a).completedAt()).isEqualTo(clock.instant());
        assertThat(requests.resolveUnknown(b, InquiryOutcome.CONFIRMED_NOT_ACCEPTED, ACTOR)).isTrue();
        assertThat(row(b).status()).isEqualTo(OutboundRequestStatus.RETRY);
        assertThat(row(b).nextAttemptAt()).isEqualTo(clock.instant());
        assertThat(requests.resolveUnknown(c, InquiryOutcome.STILL_UNKNOWN, ACTOR)).isFalse();
        assertThat(row(c).status()).isEqualTo(OutboundRequestStatus.UNKNOWN);
        assertThat(requests.resolveUnknown(a, InquiryOutcome.CONFIRMED_ACCEPTED, ACTOR)).isFalse();
    }

    @Test
    @DisplayName("同じ種別の送信先が2つあれば拒む")
    void duplicateSenderRejected() {
        OutboundSender s = new OutboundSender() {
            @Override
            public OutboundRequestType type() {
                return OutboundRequestType.MAIL;
            }

            @Override
            public SendResult send(OutboundRequest request) {
                return new SendResult.Succeeded("OK");
            }
        };
        assertThatThrownBy(() -> new OutboundRequests(store, List.of(s, s), tx, clock,
            new OutboundPolicy(4, INTERVAL), logs::add)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("要求の種別と対象が合わなければ作れない（DDL の ck_outbound_request_target と同じ）")
    void newRequestValidation() {
        assertThatThrownBy(() -> new NewOutboundRequest("k", OutboundRequestType.MAIL, 1L, null, "{}"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new NewOutboundRequest("k", OutboundRequestType.REFUND, null, null, "{}"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new NewOutboundRequest("k", OutboundRequestType.REFUND, 1L, "O", "{}"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new NewOutboundRequest("k", OutboundRequestType.FULL_CANCEL, null, null, "{}"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> NewOutboundRequest.mail("", "{}")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> NewOutboundRequest.mail("k".repeat(201), "{}"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> NewOutboundRequest.mail("k", "plain text"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThat(NewOutboundRequest.mail("k".repeat(200), "[1]").requestKey()).hasSize(200);
        assertThat(NewOutboundRequest.refund("k", 1L, "{}").type()).isEqualTo(OutboundRequestType.REFUND);
        assertThat(NewOutboundRequest.fullCancel("k", "O1", "{}").paymentOrderNo()).isEqualTo("O1");
    }
}
