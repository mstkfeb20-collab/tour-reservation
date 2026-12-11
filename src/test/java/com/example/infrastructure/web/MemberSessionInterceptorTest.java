package com.example.infrastructure.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.application.session.SharedSessions;
import com.example.application.tx.TransactionBoundary;
import com.example.domain.code.SessionEndReason;
import com.example.domain.code.SessionStatus;
import com.example.domain.security.CsrfTokens;
import com.example.domain.session.SessionIds;
import com.example.domain.session.SessionStore;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.util.HashMap;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.method.HandlerMethod;

@DisplayName("会員限定画面のセッション確認")
class MemberSessionInterceptorTest {

    private final InMemorySessionStore store = new InMemorySessionStore();
    private final SharedSessions sessions = new SharedSessions(store, new DirectTransactionBoundary());
    private final VisitorSession visitors = new VisitorSession(sessions,
        new CsrfTokens("0123456789abcdef0123456789abcdef".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    private final MemberSessionInterceptor interceptor = new MemberSessionInterceptor(visitors);

    @Test
    @Tag("S-12-001/D-02015/1")
    @DisplayName("会員セッションがないPOSTは処理前にログインへ戻し、元画面を記録する")
    void redirectsPostToLoginWithoutReplayingIt() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/reservations/42/cancel");
        request.setScheme("http");
        request.setServerName("localhost");
        request.setServerPort(80);
        request.addHeader("Referer", "http://localhost/reservations/42");
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean proceed = interceptor.preHandle(request, response, protectedHandler());

        assertThat(proceed).isFalse();
        assertThat(response.getRedirectedUrl()).isEqualTo("/login?returnTo=%2Freservations%2F42");
        assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
    }

    @Test
    @Tag("S-12-001/D-02015/1")
    @DisplayName("期限切れ会員のPOSTは旧セッションを終了し、新しいCookieでログインへ戻す")
    void expiredMemberPostEndsSessionAndRedirects() throws Exception {
        String expired = sessions.start(21L, "test");
        store.expire(SessionIds.hash(expired));
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/reservations/42/cancel");
        request.setScheme("http");
        request.setServerName("localhost");
        request.setServerPort(80);
        request.setCookies(new Cookie(VisitorSession.COOKIE_NAME, expired));
        request.addHeader("Referer", "http://localhost/reservations/42");
        MockHttpServletResponse response = new MockHttpServletResponse();

        boolean proceed = interceptor.preHandle(request, response, protectedHandler());

        assertThat(proceed).isFalse();
        assertThat(response.getRedirectedUrl()).isEqualTo("/login?returnTo=%2Freservations%2F42");
        assertThat(store.status(SessionIds.hash(expired))).isEqualTo(SessionStatus.ENDED);
        assertThat(response.getCookie(VisitorSession.COOKIE_NAME).getValue()).isNotEqualTo(expired);
    }

    @Test
    @Tag("S-12-001/D-02015/1")
    @DisplayName("ログイン後に戻る画面をRefererの外部URLへ差し替えない")
    void ignoresExternalReferer() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/reservations/42/cancel");
        request.setScheme("http");
        request.setServerName("localhost");
        request.setServerPort(80);
        request.addHeader("Referer", "https://attacker.example/steal");
        MockHttpServletResponse response = new MockHttpServletResponse();

        interceptor.preHandle(request, response, protectedHandler());

        assertThat(response.getRedirectedUrl()).isEqualTo(
            "/login?returnTo=%2Freservations%2F42%2Fcancel");
    }

    @Test
    @Tag("S-12-001/D-02015/1")
    @DisplayName("同一オリジンのASCII大小文字と省略した既定ポートを同じものとして扱う")
    void acceptsCaseInsensitiveSameOrigin() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/reservations/42/cancel");
        request.setScheme("https");
        request.setServerName("example.com");
        request.setServerPort(443);
        request.addHeader("Referer", "HTTPS://EXAMPLE.COM:443/reservations/42");
        MockHttpServletResponse response = new MockHttpServletResponse();

