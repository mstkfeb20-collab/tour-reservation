package com.example.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.application.session.ReceptionTokens;
import com.example.application.session.SharedSessions;
import com.example.domain.session.SessionIds;
import com.example.infrastructure.config.FoundationConfig;
import com.example.infrastructure.session.JdbcReceptionTokenStore;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Import({FoundationConfig.class, JdbcReceptionTokenStore.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@DisplayName("共有DBの受付トークン")
class ReceptionTokensDbTest extends PostgresTestBase {

    @Autowired ReceptionTokens tokens;
    @Autowired SharedSessions sessions;

    @Test
    @Tag("S-12-001/D-02008/1")
    @DisplayName("受付トークンはセッションと操作に結びつき、一度だけ使用でき、平文では保存しない")
    void consumesTokenOnlyOnceForItsSessionAndAction() {
        String session = sessions.start(null, ACTOR);
        String token = tokens.issue(session, "MEMBER_REGISTER");
        String sessionHash = SessionIds.hash(session);

        assertThat(token).hasSize(43).isNotEqualTo(sessionHash);
        assertThat(jdbc.queryForObject("""
            SELECT token_hash FROM reception_token WHERE session_hash = ? AND action = 'MEMBER_REGISTER'
            """, String.class, sessionHash)).matches("^[0-9a-f]{64}$").isNotEqualTo(token);
        assertThat(tokens.consume(session, "LOGIN", token)).isFalse();
        assertThat(tokens.consume(sessions.start(null, ACTOR), "MEMBER_REGISTER", token)).isFalse();
        assertThat(tokens.consume(session, "MEMBER_REGISTER", token)).isTrue();
        assertThat(tokens.consume(session, "MEMBER_REGISTER", token)).isFalse();
    }

    @Test
    @Tag("S-26-006/D-15001/34")
    @Tag("S-26-006/D-15001/35")
    @DisplayName("提示した料金はセッションと操作の一致する未使用トークンからだけ取得する")
    void quoteIsBoundToSessionActionAndToken() {
        String session = sessions.start(null, ACTOR);
        String otherSession = sessions.start(null, ACTOR);
        var quote = com.example.domain.reservation.ReservationQuote.calculate(3, 2,
            new com.example.domain.reservation.ReservationParty(1, 0, 0), 30000, 20000,
            new java.math.BigDecimal("0.10"));
        String token = tokens.issue(session, "RESERVATION_BOOK", quote);
        assertThat(tokens.quote(session, "RESERVATION_BOOK", token)).hasValue(quote);
        assertThat(tokens.quote(otherSession, "RESERVATION_BOOK", token)).isEmpty();
        assertThat(tokens.quote(session, "RESERVATION_CARD", token)).isEmpty();
        assertThat(tokens.consume(session, "RESERVATION_BOOK", token)).isTrue();
        assertThat(tokens.quote(session, "RESERVATION_BOOK", token)).isEmpty();
    }

    @Test
    @Tag("S-12-001/D-02008/1")
    @DisplayName("形式が不正な受付トークンを受け付けない")
    void rejectsMalformedTokens() {
        String session = sessions.start(null, ACTOR);

        assertThat(tokens.consume(session, "LOGIN", null)).isFalse();
        assertThat(tokens.consume(session, "LOGIN", "short")).isFalse();
        assertThat(tokens.consume(session, " ", "x".repeat(43))).isFalse();
    }

    @Test
    @Tag("S-12-001/D-02008/1")
    @DisplayName("使用済みトークンでは先行する業務更新をロールバックし、更新失敗時はトークンを残す")
    void rollsBackBusinessChangesWhenTokenWasUsed() {
        String session = sessions.start(null, ACTOR);
        String hash = SessionIds.hash(session);
        String token = tokens.issue(session, "UPDATE");
        assertThatThrownBy(() -> tokens.execute(session, "UPDATE", token, () -> {
            throw new IllegalStateException("failure");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(tokens.execute(session, "UPDATE", token, () -> {
            jdbc.update("UPDATE app_session SET updated_by = 'first' WHERE session_hash = ?", hash);
            return "ok";
        })).hasValue("ok");
        assertThat(tokens.execute(session, "UPDATE", token, () -> {
            jdbc.update("UPDATE app_session SET updated_by = 'second' WHERE session_hash = ?", hash);
            return "duplicate";
        })).isEmpty();
        assertThat(jdbc.queryForObject("SELECT updated_by FROM app_session WHERE session_hash = ?",
            String.class, hash)).isEqualTo("first");
    }

    @Test
    @Tag("S-12-001/D-02008/1")
    @DisplayName("同じ受付トークンを同時に使っても更新要求を一度だけ受け付ける")
    void concurrentConsumptionHasOneWinner() throws Exception {
        String session = sessions.start(null, ACTOR);
        String token = tokens.issue(session, "CANCEL");
        CountDownLatch start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var first = pool.submit(() -> {
                start.await();
                return tokens.consume(session, "CANCEL", token);
            });
            var second = pool.submit(() -> {
                start.await();
                return tokens.consume(session, "CANCEL", token);
            });
            start.countDown();

            assertThat(java.util.stream.Stream.of(first.get(), second.get()).filter(Boolean::booleanValue).count())
                .isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }
}
