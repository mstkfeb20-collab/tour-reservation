package com.example.infrastructure.web.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.infrastructure.web.VisitorSession;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest(properties = "app.security.csrf-secret=0123456789abcdef0123456789abcdef")
@AutoConfigureMockMvc
@DisplayName("ログイン・ログアウト処理（S-22-002）")
class LoginFlowTest extends LoginWebTestSupport {

    private static final String PASSWORD = "Passw0rd!";

    @Test
    @Tag("REQ-22002")
    @Tag("S-26-002/D-15001/1")
    @Tag("S-26-002/D-15008/1")
    @Tag("S-21-002/D-02001/3")
    @Tag("S-14-001/D-11011/1")
    @DisplayName("認証成功で要求元へ戻りセッションIDを作り直し、共通ヘッダーからログアウトできる")
    void loginRegeneratesSessionAndLogoutEndsIt() throws Exception {
        long memberId = register("flow@example.com", PASSWORD);
        Visit visit = open("/login");
        String oldId = visit.session().getValue();

        MvcResult loggedIn = mvc.perform(login(visit, "flow@example.com", PASSWORD))
            .andExpect(status().is3xxRedirection()).andReturn();

        assertThat(loggedIn.getResponse().getHeader("Location")).isEqualTo("/login");
        Cookie authenticated = loggedIn.getResponse().getCookie(VisitorSession.COOKIE_NAME);
        assertThat(authenticated).isNotNull();
        assertThat(authenticated.getValue()).isNotEqualTo(oldId);
        assertThat(authenticated.getSecure()).isTrue();
        assertThat(authenticated.isHttpOnly()).isTrue();
        assertThat(authenticated.getAttribute("SameSite")).isEqualTo("Lax");
        assertThat(sessionStatus(oldId)).isEqualTo("ENDED");
        assertThat(sessionEndReason(oldId)).isEqualTo("LOGOUT");
        assertThat(jdbc.queryForObject("SELECT member_id FROM app_session WHERE session_hash = ?",
            Long.class, com.example.domain.session.SessionIds.hash(authenticated.getValue()))).isEqualTo(memberId);

        MvcResult page = mvc.perform(get("/login").cookie(authenticated)).andExpect(status().isOk()).andReturn();
        String pageBody = page.getResponse().getContentAsString();
        assertThat(pageBody).contains("ログインしています。").contains("action=\"/logout\"")
            .doesNotContain("name=\"password\"");

        mvc.perform(post("/logout").cookie(authenticated).param("_csrf", csrf(page))
                .param("_receiptToken", receiptToken(page)))
            .andExpect(status().is3xxRedirection())
            .andExpect(result -> assertThat(result.getResponse().getHeader("Location")).isEqualTo("/tours"))
            .andExpect(result -> assertThat(result.getResponse().getCookie(VisitorSession.COOKIE_NAME).getMaxAge())
                .isZero());
        assertThat(sessionStatus(authenticated.getValue())).isEqualTo("ENDED");
        assertThat(sessionEndReason(authenticated.getValue())).isEqualTo("LOGOUT");
    }

