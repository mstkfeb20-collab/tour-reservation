package com.example.infrastructure.web.member;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.domain.auth.PasswordHasher;
import com.example.domain.session.SessionIds;
import com.example.infrastructure.web.VisitorSession;
import jakarta.servlet.http.Cookie;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;

abstract class LoginWebTestSupport {

    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");
    private static final Pattern CSRF = Pattern.compile("name=\"_csrf\" value=\"([^\"]+)\"");
    private static final Pattern RECEIPT = Pattern.compile("name=\"_receiptToken\" value=\"([^\"]+)\"");

    static {
        POSTGRES.start();
    }

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordHasher hasher;

    record Visit(Cookie session, String csrf, String receiptToken, String returnTo) {
    }

    Visit open(String returnTo) throws Exception {
        var request = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/login");
        if (returnTo != null) {
            request.param("returnTo", returnTo);
        }
        MvcResult result = mvc.perform(request).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        return new Visit(result.getResponse().getCookie(VisitorSession.COOKIE_NAME), csrf(result), receiptToken(result),
            returnTo == null ? "/tours" : returnTo);
    }

    Visit refresh(Visit visit) throws Exception {
        MvcResult result = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/login")
                .cookie(visit.session()).param("returnTo", visit.returnTo()))
            .andReturn();
        return new Visit(visit.session(), csrf(result), receiptToken(result), visit.returnTo());
    }

    MockHttpServletRequestBuilder login(Visit visit, String email, String password) {
        return org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/login")
            .cookie(visit.session()).param("_csrf", visit.csrf())
            .param("_receiptToken", visit.receiptToken())
            .param("returnTo", visit.returnTo())
            .param("email", email).param("password", password);
    }

    String csrf(MvcResult result) throws Exception {
        Matcher matcher = CSRF.matcher(result.getResponse().getContentAsString());
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }

    String receiptToken(MvcResult result) throws Exception {
        Matcher matcher = RECEIPT.matcher(result.getResponse().getContentAsString());
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }

    long register(String email, String password) {
        return jdbc.queryForObject("""
            INSERT INTO member (last_name, first_name, last_name_kana, first_name_kana, birth_date, gender,
                postal_code, address, phone, email, password_hash, created_by, updated_by)
            VALUES ('山田', '太郎', 'ヤマダ', 'タロウ', '1980-01-31', 'MALE', '1000001',
                '東京都千代田区', '0312345678', ?, ?, 'login-test', 'login-test')
            RETURNING member_id
            """, Long.class, email, hasher.hash(password));
    }

    String sessionStatus(String id) {
        return jdbc.queryForObject("SELECT status FROM app_session WHERE session_hash = ?",
            String.class, SessionIds.hash(id));
    }

    String sessionEndReason(String id) {
        return jdbc.queryForObject("SELECT end_reason FROM app_session WHERE session_hash = ?",
            String.class, SessionIds.hash(id));
    }

    void expireSession(String id) {
        jdbc.update("UPDATE app_session SET last_activity_at = clock_timestamp() - INTERVAL '31 minutes' "
            + "WHERE session_hash = ?", SessionIds.hash(id));
    }
}
