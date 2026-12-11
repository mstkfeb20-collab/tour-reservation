package com.example.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.application.auth.Authenticator;
import com.example.application.auth.LoginResult;
import com.example.application.log.OperationLogger;
import com.example.domain.auth.CredentialStore;
import com.example.domain.auth.PasswordHasher;
import com.example.domain.code.SessionEndReason;
import com.example.domain.code.SessionStatus;
import com.example.domain.message.MessageId;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@DisplayName("認証（S-14-001・S-22-002）")
class AuthenticatorTest {

    private static final Instant T0 = Instant.parse("2025-01-01T00:00:00Z");
    private static final String PASSWORD = "Passw0rd!";

    static final class Member {
        String hash = "h:" + PASSWORD;
        int failed;
        Instant lockedUntil;
    }

    static final class FakeCredentials implements CredentialStore {
        final Map<String, Member> byEmail = new HashMap<>();
        Instant now = T0;
        int lockReads;

        @Override
        public Optional<Credential> lockByEmail(String email) {
            lockReads++;
            Member m = byEmail.get(email);
            return m == null ? Optional.empty()
                : Optional.of(new Credential(1L, m.hash, m.failed, m.lockedUntil, now));
        }

        @Override
        public void recordFailure(long memberId, int failedCount, Instant lockedUntil, String actor) {
            Member m = byEmail.values().iterator().next();
            m.failed = failedCount;
            m.lockedUntil = lockedUntil;
        }

        @Override
        public void clearFailures(long memberId, String actor) {
            Member m = byEmail.values().iterator().next();
            m.failed = 0;
            m.lockedUntil = null;
        }
    }

    static final class FakeHasher implements PasswordHasher {
        int matchCalls;

        @Override
        public String hash(String raw) {
            return "h:" + raw;
        }

        @Override
        public boolean matches(String raw, String hash) {
            matchCalls++;
            return hash.equals("h:" + raw);
        }
    }

    private final FakeTransactionBoundary tx = new FakeTransactionBoundary();
    private final FakeCredentials creds = new FakeCredentials();
    private final FakeHasher hasher = new FakeHasher();
    private final java.util.List<String> auditLines = new java.util.ArrayList<>();
    private final OperationLogger operationLog = new OperationLogger(auditLines::add,
        java.time.Clock.fixed(T0, java.time.ZoneId.of("Asia/Tokyo")), () -> "correlation-1");
    private final SharedSessionsTest.FakeStore sessionStore = new SharedSessionsTest.FakeStore();
    private final com.example.application.session.SharedSessions sessions =
        new com.example.application.session.SharedSessions(sessionStore, tx);
    private final Authenticator auth = new Authenticator(creds, hasher, sessions, tx, operationLog);

    AuthenticatorTest() {
        creds.byEmail.put("user@example.com", new Member());
    }

    private LoginResult login(String password) {
        return auth.login("user@example.com", password, null);
    }

    private void resetFailures() {
        Member m = creds.byEmail.get("user@example.com");
        m.failed = 0;
        m.lockedUntil = null;
    }

    private void failTimes(int n) {
        for (int i = 0; i < n; i++) {
            login("wrong-pass1");
        }
    }

    @Test
    @Tag("REQ-22002")
    @Tag("S-26-002/D-15001/1")
    @DisplayName("正しい資格情報で認証するとセッションが確立する")
    void succeeds() {
        LoginResult result = login(PASSWORD);

        assertThat(result).isInstanceOf(LoginResult.Success.class);
        LoginResult.Success ok = (LoginResult.Success) result;
        assertThat(sessionStore.rows).hasSize(1);
        assertThat(sessionStore.rows.values().iterator().next().member).isEqualTo(1L);
        assertThat(ok.sessionId()).isNotBlank();
        assertThat(auditLines).singleElement().satisfies(line -> {
            assertThat(line).contains("action=LOGIN", "targetId=1", "afterState=AUTHENTICATED",
                "result=SUCCESS", "correlationId=correlation-1");
            assertThat(line).doesNotContain("user@example.com", PASSWORD);
        });
    }

