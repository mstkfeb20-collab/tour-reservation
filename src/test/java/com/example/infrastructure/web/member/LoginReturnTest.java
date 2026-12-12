package com.example.infrastructure.web.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
@DisplayName("ログイン後の要求元への遷移（SC-03）")
class LoginReturnTest extends LoginWebTestSupport {

    @Test
    @Tag("REQ-21002")
    @Tag("S-26-002/D-15001/1")
    @Tag("S-21-002/D-02001/2")
    @Tag("S-21-002/D-02001/3")
    @DisplayName("登録完了画面からログインし、要求元がなければツアー検索へ移る")
    void registrationLinkHasNoReturnToAndDefaultDestinationIsTourSearch() throws Exception {
        register("return@example.com", "Passw0rd!");
        MvcResult completion = mvc.perform(get("/members/complete")).andExpect(status().isOk()).andReturn();
        String completionBody = completion.getResponse().getContentAsString();
        assertThat(completionBody).contains("href=\"/login\"").doesNotContain("returnTo");
        Cookie visitor = completion.getResponse().getCookie(VisitorSession.COOKIE_NAME);
        MvcResult loginPage = mvc.perform(get("/login").cookie(visitor))
            .andExpect(status().isOk()).andReturn();

        var result = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/login")
                .cookie(visitor).param("_csrf", csrf(loginPage))
                .param("_receiptToken", receiptToken(loginPage))
                .param("email", "return@example.com").param("password", "Passw0rd!"))
            .andExpect(status().is3xxRedirection()).andReturn();

        assertThat(result.getResponse().getHeader("Location")).isEqualTo("/tours");
        Cookie authenticated = result.getResponse().getCookie(VisitorSession.COOKIE_NAME);
        String body = mvc.perform(get("/tours").cookie(authenticated))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(body).contains("ツアー検索").contains("ログアウト");
    }
}
