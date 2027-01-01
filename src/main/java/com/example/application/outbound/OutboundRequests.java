package com.example.application.outbound;

import com.example.application.tx.TransactionBoundary;
import com.example.domain.code.OutboundRequestType;
import com.example.domain.outbound.InquiryOutcome;
import com.example.domain.outbound.NewOutboundRequest;
import com.example.domain.outbound.OutboundRequest;
import com.example.domain.outbound.OutboundRequestStore;
import com.example.domain.outbound.OutboundSender;
import com.example.domain.outbound.SendResult;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * 外への要求の記録と送り方（S-11-001/D-06001/2・/3）。
 * 業務更新と同じトランザクションで要求を保存し（{@link #record}）、コミット後に送る（{@link #dispatch}）。
 * 送信中のロック・トランザクションは持たない。結果不明は無条件に再送せず、照会または運用確認の結果で進める。
 */
public final class OutboundRequests {

    private static final String SENDER_ERROR = "SENDER_ERROR";

    private final OutboundRequestStore store;
    private final Map<OutboundRequestType, OutboundSender> senders = new EnumMap<>(OutboundRequestType.class);
    private final TransactionBoundary tx;
    private final Clock clock;
    private final OutboundPolicy policy;
    private final Consumer<String> failureLog;

    /** @param failureLog コミット後の送信処理で想定外の例外が出たときの記録先（業務のコミットは取り消さない） */
    public OutboundRequests(OutboundRequestStore store, List<OutboundSender> senders, TransactionBoundary tx,
                            Clock clock, OutboundPolicy policy, Consumer<String> failureLog) {
        this.store = store;
        for (OutboundSender sender : senders) {
            if (this.senders.put(sender.type(), sender) != null) {
                throw new IllegalArgumentException("同じ種別の送信先が重複しています: " + sender.type());
            }
        }
        this.tx = tx;
        this.clock = clock;
        this.policy = policy;
        this.failureLog = failureLog;
    }

    /**
     * 業務更新と同じトランザクションで要求を保存し、コミット後に送る。ロールバックされれば要求も送信もなくなる。
     * 同じ要求キーなら新しく作らない（再実行で二重に作らない）。
     */
    public UUID record(NewOutboundRequest request, String actor) {
        tx.requireTransaction();
        OutboundRequestStore.Registration registration = store.register(request, actor);
        UUID id = registration.requestId();
        tx.afterCommit(() -> dispatchQuietly(id, actor));
        return id;
    }

    /** 呼び出し側でメールアドレスの同時登録を直列化してから判定する。 */
    public boolean hasRecentRegistrationNotice(String email) {
        tx.requireTransaction();
        return store.hasRecentRegistrationNotice(email, clock.instant().minus(Duration.ofHours(24)));
    }

    /** 退会と同じトランザクションで会員あてメールを抑止し、個人情報を消す。 */
    public int withdrawMemberMailRequests(long memberId, String email, String actor) {
        tx.requireTransaction();
        return store.withdrawMemberMailRequests(memberId, email, clock.instant(), actor);
    }

    /** 要求を1件送る。送信できる状態でなければ何もせず false。トランザクションの外から呼ぶ。 */
    public boolean dispatch(UUID requestId, String actor) {
        tx.requireNoTransaction();
        OutboundRequest claimed = tx.required(() -> store.claim(requestId, clock.instant(), actor)).orElse(null);
        if (claimed == null) {
            return false;
        }
        SendResult result = send(claimed);
        tx.required(() -> {
            settle(claimed, result, actor);
            return null;
        });
        return true;
    }

    /** 送信してよい要求を最大 limit 件送る（再開・再送の入口）。送った件数を返す。 */
    public int dispatchDue(int limit, String actor) {
        tx.requireNoTransaction();
        List<UUID> due = tx.required(() -> store.findDue(clock.instant(), limit));
        int sent = 0;
        for (UUID id : due) {
            if (dispatch(id, actor)) {
                sent++;
            }
        }
        return sent;
    }

    /** 送信中に停止した恐れのある要求（更新が olderThan より前の送信中）を結果不明にする。 */
    public int recoverInterrupted(Duration olderThan, String actor) {
        Instant now = clock.instant();
        return tx.required(() -> store.markInterruptedAsUnknown(now.minus(olderThan), now, actor));
    }

    /** 結果不明の要求を、照会または運用確認の結果で進める。進められたら true。 */
    public boolean resolveUnknown(UUID requestId, InquiryOutcome outcome, String actor) {
        Instant now = clock.instant();
        return switch (outcome) {
            case CONFIRMED_ACCEPTED -> tx.required(() -> store.resolveUnknownAsDone(requestId, now, actor));
            case CONFIRMED_NOT_ACCEPTED -> tx.required(() -> store.resolveUnknownAsRetry(requestId, now, actor));
            case STILL_UNKNOWN -> false;
        };
    }

    /** 上限停止・結果不明の要求を運用対応済みにする。 */
    public boolean markHandled(UUID requestId, String actor) {
        return tx.required(() -> store.markHandled(requestId, clock.instant(), actor));
    }

    private void dispatchQuietly(UUID id, String actor) {
        try {
            dispatch(id, actor);
        } catch (RuntimeException e) {
            // 業務はコミット済み。要求は未完了のまま残り、再開で送り直される
            failureLog.accept("コミット後の送信に失敗しました: " + id + " " + e.getClass().getName());
        }
    }

    private SendResult send(OutboundRequest request) {
        OutboundSender sender = senders.get(request.type());
        if (sender == null) {
            return new SendResult.Unknown(SENDER_ERROR);
        }
        try {
            return sender.send(request);
        } catch (RuntimeException e) {
            // 例外では届いたかどうか分からないので、結果不明として再送しない
            return new SendResult.Unknown(SENDER_ERROR);
        }
    }

    private void settle(OutboundRequest request, SendResult result, String actor) {
        UUID id = request.requestId();
        Instant now = clock.instant();
        switch (result) {
            case SendResult.Succeeded s -> store.markDone(id, now, s.resultCode(), actor);
            case SendResult.Unknown u -> store.markUnknown(id, u.resultCode(), actor);
            case SendResult.NotDelivered n -> {
                if (policy.mayResend(request.attemptCount())) {
                    store.markRetry(id, now.plus(policy.interval()), n.resultCode(), actor);
                } else {
                    store.markStopped(id, n.resultCode(), actor);
                }
            }
        }
    }
}
