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
    @DisplayName("認証後に要求元へ戻り、遷移先を表示できる")
    void followsRequestedReturnPath() throws Exception {
        register("return@example.com", "Passw0rd!");
        MvcResult completion = mvc.perform(get("/members/complete")).andExpect(status().isOk()).andReturn();
        String completionBody = completion.getResponse().getContentAsString();
        assertThat(completionBody).contains("href=\"/login?returnTo=/members/complete\"");
        Cookie visitor = completion.getResponse().getCookie(VisitorSession.COOKIE_NAME);
        MvcResult loginPage = mvc.perform(get("/login").param("returnTo", "/members/complete").cookie(visitor))
            .andExpect(status().isOk()).andReturn();

        var result = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/login")
                .cookie(visitor).param("_csrf", csrf(loginPage)).param("returnTo", "/members/complete")
                .param("email", "return@example.com").param("password", "Passw0rd!"))
            .andExpect(status().is3xxRedirection()).andReturn();

        assertThat(result.getResponse().getHeader("Location")).isEqualTo("/members/complete");
        Cookie authenticated = result.getResponse().getCookie(VisitorSession.COOKIE_NAME);
        String body = mvc.perform(get("/members/complete").cookie(authenticated))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(body).contains("会員登録が完了しました").contains("action=\"/logout\"");
    }
}
