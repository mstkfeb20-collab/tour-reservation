package com.example.infrastructure.web.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = "app.security.csrf-secret=0123456789abcdef0123456789abcdef")
@AutoConfigureMockMvc
@DisplayName("ログイン画面（SC-03）")
class LoginScreenTest extends LoginWebTestSupport {

    @Test
    @DisplayName("会員登録の入力と完了画面にはキャッシュ禁止を追加しない")
    void registrationScreensKeepTheirExistingCacheHeaders() throws Exception {
        for (String path : new String[] {"/members/new", "/members/complete"}) {
            var response = mvc.perform(get(path)).andExpect(status().isOk()).andReturn().getResponse();
            assertThat(response.getHeader("Cache-Control")).isNull();
        }
    }

    @Test
    @Tag("REQ-21002")
    @Tag("S-26-002/D-15003/2")
    @DisplayName("初期表示に空のメール欄とマスクされたパスワード欄を表示する")
    void startsBlankAndMasksPassword() throws Exception {
        Visit visit = open(null);
        var response = mvc.perform(get("/login").cookie(visit.session())).andExpect(status().isOk()).andReturn();
        String body = response.getResponse().getContentAsString();

        assertThat(body).contains("name=\"email\"").contains("value=\"\"")
            .contains("type=\"password\"").contains("name=\"password\"")
            .contains("name=\"_csrf\"").contains("b.disabled=true;")
            .doesNotContain("name=\"password\" value=");
        assertThat(response.getResponse().getHeader("Cache-Control")).isEqualTo("no-store");
    }

    @Test
    @Tag("REQ-21002")
    @Tag("S-26-002/D-15003/2")
    @DisplayName("必須項目とメールアドレス形式を検査しパスワードを再表示しない")
    void validatesRequiredAndEmailFormat() throws Exception {
        Visit visit = open(null);
        String empty = mvc.perform(login(visit, "", ""))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(empty).contains("メールアドレス：入力内容を確認してください。")
            .contains("パスワード：入力内容を確認してください。");

        visit = refresh(visit);
        String invalidEmail = mvc.perform(login(visit, "not-an-email", "Passw0rd!"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(invalidEmail).contains("メールアドレス：入力内容を確認してください。")
            .doesNotContain("Passw0rd!");

        visit = refresh(visit);
        String missingPassword = mvc.perform(login(visit, "user@example.com", ""))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(missingPassword).contains("パスワード：入力内容を確認してください。");
    }

    @Test
    @Tag("REQ-21002")
    @Tag("S-26-002/D-15001/1")
    @DisplayName("会員登録完了画面からログイン画面へ遷移できる")
    void registrationCompleteLinksToLogin() throws Exception {
        String body = mvc.perform(get("/members/complete"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(body).contains("href=\"/login\"").contains("ログイン画面へ")
            .doesNotContain("returnTo");
    }

    @Test
    @Tag("REQ-21002")
    @Tag("S-26-002/D-15008/1")
    @DisplayName("CSRFトークンのないログイン送信はログイン画面へ戻して再送信しない")
    void loginWithoutCsrfShowsRecoveryMessage() throws Exception {
        Visit visit = open(null);

        var result = mvc.perform(post("/login").cookie(visit.session())
                .param("email", "user@example.com").param("password", "Passw0rd!"))
            .andExpect(status().is3xxRedirection()).andReturn();
        assertThat(result.getResponse().getHeader("Location")).isEqualTo("/login?retry=1");
        String body = mvc.perform(get("/login").param("retry", "1").cookie(visit.session()))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(body).contains("この操作は現在実行できません。画面を更新してください。")
            .contains("name=\"email\"").doesNotContain("user@example.com").doesNotContain("Passw0rd!");
    }
}
