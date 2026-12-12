package com.example.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.application.session.SessionCheck;
import com.example.application.session.SharedSessions;
import com.example.domain.code.SessionEndReason;
import com.example.domain.code.SessionStatus;
import com.example.domain.session.SessionIds;
import com.example.domain.session.SessionPolicy;
import com.example.domain.session.SessionStore;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

class SharedSessionsTest {

    private static final Instant T0 = Instant.parse("2025-01-01T00:00:00Z");

    private final FakeTransactionBoundary tx = new FakeTransactionBoundary();
    private final FakeStore store = new FakeStore();
    private final SharedSessions sessions = new SharedSessions(store, tx);

    static final class Row {
        SessionStatus status = SessionStatus.ACTIVE;
        SessionEndReason reason;
        Instant last;
        Instant created;
        Long member;
    }

    static final class FakeStore implements SessionStore {
        final Map<String, Row> rows = new HashMap<>();
        Instant now = T0;
        int activityWrites;

        @Override
        public Optional<LockedSession> lockForRequest(String hash) {
            Row r = rows.get(hash);
            return r == null ? Optional.empty()
                : Optional.of(new LockedSession(hash, r.member, r.status, r.last, r.created, now));
        }

        @Override
        public void create(String hash, Long memberId, String actor) {
            Row r = new Row();
            r.last = now;
            r.created = now;
            r.member = memberId;
            rows.put(hash, r);
        }

        @Override
        public boolean recordActivity(String hash, Instant t, String actor) {
            activityWrites++;
            rows.get(hash).last = t;
            return true;
        }

        @Override
        public boolean end(String hash, SessionEndReason reason, String actor) {
            Row r = rows.get(hash);
            if (r.status != SessionStatus.ACTIVE) {
                return false;
            }
            r.status = SessionStatus.ENDED;
            r.reason = reason;
            return true;
        }
    }

    private Row row(String id) {
        return store.rows.get(SessionIds.hash(id));
    }