        interceptor.preHandle(request, response, protectedHandler());

        assertThat(response.getRedirectedUrl()).isEqualTo("/login?returnTo=%2Freservations%2F42");
    }

    @Test
    @Tag("S-12-001/D-02015/1")
    @DisplayName("同一ホストでも異なるポートの参照元は使わない")
    void ignoresDifferentPort() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/reservations/42/cancel");
        request.setScheme("https");
        request.setServerName("example.com");
        request.setServerPort(443);
        request.addHeader("Referer", "https://example.com:8443/other");
        MockHttpServletResponse response = new MockHttpServletResponse();

        interceptor.preHandle(request, response, protectedHandler());

        assertThat(response.getRedirectedUrl()).isEqualTo(
            "/login?returnTo=%2Freservations%2F42%2Fcancel");
    }

    @Test
    @Tag("S-14-001/D-11003/1")
    @DisplayName("本人以外の会員所有データは存在を漏らさず拒否する")
    void rejectsDifferentMemberOwner() {
        MemberDataAuthorization authorization = new MemberDataAuthorization();

        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
            authorization.requireOwner(new VisitorSession.Current("session", 1L), 2L))
            .isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
            .extracting(error -> ((org.springframework.web.server.ResponseStatusException) error)
                .getStatusCode().value()).isEqualTo(404);
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
            authorization.requireOwner(new VisitorSession.Current("session", null), 1L))
            .isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
            .extracting(error -> ((org.springframework.web.server.ResponseStatusException) error)
                .getStatusCode().value()).isEqualTo(401);
    }

    private static HandlerMethod protectedHandler() throws NoSuchMethodException {
        Method method = TestController.class.getMethod("update");
        return new HandlerMethod(new TestController(), method);
    }

    private static final class TestController {
        @MemberRequired
        public void update() {
        }
    }

    private static final class DirectTransactionBoundary implements TransactionBoundary {

        @Override
        public <T> T required(Supplier<T> work) {
            return work.get();
        }

        @Override
        public <T> T requiresNew(Supplier<T> work) {
            return work.get();
        }

        @Override
        public void requireTransaction() {
        }

        @Override
        public void requireNoTransaction() {
        }

        @Override
        public void afterCommit(Runnable action) {
            action.run();
        }
    }

    private static final class InMemorySessionStore implements SessionStore {

        private record Row(Long memberId, Instant createdAt, Instant lastActivityAt, SessionStatus status) {
        }

        private final Map<String, Row> rows = new HashMap<>();

        @Override
        public Optional<LockedSession> lockForRequest(String hash) {
            Row row = rows.get(hash);
            return row == null ? Optional.empty()
                : Optional.of(new LockedSession(hash, row.memberId(), row.status(), row.lastActivityAt(),
                    row.createdAt(), Instant.now()));
        }

        @Override
        public void create(String hash, Long memberId, String actor) {
            Instant now = Instant.now();
            rows.put(hash, new Row(memberId, now, now, SessionStatus.ACTIVE));
        }

        @Override
        public boolean recordActivity(String hash, Instant activityTime, String actor) {
            Row row = rows.get(hash);
            rows.put(hash, new Row(row.memberId(), row.createdAt(), activityTime, row.status()));
            return true;
        }

        @Override
        public boolean end(String hash, SessionEndReason reason, String actor) {
            Row row = rows.get(hash);
            if (row == null || row.status() != SessionStatus.ACTIVE) {
                return false;
            }
            rows.put(hash, new Row(row.memberId(), row.createdAt(), row.lastActivityAt(), SessionStatus.ENDED));
            return true;
        }

        void expire(String hash) {
            Row row = rows.get(hash);
            rows.put(hash, new Row(row.memberId(), row.createdAt(), Instant.now().minusSeconds(31 * 60),
                row.status()));
        }

        SessionStatus status(String hash) {
            return rows.get(hash).status();
        }
    }
}