    @Test
    @Tag("REQ-22002")
    @Tag("S-26-002/D-15001/2")
    @DisplayName("メール不明とパスワード不一致は同じエラー（E-00002）")
    void sameErrorForUnknownEmailAndWrongPassword() {
        LoginResult unknown = auth.login("nobody@example.com", PASSWORD, null);
        LoginResult wrong = login("wrong-pass1");

        assertThat(unknown).isEqualTo(new LoginResult.Failure(MessageId.E_00002));
        assertThat(wrong).isEqualTo(unknown);
    }

    @Test
    @Tag("S-14-001/D-11009/1")
    @DisplayName("メール不明でも照合の処理を行い、応答時間で会員の有無を見分けられない")
    void unknownEmailStillHashes() {
        int before = hasher.matchCalls;
        auth.login("nobody@example.com", PASSWORD, null);
        assertThat(hasher.matchCalls).isEqualTo(before + 1);
        assertThat(auth.login(null, PASSWORD, null)).isEqualTo(new LoginResult.Failure(MessageId.E_00002));
    }

    @Test
    @Tag("REQ-22002")
    @Tag("S-26-002/D-15001/4")
    @DisplayName("ドメイン部の大小文字と前後空白は無視し、ローカル部の大小文字は区別する")
    void emailNormalization() {
        assertThat(auth.login("  user@EXAMPLE.com ", PASSWORD, null)).isInstanceOf(LoginResult.Success.class);
        assertThat(auth.login("User@example.com", PASSWORD, null)).isEqualTo(new LoginResult.Failure(MessageId.E_00002));
    }

    @Test
    @Tag("REQ-22002")
    @Tag("S-26-002/D-15001/5")
    @Tag("S-26-002/D-15003/4")
    @DisplayName("前後の空白・全角・65文字以上は入力エラーにせず認証エラー。65文字以上は BCrypt の先頭72バイトが同じでも通らない")
    void passwordEquivalenceClasses() {
        for (String bad : new String[] {" " + PASSWORD, PASSWORD + " ", PASSWORD + "　", "Pass w0rd!", "Ｐａｓｓｗ０ｒｄ！", ""}) {
            resetFailures();
            assertThat(login(bad)).as(bad).isEqualTo(new LoginResult.Failure(MessageId.E_00002));
        }
        String sixtyFour = "a1".repeat(32);
        creds.byEmail.get("user@example.com").hash = "h:" + sixtyFour;
        resetFailures();
        assertThat(login(sixtyFour)).isInstanceOf(LoginResult.Success.class);
        for (int extra = 1; extra <= 8; extra++) {
            resetFailures();
            // 先頭72バイトが一致する BCrypt でも通らないよう、照合の前に弾く
            hasher.matchCalls = 0;
            assertThat(login(sixtyFour + "x".repeat(extra))).isEqualTo(new LoginResult.Failure(MessageId.E_00002));
            assertThat(hasher.matchCalls).isZero();
        }
        resetFailures();
        assertThat(login(sixtyFour.substring(0, 63) + "z")).isEqualTo(new LoginResult.Failure(MessageId.E_00002));
    }

    @Test
    @Tag("REQ-22002")
    @Tag("S-26-002/D-15003/1")
    @Tag("S-14-001/D-11009/2")
    @Tag("S-26-002/D-15003/1")
    @DisplayName("連続5回の失敗で15分ロックし、4回目まではロックしない")
    void locksAtFifthFailure() {
        failTimes(4);
        assertThat(creds.byEmail.get("user@example.com").lockedUntil).isNull();
        assertThat(login(PASSWORD)).as("4回失敗後でも正しい値は通る").isInstanceOf(LoginResult.Success.class);

        failTimes(5);
        assertThat(creds.byEmail.get("user@example.com").lockedUntil).isEqualTo(T0.plus(Duration.ofMinutes(15)));
        assertThat(login("wrong-pass1")).isEqualTo(new LoginResult.Failure(MessageId.E_00005));
    }

