package com.example.domain.outbound;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * 送信要求の保存（実装は infrastructure）。状態の更新は「いまの状態」を条件にし、条件に合わなければ false を返す
 * （S-11-001/D-05016/2）。トランザクション内で呼ぶ。
 */
public interface OutboundRequestStore {

    /** 要求キーが未登録なら PENDING で作る。登録済みなら作らず、既存の要求IDを返す（再実行で二重に作らない）。 */
    Registration register(NewOutboundRequest request, String actor);

    boolean hasRecentRegistrationNotice(String email, Instant since);

    /** 退会対象の会員あてメールを要求ID順にロックし、完了・抑止状態へ更新して個人情報を消す。 */
    int withdrawMemberMailRequests(long memberId, String email, Instant now, String actor);

    Optional<OutboundRequest> find(UUID requestId);

    /** 送信してよい要求（未送信、または次回予定に達した再送待ち）を送信中にして試行回数を1増やす。取れなければ空。 */
    Optional<OutboundRequest> claim(UUID requestId, Instant now, String actor);

    /** 送信してよい要求のID（作成順）。結果不明・送信中・上限到達は含めない。 */
    List<UUID> findDue(Instant now, int limit);

    boolean markDone(UUID requestId, Instant now, String resultCode, String actor);

    boolean markRetry(UUID requestId, Instant nextAttemptAt, String resultCode, String actor);

    boolean markStopped(UUID requestId, String resultCode, String actor);

    boolean markUnknown(UUID requestId, String resultCode, String actor);

    /** 結果不明の要求を、確認できた結果で完了にする。 */
    boolean resolveUnknownAsDone(UUID requestId, Instant now, String actor);

    /** 上限停止または結果不明の要求を運用対応済みにし、退会受付メールの宛先を消す。 */
    boolean markHandled(UUID requestId, Instant now, String actor);

    /** 結果不明の要求を、未成立と確認できたので再送待ち（次回予定＝now）に戻す。 */
    boolean resolveUnknownAsRetry(UUID requestId, Instant now, String actor);

    /** 更新が threshold より前の送信中（送信中に停止した恐れ）を結果不明にする。変えた件数を返す。 */
    int markInterruptedAsUnknown(Instant threshold, Instant now, String actor);

    record Registration(UUID requestId, boolean created) {
    }
}