    @Test
    @Tag("S-14-001/D-11011/3")
    @DisplayName("セッションIDは平文を保存せず、ハッシュ（小文字16進64文字）だけを保存する")
    void storesOnlyHash() {
        String id = sessions.start(10L, "u");
        assertThat(store.rows).containsOnlyKeys(SessionIds.hash(id));
        assertThat(SessionIds.hash(id)).matches("^[0-9a-f]{64}$");
        assertThat(id).isNotEqualTo(SessionIds.hash(id)).hasSizeGreaterThanOrEqualTo(43);
        assertThat(sessions.start(10L, "u")).isNotEqualTo(id);
        assertThatThrownBy(() -> SessionIds.hash("")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> SessionIds.hash(null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @Tag("S-14-001/D-11011/5")
    @DisplayName("共有セッションの処理ログにIDの平文・ハッシュを含めない")
    void doesNotLogSessionIdentifiers() {
        Logger logger = (Logger) LoggerFactory.getLogger("app");
        ListAppender<ILoggingEvent> captured = new ListAppender<>();
        captured.start();
        logger.addAppender(captured);
        try {
            String id = sessions.start(12L, "test");
            String hash = SessionIds.hash(id);
            sessions.check(id, "test");
            sessions.end(id, SessionEndReason.LOGOUT, "test");

            assertThat(captured.list)
                .noneMatch(event -> event.getFormattedMessage().contains(id)
                    || event.getFormattedMessage().contains(hash));
        } finally {
            logger.detachAppender(captured);
            captured.stop();
        }
    }

    @Test
    @Tag("REQ-22002")
    @Tag("S-26-002/D-15003/3")
    @Tag("S-14-001/D-11011/1")
    @Tag("S-14-001/D-11011/4")
    @DisplayName("無操作30分は、29分59秒は有効、ちょうど30分は失効")
    void idleBoundary() {
        String id = sessions.start(1L, "u");
        store.now = T0.plusSeconds(30 * 60 - 1);
        assertThat(sessions.check(id, "u")).isEqualTo(new SessionCheck.Active(1L));
        Instant last = row(id).last;
        store.now = last.plus(Duration.ofMinutes(30));
        assertThat(sessions.check(id, "u")).isEqualTo(new SessionCheck.Rejected(SessionEndReason.IDLE_TIMEOUT));
    }

    @Test
    @Tag("REQ-22002")
    @Tag("S-26-002/D-15003/3")
    @Tag("S-14-001/D-11011/4")
    @DisplayName("失効を見つけたら ENDED に更新してコミットし、そのうえで拒否する（点検から S-16-019）")
    void expiryEndsRowThenRejects() {
        String id = sessions.start(1L, "u");
        store.now = T0.plus(Duration.ofMinutes(31));
        int committedBefore = tx.committed;
        SessionCheck result = sessions.check(id, "u");
        assertThat(result).isEqualTo(new SessionCheck.Rejected(SessionEndReason.IDLE_TIMEOUT));
        assertThat(row(id).status).isEqualTo(SessionStatus.ENDED);
        assertThat(row(id).reason).isEqualTo(SessionEndReason.IDLE_TIMEOUT);
        assertThat(tx.committed).isEqualTo(committedBefore + 1);
        assertThat(tx.rolledBack).isZero();
    }

    @Test
    @DisplayName("絶対12時間は、11時間59分59秒は有効、ちょうど12時間は失効。両方切れていれば絶対期限")
    void absoluteBoundary() {
        String id = sessions.start(1L, "u");
        row(id).last = T0.plus(Duration.ofHours(11)).plus(Duration.ofMinutes(50));
        store.now = T0.plus(Duration.ofHours(12)).minusSeconds(1);
        assertThat(sessions.check(id, "u")).isEqualTo(new SessionCheck.Active(1L));
        store.now = T0.plus(Duration.ofHours(12));
        row(id).last = T0.plus(Duration.ofHours(11)).plus(Duration.ofMinutes(59));
        assertThat(sessions.check(id, "u")).isEqualTo(new SessionCheck.Rejected(SessionEndReason.ABSOLUTE_TIMEOUT));
        assertThat(SessionPolicy.expiredReason(T0, T0, T0.plus(Duration.ofHours(13))))
            .isEqualTo(SessionEndReason.ABSOLUTE_TIMEOUT);
        assertThat(SessionPolicy.expiredReason(T0, T0, T0.plus(Duration.ofMinutes(29)))).isNull();
    }

    @Test
    @DisplayName("終了済みは復活させず拒否する。存在しない ID は NotFound")
    void endedStaysEnded() {
        String id = sessions.start(1L, "u");
        assertThat(sessions.end(id, SessionEndReason.LOGOUT, "u")).isTrue();
        assertThat(sessions.end(id, SessionEndReason.LOGOUT, "u")).isFalse();
        assertThat(sessions.check(id, "u")).isEqualTo(new SessionCheck.Rejected(null));
        assertThat(row(id).status).isEqualTo(SessionStatus.ENDED);
        assertThat(sessions.check("unknown", "u")).isSameAs(SessionCheck.NotFound.INSTANCE);
        assertThat(sessions.end("unknown", SessionEndReason.LOGOUT, "u")).isFalse();
    }

    @Test
    @Tag("S-14-001/D-11011/1")
    @DisplayName("利用者の操作で指定できる終了理由はログアウト・退会・ブラウザ終了だけ")
    void userReasons() {
        String id = sessions.start(1L, "u");
        assertThatThrownBy(() -> sessions.end(id, SessionEndReason.IDLE_TIMEOUT, "u"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> sessions.end(id, SessionEndReason.ABSOLUTE_TIMEOUT, "u"))
            .isInstanceOf(IllegalArgumentException.class);
        assertThat(sessions.end(id, SessionEndReason.WITHDRAWAL, "u")).isTrue();
        assertThat(row(id).reason).isEqualTo(SessionEndReason.WITHDRAWAL);
        String id2 = sessions.start(1L, "u");
        assertThat(sessions.end(id2, SessionEndReason.BROWSER_CLOSED, "u")).isTrue();
    }

    @Test
    @DisplayName("最終活動時刻はDB時刻の分切り上げで、後退させない・同じ値なら書かない")
    void activityRecording() {
        String id = sessions.start(1L, "u");
        store.now = T0.plusSeconds(61);
        sessions.check(id, "u");
        assertThat(row(id).last).isEqualTo(T0.plusSeconds(120));
        int writes = store.activityWrites;
        store.now = T0.plusSeconds(90);
        sessions.check(id, "u");
        assertThat(store.activityWrites).isEqualTo(writes);
        assertThat(row(id).last).isEqualTo(T0.plusSeconds(120));
        assertThat(SessionPolicy.activityTime(T0.plusSeconds(60))).isEqualTo(T0.plusSeconds(60));
        assertThat(SessionPolicy.activityTime(T0.plusSeconds(60).plusNanos(1))).isEqualTo(T0.plusSeconds(120));
        assertThat(SessionPolicy.shouldRecordActivity(T0, T0)).isFalse();
        assertThat(SessionPolicy.shouldRecordActivity(T0, T0.plusSeconds(60))).isTrue();
    }
}
