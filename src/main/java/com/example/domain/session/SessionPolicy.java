package com.example.domain.session;

import com.example.domain.code.SessionEndReason;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * 共有セッションの有効条件と、最終活動時刻の更新規則（S-16-019/D-05001/2）。時刻は呼び出し側がDB時刻を渡す。
 * 有効 = 状態がACTIVE、かつ DB時刻 &lt; 最終活動時刻 + 30分、かつ DB時刻 &lt; 作成時刻 + 12時間（ちょうどは失効）。
 */
public final class SessionPolicy {

    public static final Duration IDLE_TIMEOUT = Duration.ofMinutes(30);
    public static final Duration ABSOLUTE_TIMEOUT = Duration.ofHours(12);

    private SessionPolicy() {
    }

    /** ACTIVE な行の判定。有効なら null、失効なら終了理由（両方切れていれば絶対期限）。 */
    public static SessionEndReason expiredReason(Instant lastActivityAt, Instant createdAt, Instant dbNow) {
        if (!dbNow.isBefore(createdAt.plus(ABSOLUTE_TIMEOUT))) {
            return SessionEndReason.ABSOLUTE_TIMEOUT;
        }
        if (!dbNow.isBefore(lastActivityAt.plus(IDLE_TIMEOUT))) {
            return SessionEndReason.IDLE_TIMEOUT;
        }
        return null;
    }

    /** DB時刻を1分単位で切り上げた活動時刻（ちょうど分なら同じ値）。 */
    public static Instant activityTime(Instant dbNow) {
        Instant floor = dbNow.truncatedTo(ChronoUnit.MINUTES);
        return floor.equals(dbNow) ? floor : floor.plus(1, ChronoUnit.MINUTES);
    }

    /** 保存値より新しい場合だけ更新する（保存値は後退させない）。 */
    public static boolean shouldRecordActivity(Instant stored, Instant activityTime) {
        return activityTime.isAfter(stored);
    }
}