    @Test
    @Tag("REQ-22002")
    @Tag("S-26-002/D-15001/2")
    @DisplayName("会員不明とパスワード不一致を同じ認証エラーで知らせる")
    void reportsSameErrorForUnknownMemberAndWrongPassword() throws Exception {
        register("known@example.com", PASSWORD);
        Visit visit = open(null);

        String wrong = mvc.perform(login(visit, "known@example.com", "Wrongpass1!"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        visit = refresh(visit);
        String unknown = mvc.perform(login(visit, "missing@example.com", PASSWORD))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(wrong).contains("メールアドレスまたはパスワードが違います。")
            .doesNotContain("入力内容を確認してください。");
        assertThat(unknown).contains("メールアドレスまたはパスワードが違います。")
            .doesNotContain("入力内容を確認してください。");
    }

    @Test
    @Tag("REQ-22002")
    @Tag("S-26-002/D-15001/3")
    @Tag("S-26-002/D-15003/1")
    @DisplayName("5回失敗後は正しい資格情報も拒否しロック案内を表示する")
    void lockoutRejectsLoginAndShowsMessage() throws Exception {
        register("locked@example.com", PASSWORD);
        Visit visit = open(null);
        for (int i = 0; i < 5; i++) {
            mvc.perform(login(visit, "locked@example.com", "Wrongpass1!"))
                .andExpect(status().isOk());
            visit = refresh(visit);
        }

        String body = mvc.perform(login(visit, "locked@example.com", PASSWORD))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(body).contains("ログインが一時的にロックされています。しばらくしてから再度お試しください。")
            .doesNotContain("メールアドレス：入力内容を確認してください。");
        assertThat(jdbc.queryForObject("SELECT failed_login_count FROM member WHERE email = ?",
            Integer.class, "locked@example.com")).isEqualTo(5);
    }

    @Test
    @Tag("REQ-22002")
    @Tag("S-26-002/D-15001/4")
    @DisplayName("ドメイン部の大小文字と前後空白を正規化しローカル部の大小文字を区別する")
    void normalizesEmailAsSpecified() throws Exception {
        register("Case@example.com", PASSWORD);
        Visit valid = open(null);
        MvcResult success = mvc.perform(login(valid, " Case@EXAMPLE.COM ", PASSWORD))
            .andExpect(status().is3xxRedirection()).andReturn();
        assertThat(success.getResponse().getHeader("Location")).isEqualTo("/tours");

        Visit invalid = open(null);
        String body = mvc.perform(login(invalid, "case@example.com", PASSWORD))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(body).contains("メールアドレスまたはパスワードが違います。");
    }

    @Test
    @Tag("REQ-22002")
    @Tag("S-26-002/D-15001/5")
    @Tag("S-26-002/D-15003/4")
    @DisplayName("空白・全角文字・長いパスワードは入力エラーでなく認証エラーになる")
    void passwordEquivalenceClassesUseAuthenticationError() throws Exception {
        int index = 0;
        for (String invalid : new String[] {
            " " + PASSWORD, PASSWORD + " ", PASSWORD + "　", "Pass w0rd!", "Ｐａｓｓｗ０ｒｄ！",
            PASSWORD + "x".repeat(56)
        }) {
            String email = "password" + index++ + "@example.com";
            register(email, PASSWORD);
            Visit visit = open(null);
            String body = mvc.perform(login(visit, email, invalid))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            assertThat(body).as(invalid).contains("メールアドレスまたはパスワードが違います。")
                .doesNotContain("入力内容を確認してください。");
        }
    }

    @Test
    @Tag("REQ-22002")
    @Tag("S-26-002/D-15008/1")
    @Tag("S-12-001/D-02015/1")
    @DisplayName("ログアウト送信ではCSRFトークンを必須にする")
    void logoutWithInvalidCsrfReturnsToLoginWithRecoveryMessage() throws Exception {
        register("csrf-logout@example.com", PASSWORD);
        Visit visit = open(null);
        Cookie authenticated = mvc.perform(login(visit, "csrf-logout@example.com", PASSWORD))
            .andExpect(status().is3xxRedirection()).andReturn().getResponse().getCookie(VisitorSession.COOKIE_NAME);

        MvcResult logout = mvc.perform(post("/logout").cookie(authenticated).param("_csrf", "invalid"))
            .andExpect(status().is3xxRedirection()).andReturn();
        assertThat(logout.getResponse().getHeader("Location")).isEqualTo("/login?retry=1");
        assertThat(sessionStatus(authenticated.getValue())).isEqualTo("ACTIVE");

        String body = mvc.perform(get("/login").param("retry", "1").cookie(authenticated))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(body).contains("この操作は現在実行できません。画面を更新してください。")
            .contains("action=\"/logout\"");
    }

    @Test
    @Tag("REQ-22002")
    @Tag("S-26-002/D-15008/1")
    @Tag("S-12-001/D-02015/1")
    @DisplayName("ログイン送信時のCSRF不一致は入力を破棄してログイン画面へ戻り再送信しない")
    void loginWithInvalidCsrfShowsRecoveryMessage() throws Exception {
        register("retry@example.com", PASSWORD);
        Visit visit = open(null);

        MvcResult result = mvc.perform(post("/login").cookie(visit.session()).param("_csrf", "invalid")
                .param("email", "retry@example.com").param("password", PASSWORD))
            .andExpect(status().is3xxRedirection()).andReturn();

        assertThat(result.getResponse().getHeader("Location")).isEqualTo("/login?retry=1");
        assertThat(jdbc.queryForObject("SELECT failed_login_count FROM member WHERE email = ?",
            Integer.class, "retry@example.com")).isZero();
        String body = mvc.perform(get("/login").param("retry", "1").cookie(visit.session()))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(body).contains("この操作は現在実行できません。画面を更新してください。")
            .contains("name=\"email\"").doesNotContain("retry@example.com").doesNotContain(PASSWORD);
    }

    @Test
    @Tag("REQ-22002")
    @Tag("S-26-002/D-15008/1")
    @Tag("S-12-001/D-02015/1")
    @DisplayName("ログイン中のCSRF不一致は403画面を出さずログイン画面へ戻る")
    void loginWithInvalidCsrfWhileLoggedInShowsRecoveryMessage() throws Exception {
        register("logged-in-csrf@example.com", PASSWORD);
        Visit visit = open(null);
        MvcResult login = mvc.perform(login(visit, "logged-in-csrf@example.com", PASSWORD))
            .andExpect(status().is3xxRedirection()).andReturn();
        Cookie authenticated = login.getResponse().getCookie(VisitorSession.COOKIE_NAME);

        MvcResult result = mvc.perform(post("/login").cookie(authenticated).param("_csrf", "invalid")
                .param("email", "logged-in-csrf@example.com").param("password", PASSWORD))
            .andExpect(status().is3xxRedirection()).andReturn();

        assertThat(result.getResponse().getHeader("Location")).isEqualTo("/login?retry=1");
        assertThat(sessionStatus(authenticated.getValue())).isEqualTo("ACTIVE");
        String body = mvc.perform(get("/login").param("retry", "1").cookie(authenticated))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(body).contains("この操作は現在実行できません。画面を更新してください。")
            .contains("action=\"/logout\"").doesNotContain(PASSWORD);
    }

    @Test
    @Tag("REQ-22002")
    @Tag("S-26-002/D-15008/1")
    @Tag("S-12-001/D-02015/1")
    @Tag("S-14-001/D-11011/4")
    @DisplayName("失効したログイン前セッションで送信すると新しいログイン画面へ戻り再送信しない")
    void loginWithExpiredSessionShowsRecoveryMessageAndRefreshesSession() throws Exception {
        register("expired-retry@example.com", PASSWORD);
        Visit visit = open(null);
        String oldId = visit.session().getValue();
        expireSession(oldId);

        MvcResult result = mvc.perform(login(visit, "expired-retry@example.com", PASSWORD))
            .andExpect(status().is3xxRedirection()).andReturn();
        Cookie refreshed = result.getResponse().getCookie(VisitorSession.COOKIE_NAME);

        assertThat(result.getResponse().getHeader("Location")).isEqualTo("/login?retry=1");
        assertThat(refreshed).isNotNull();
        assertThat(refreshed.getValue()).isNotEqualTo(oldId);
        assertThat(sessionStatus(oldId)).isEqualTo("ENDED");
        assertThat(sessionEndReason(oldId)).isEqualTo("IDLE_TIMEOUT");
        assertThat(jdbc.queryForObject("SELECT failed_login_count FROM member WHERE email = ?",
            Integer.class, "expired-retry@example.com")).isZero();
        String body = mvc.perform(get("/login").param("retry", "1").cookie(refreshed))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(body).contains("この操作は現在実行できません。画面を更新してください。")
            .contains("name=\"email\"").doesNotContain("expired-retry@example.com").doesNotContain(PASSWORD);
    }

    @Test
    @Tag("REQ-22002")
    @Tag("S-26-002/D-15008/1")
    @Tag("S-12-001/D-02015/1")
    @Tag("S-14-001/D-11011/4")
    @DisplayName("失効したログアウト送信は新しい未認証セッションでログイン画面へ戻る")
    void logoutWithExpiredSessionReturnsToLoginWithRecoveryMessage() throws Exception {
        register("expired-logout@example.com", PASSWORD);
        Visit visit = open(null);
        MvcResult login = mvc.perform(this.login(visit, "expired-logout@example.com", PASSWORD))
            .andExpect(status().is3xxRedirection()).andReturn();
        Cookie authenticated = login.getResponse().getCookie(VisitorSession.COOKIE_NAME);
        String oldId = authenticated.getValue();
        MvcResult logoutPage = mvc.perform(get("/login").cookie(authenticated))
            .andExpect(status().isOk()).andReturn();
        String csrfToken = csrf(logoutPage);
        expireSession(oldId);

        MvcResult result = mvc.perform(post("/logout").cookie(authenticated).param("_csrf", csrfToken)
                .param("_receiptToken", receiptToken(logoutPage)))
            .andExpect(status().is3xxRedirection()).andReturn();

        assertThat(result.getResponse().getHeader("Location")).isEqualTo("/login?retry=1");
        assertThat(sessionStatus(oldId)).isEqualTo("ENDED");
        assertThat(sessionEndReason(oldId)).isEqualTo("IDLE_TIMEOUT");
        Cookie refreshed = result.getResponse().getCookie(VisitorSession.COOKIE_NAME);
        assertThat(refreshed).isNotNull().extracting(Cookie::getValue).isNotEqualTo(oldId);
        String body = mvc.perform(get("/login").param("retry", "1").cookie(refreshed))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(body).contains("この操作は現在実行できません。画面を更新してください。")
            .doesNotContain("action=\"/logout\"");
    }

    @Test
    @Tag("REQ-22002")
    @Tag("S-26-002/D-15001/1")
    @DisplayName("外部サイトへの戻り先をログイン後の遷移に使わない")
    void rejectsExternalReturnDestination() throws Exception {
        register("redirect@example.com", PASSWORD);
        Visit visit = open("//example.org");

        MvcResult result = mvc.perform(login(visit, "redirect@example.com", PASSWORD))
            .andExpect(status().is3xxRedirection()).andReturn();
        assertThat(result.getResponse().getHeader("Location")).isEqualTo("/tours");
    }
}
