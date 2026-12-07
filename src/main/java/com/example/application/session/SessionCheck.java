package com.example.application.session;

import com.example.domain.code.SessionEndReason;

/** セッション確認の結果。 */
public sealed interface SessionCheck {

    /** 有効。memberId はログイン前・退会後は null。 */
    record Active(Long memberId) implements SessionCheck {
    }

    /** 拒否。reason は今回の判定で終了にした理由（すでに終了していた場合は null）。 */
    record Rejected(SessionEndReason reason) implements SessionCheck {

        static Rejected ended() {
            return new Rejected(null);
        }

        static Rejected expired(SessionEndReason reason) {
            return new Rejected(reason);
        }
    }

    /** 該当するセッションがない。 */
    enum NotFound implements SessionCheck {
        INSTANCE
    }
}