    @Test
    @Tag("REQ-22002")
    @Tag("S-26-002/D-15001/3")
    @DisplayName("ロック中は正しいパスワードでも拒否し、失敗回数も増えない（E-00005）")
    void lockedRejectsEvenCorrectPassword() {
        failTimes(5);
        creds.now = T0.plus(Duration.ofMinutes(15)).minusSeconds(1);
        int callsBefore = hasher.matchCalls;

        assertThat(login(PASSWORD)).isEqualTo(new LoginResult.Failure(MessageId.E_00005));
        assertThat(creds.byEmail.get("user@example.com").failed).isEqualTo(5);
        assertThat(hasher.matchCalls).isEqualTo(callsBefore);
    }

    @Test
    @Tag("REQ-22002")
    @Tag("S-26-002/D-15003/1")
    @DisplayName("ロック満了ちょうどで解除され、失敗回数が0に戻り、解除後は5回目の失敗で再ロックする")
    void unlocksAtExpiryAndRelocks() {
        failTimes(5);
        creds.now = T0.plus(Duration.ofMinutes(15));

        assertThat(login("wrong-pass1")).isEqualTo(new LoginResult.Failure(MessageId.E_00002));
        assertThat(creds.byEmail.get("user@example.com").failed).isEqualTo(1);
        assertThat(creds.byEmail.get("user@example.com").lockedUntil).isNull();

        failTimes(3);
        assertThat(creds.byEmail.get("user@example.com").lockedUntil).as("解除後4回目では未ロック").isNull();
        failTimes(1);
        assertThat(creds.byEmail.get("user@example.com").lockedUntil)
            .isEqualTo(creds.now.plus(Duration.ofMinutes(15)));
    }

    @Test
    @Tag("REQ-22002")
    @Tag("S-26-002/D-15003/1")
    @DisplayName("ロック満了後に正しいパスワードで成功すると、失敗回数は0になる")
    void successAfterExpiryClears() {
        failTimes(5);
        creds.now = T0.plus(Duration.ofMinutes(16));

        assertThat(login(PASSWORD)).isInstanceOf(LoginResult.Success.class);
        assertThat(creds.byEmail.get("user@example.com").failed).isZero();
        assertThat(creds.byEmail.get("user@example.com").lockedUntil).isNull();
    }

    @Test
    @Tag("REQ-22002")
    @Tag("S-26-002/D-15003/1")
    @Tag("S-22-002/D-04003/2")
    @DisplayName("成功すると、それまでの失敗回数は0に戻る")
    void successResetsFailureCount() {
        failTimes(3);
        login(PASSWORD);
        assertThat(creds.byEmail.get("user@example.com").failed).isZero();
    }

    @Test
    @Tag("REQ-22002")
    @Tag("S-14-001/D-11001/2")
    @Tag("S-26-002/D-15008/1")
    @DisplayName("ログイン成功でセッションIDを作り直し、ログイン前のセッションは終了する")
    void regeneratesSessionId() {
        String before = sessions.start(null, "anonymous");

        LoginResult.Success ok = (LoginResult.Success) auth.login("user@example.com", PASSWORD, before);

        assertThat(ok.sessionId()).isNotEqualTo(before);
        assertThat(sessions.check(before, "x")).isInstanceOf(com.example.application.session.SessionCheck.Rejected.class);
        assertThat(sessions.check(ok.sessionId(), "x"))
            .isEqualTo(new com.example.application.session.SessionCheck.Active(1L));
        assertThat(sessionStore.rows.get(com.example.domain.session.SessionIds.hash(before)).reason)
            .isEqualTo(SessionEndReason.LOGOUT);
        assertThat(sessionStore.rows.get(com.example.domain.session.SessionIds.hash(before)).status)
            .isEqualTo(SessionStatus.ENDED);
    }

    @Test
    @Tag("REQ-22002")
    @Tag("S-14-001/D-11009/2")
    @DisplayName("失敗の更新は戻り値で返すのでロールバックされず、会員行は毎回ロックして読む")
    void failureIsCommitted() {
        int rolledBack = tx.rolledBack;
        failTimes(2);
        assertThat(tx.rolledBack).isEqualTo(rolledBack);
        assertThat(creds.lockReads).isEqualTo(2);
    }
}
