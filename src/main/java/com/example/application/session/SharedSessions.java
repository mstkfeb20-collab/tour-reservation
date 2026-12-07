package com.example.application.session;

import com.example.application.tx.TransactionBoundary;
import com.example.domain.code.SessionEndReason;
import com.example.domain.code.SessionStatus;
import com.example.domain.session.SessionIds;
import com.example.domain.session.SessionPolicy;
import com.example.domain.session.SessionStore;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;

/**
 * アプリ2台で共有するDBセッション（S-16-019/D-05001/2）。
 * 各要求の最初に行を FOR UPDATE でロックして読み、DB時刻で有効性を判定する。2台の並行要求は同じ行のロックで直列になる。
 * 失効の判定結果は例外ではなく戻り値で返す（例外だと同じトランザクションの終了の更新が取り消されるため）。
 */
public final class SharedSessions {

    private static final Set<SessionEndReason> USER_REASONS =
        EnumSet.of(SessionEndReason.LOGOUT, SessionEndReason.WITHDRAWAL, SessionEndReason.BROWSER_CLOSED);

    private final SessionStore store;
    private final TransactionBoundary tx;

    public SharedSessions(SessionStore store, TransactionBoundary tx) {
        this.store = store;
        this.tx = tx;
    }

    /** 新しいセッションを作り、セッションIDを返す（平文は返すだけで保存しない）。 */
    public String start(Long memberId, String actor) {
        String sessionId = SessionIds.generate();
        tx.required(() -> {
            store.create(SessionIds.hash(sessionId), memberId, actor);
            return null;
        });
        return sessionId;
    }

    /** 要求を受け付けるときの確認。有効なら活動を反映する。失効なら終了にして拒否の結果を返す。 */
    public SessionCheck check(String sessionId, String actor) {
        String hash = SessionIds.hash(sessionId);
        return tx.required(() -> store.lockForRequest(hash)
            .map(row -> evaluate(row, actor))
            .orElse(SessionCheck.NotFound.INSTANCE));
    }

    /** ログアウト・退会・ブラウザ終了によるセッションの終了。終了にできたら true（すでに終了・存在しないなら false）。 */
    public boolean end(String sessionId, SessionEndReason reason, String actor) {
        if (!USER_REASONS.contains(reason)) {
            throw new IllegalArgumentException("この終了理由は利用者の操作では指定できません");
        }
        String hash = SessionIds.hash(sessionId);
        return tx.required(() -> store.lockForRequest(hash)
            .filter(row -> row.status() == SessionStatus.ACTIVE)
            .map(row -> store.end(hash, reason, actor))
            .orElse(false));
    }

    private SessionCheck evaluate(SessionStore.LockedSession row, String actor) {
        if (row.status() == SessionStatus.ENDED) {
            return SessionCheck.Rejected.ended();
        }
        SessionEndReason expired = SessionPolicy.expiredReason(row.lastActivityAt(), row.createdAt(), row.dbNow());
        if (expired != null) {
            store.end(row.sessionHash(), expired, actor);
            return SessionCheck.Rejected.expired(expired);
        }
        Instant activity = SessionPolicy.activityTime(row.dbNow());
        if (SessionPolicy.shouldRecordActivity(row.lastActivityAt(), activity)) {
            store.recordActivity(row.sessionHash(), activity, actor);
        }
        return new SessionCheck.Active(row.memberId());
    }
}
