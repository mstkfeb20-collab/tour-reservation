package com.example.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.application.auth.Authenticator;
import com.example.application.auth.LoginResult;
import com.example.application.session.SharedSessions;
import com.example.application.tx.TransactionBoundary;
import com.example.domain.auth.CredentialStore;
import com.example.domain.auth.PasswordHasher;
import com.example.domain.message.MessageId;
import com.example.infrastructure.config.FoundationConfig;
import com.example.infrastructure.session.JdbcSessionStore;
import com.example.infrastructure.session.JdbcReceptionTokenStore;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Import({FoundationConfig.class, JdbcReceptionTokenStore.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@DisplayName("認証（実DB・BCrypt）")
class AuthenticationDbTest extends PostgresTestBase {

    private static final String PASSWORD = "Passw0rd!";

    @Autowired Authenticator authenticator;
    @Autowired PasswordHasher hasher;
    @Autowired CredentialStore credentials;
    @Autowired SharedSessions sessions;
    @Autowired TransactionBoundary tx;

    private String registered() {
        String email = "login" + next() + "@example.com";
        members.saveAndFlush(member().email(email).passwordHash(hasher.hash(PASSWORD)).build());
        return email;
    }

    private int failedCount(String email) {
        return jdbc.queryForObject("SELECT failed_login_count FROM member WHERE email = ?", Integer.class, email);
    }

    @Test
    @Tag("REQ-22002")
    @Tag("S-26-002/D-15001/1")
    @Tag("S-14-001/D-11001/2")
    @Tag("S-14-001/D-11011/2")
    @Tag("S-14-001/D-11011/3")
    @DisplayName("正しい資格情報で認証すると有効なセッションができ、会員行にはハッシュだけが残る")
    void loginAndSession() {
        String email = registered();

        LoginResult result = authenticator.login(email, PASSWORD, null);

        assertThat(result).isInstanceOf(LoginResult.Success.class);
        String sessionId = ((LoginResult.Success) result).sessionId();
        assertThat(sessions.check(sessionId, "t")).isInstanceOf(com.example.application.session.SessionCheck.Active.class);
        String sessionHash = com.example.domain.session.SessionIds.hash(sessionId);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM app_session WHERE session_hash = ?",
            Integer.class, sessionId)).isZero();
        assertThat(jdbc.queryForObject("SELECT session_hash FROM app_session WHERE session_hash = ?",
            String.class, sessionHash)).isEqualTo(sessionHash);
        assertThat(new SharedSessions(new JdbcSessionStore(jdbc), tx).check(sessionId, "second-app"))
            .isInstanceOf(com.example.application.session.SessionCheck.Active.class);
        String stored = jdbc.queryForObject("SELECT password_hash FROM member WHERE email = ?", String.class, email);
        assertThat(stored).startsWith("$2").doesNotContain(PASSWORD);
    }

    @Test
    @Tag("REQ-22002")
    @Tag("S-26-002/D-15003/1")
    @Tag("S-14-001/D-11009/2")
    @DisplayName("5回の失敗でロックされ、失敗は実DBに残る（ロールバックされない）。満了後は解除される")
    void lockPersists() {
        String email = registered();
        for (int i = 0; i < 4; i++) {
            authenticator.login(email, "wrong-pass1", null);
        }
        assertThat(failedCount(email)).isEqualTo(4);
        authenticator.login(email, "wrong-pass1", null);

        assertThat(jdbc.queryForObject("SELECT status FROM member WHERE email = ?", String.class, email))
            .isEqualTo("LOCKED");
        assertThat(authenticator.login(email, PASSWORD, null)).isEqualTo(new LoginResult.Failure(MessageId.E_00005));
        assertThat(failedCount(email)).isEqualTo(5);

        jdbc.update("UPDATE member SET locked_until = ? WHERE email = ?",
            Timestamp.from(Instant.now().minus(Duration.ofSeconds(1))), email);

        assertThat(authenticator.login(email, PASSWORD, null)).isInstanceOf(LoginResult.Success.class);
        assertThat(failedCount(email)).isZero();
        assertThat(jdbc.queryForObject("SELECT status FROM member WHERE email = ?", String.class, email))
            .isEqualTo("ACTIVE");
    }

    @Test
    @Tag("REQ-22002")
    @Tag("S-26-002/D-15008/1")
    @DisplayName("同じ会員への同時の失敗を取りこぼさず、ちょうど失敗の回数だけ数える")
    void concurrentFailuresAreSerialized() throws Exception {
        String email = registered();
        var pool = java.util.concurrent.Executors.newFixedThreadPool(4);
        try {
            var futures = new java.util.ArrayList<java.util.concurrent.Future<LoginResult>>();
            for (int i = 0; i < 4; i++) {
                futures.add(pool.submit(() -> authenticator.login(email, "wrong-pass1", null)));
            }
            for (var f : futures) {
                assertThat(f.get(30, java.util.concurrent.TimeUnit.SECONDS))
                    .isEqualTo(new LoginResult.Failure(MessageId.E_00002));
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(failedCount(email)).isEqualTo(4);
    }

    @Test
    @Tag("REQ-22002")
    @Tag("S-26-002/D-15008/1")
    @Tag("S-14-001/D-11001/2")
    @DisplayName("ログイン前のセッションは、ログイン成功で終了し、新しいセッションIDになる")
    void sessionRegenerated() {
        String email = registered();
        String before = sessions.start(null, "anonymous");

        LoginResult.Success ok = (LoginResult.Success) authenticator.login(email, PASSWORD, before);

        assertThat(ok.sessionId()).isNotEqualTo(before);
        assertThat(sessions.check(before, "t")).isInstanceOf(com.example.application.session.SessionCheck.Rejected.class);
    }
}
