package com.example.infrastructure.web.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.infrastructure.web.VisitorSession;
import com.example.application.member.MemberRegistration;
import com.example.application.session.ReceptionTokens;
import com.example.domain.session.SessionIds;
import jakarta.servlet.http.Cookie;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.testcontainers.containers.PostgreSQLContainer;

@SpringBootTest(properties = "app.security.csrf-secret=0123456789abcdef0123456789abcdef")
@AutoConfigureMockMvc
@DisplayName("会員登録の画面と処理（SC-04・S-21-001・S-22-001）")
class MemberRegistrationFlowTest {

    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    static {
        POSTGRES.start();
    }

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    private static final Pattern CSRF = Pattern.compile("name=\"_csrf\" value=\"([^\"]+)\"");
    private static final Pattern RECEIPT = Pattern.compile("name=\"_receiptToken\" value=\"([^\"]+)\"");

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired MemberRegistration registration;
    @Autowired ReceptionTokens tokens;
    @Autowired VisitorSession visitors;

    private record Visit(Cookie session, String csrf, String receiptToken) {
    }

    private Visit open() throws Exception {
        return open(null);
    }

    private Visit open(Cookie session) throws Exception {
        var request = get("/members/new");
        if (session != null) {
            request.cookie(session);
        }
        MvcResult result = mvc.perform(request).andExpect(status().isOk()).andReturn();
        Cookie current = result.getResponse().getCookie(VisitorSession.COOKIE_NAME);
        return new Visit(current == null ? session : current, csrf(result), receiptToken(result));
    }

    private static String csrf(MvcResult result) throws Exception {
        Matcher m = CSRF.matcher(result.getResponse().getContentAsString());
        assertThat(m.find()).isTrue();
        return m.group(1);
    }

    private static String receiptToken(MvcResult result) throws Exception {
        Matcher m = RECEIPT.matcher(result.getResponse().getContentAsString());
        assertThat(m.find()).isTrue();
        return m.group(1);
    }

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder form(
        String path, Visit visit, String email, String postal, String passwordConfirm) {
        return post(path).cookie(visit.session()).param("_csrf", visit.csrf())
            .param("_receiptToken", visit.receiptToken())
            .param("lastName", "山田").param("firstName", "太郎")
            .param("lastNameKana", "ヤマダ").param("firstNameKana", "タロウ")
            .param("birthDate", "1980-01-31").param("gender", "MALE")
            .param("postalCode", postal).param("address", "東京都千代田区千代田1-1")
            .param("phone", "03-1234-5678").param("email", email)
            .param("password", "Passw0rd!").param("passwordConfirm", passwordConfirm)
            .param("agreeTerms", "true").param("agreePrivacy", "true");
    }

    /** 確認画面を経て登録する。確認画面の応答を返し、登録の応答は register に渡す。 */
    private MvcResult confirmAndRegister(Visit visit, String email) throws Exception {
        MvcResult confirm = mvc.perform(form("/members/new/confirm", visit, email, "1000001", "Passw0rd!"))
            .andExpect(status().isOk()).andReturn();
        return mvc.perform(post("/members").cookie(visit.session()).param("_csrf", csrf(confirm))
            .param("_receiptToken", receiptToken(confirm))).andReturn();
    }

    private int memberCount(String email) {
        return jdbc.queryForObject("SELECT count(*) FROM member WHERE email = ?", Integer.class, email);
    }

    @Test
    @Tag("REQ-21001")
    @Tag("REQ-22001")
    @Tag("S-26-001/D-15001/1")
    @Tag("S-26-001/D-15001/5")
    @Tag("S-26-001/D-15001/8")
    void 入力から確認と登録を経て完了まで進み会員とメール要求が保存される() throws Exception {
        Visit visit = open();

        MvcResult confirm = mvc.perform(form("/members/new/confirm", visit, "flow1@example.com", "１００－０００１",
            "Passw0rd!")).andExpect(status().isOk()).andReturn();
        assertThat(confirm.getResponse().getHeader("Cache-Control")).contains("no-store");
        String confirmBody = confirm.getResponse().getContentAsString();
        assertThat(confirmBody).contains("b.disabled=true;")
            .doesNotContain("Passw0rd!").doesNotContain("$2").doesNotContain("password");

        mvc.perform(post("/members").cookie(visit.session()).param("_csrf", csrf(confirm))
                .param("_receiptToken", receiptToken(confirm)))
            .andExpect(status().is3xxRedirection());
        mvc.perform(get("/members/complete").cookie(visit.session())).andExpect(status().isOk());

        assertThat(memberCount("flow1@example.com")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT postal_code FROM member WHERE email = 'flow1@example.com'",
            String.class)).isEqualTo("1000001");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbound_request WHERE request_key LIKE 'member-registered:%'"
            + " AND payload::text LIKE '%M-00001%'", Integer.class)).isGreaterThanOrEqualTo(1);
    }

    @Test
    @Tag("REQ-22001")
    @Tag("S-26-001/D-15001/9")
    void 登録済みのメールアドレスも同じ完了画面に進みお知らせを作る() throws Exception {
        Visit visit = open();
        assertThat(confirmAndRegister(visit, "dup@example.com").getResponse().getStatus()).isEqualTo(302);

        MvcResult again = confirmAndRegister(open(visit.session()), "dup@example.com");
        assertThat(again.getResponse().getStatus()).isEqualTo(302);
        assertThat(again.getResponse().getRedirectedUrl()).isEqualTo("/members/complete");
        assertThat(memberCount("dup@example.com")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbound_request "
            + "WHERE payload ->> 'template' = 'M-00002' AND payload ->> 'to' = 'dup@example.com'",
            Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM registration_draft WHERE session_hash = ?",
            Integer.class, SessionIds.hash(visit.session().getValue()))).isZero();
    }

    @Test
    @Tag("REQ-22001")
    void 別インスタンスで確認待ちを読み登録できる() throws Exception {
        Visit visit = open();
        MvcResult confirm = mvc.perform(form("/members/new/confirm", visit, "shared@example.com", "1000001",
            "Passw0rd!")).andExpect(status().isOk()).andReturn();
        String sessionHash = SessionIds.hash(visit.session().getValue());
        String passwordHash = jdbc.queryForObject(
            "SELECT password_hash FROM registration_draft WHERE session_hash = ?", String.class, sessionHash);
        assertThat(passwordHash).startsWith("$2").doesNotContain("Passw0rd!");

        MockMvc other = MockMvcBuilders.standaloneSetup(
            new MemberRegistrationController(registration, tokens, visitors, new PendingRegistrations(jdbc))).build();
        other.perform(post("/members").cookie(visit.session()).param("_csrf", csrf(confirm))
            .param("_receiptToken", receiptToken(confirm))).andExpect(status().is3xxRedirection());
        assertThat(memberCount("shared@example.com")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM registration_draft WHERE session_hash = ?",
            Integer.class, sessionHash)).isZero();
    }

    @Test
    @Tag("REQ-22001")
    void 古い確認画面と期限切れの確認待ちは登録できない() throws Exception {
        Visit visit = open();
        MvcResult old = mvc.perform(form("/members/new/confirm", visit, "old@example.com", "1000001",
            "Passw0rd!")).andExpect(status().isOk()).andReturn();
        Visit second = open(visit.session());
        MvcResult latest = mvc.perform(form("/members/new/confirm", second, "latest@example.com", "1000001",
            "Passw0rd!")).andExpect(status().isOk()).andReturn();
        MvcResult stale = mvc.perform(post("/members").cookie(visit.session()).param("_csrf", csrf(old))
            .param("_receiptToken", receiptToken(old))).andReturn();
        assertThat(stale.getResponse().getRedirectedUrl()).isEqualTo("/members/new");
        assertThat(memberCount("old@example.com")).isZero();
        assertThat(memberCount("latest@example.com")).isZero();
        jdbc.update("UPDATE registration_draft SET expires_at = clock_timestamp() - interval '1 second' "
            + "WHERE session_hash = ?", SessionIds.hash(visit.session().getValue()));
        MvcResult expired = mvc.perform(post("/members").cookie(visit.session()).param("_csrf", csrf(latest))
            .param("_receiptToken", receiptToken(latest))).andReturn();
        assertThat(expired.getResponse().getRedirectedUrl()).isEqualTo("/members/new");
        assertThat(memberCount("latest@example.com")).isZero();
    }

    @Test
    @Tag("REQ-21001")
    @Tag("S-26-001/D-15001/3")
    @Tag("S-12-001/D-09003/1")
    void 入力の誤りはエラーを出し入力値を画面にエスケープして戻す() throws Exception {
        Visit visit = open();
        String body = mvc.perform(form("/members/new/confirm", visit, "<script>@example.com", "1000001", "Other1234"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(body).contains("role=\"alert\"", "&lt;script&gt;@example.com")
            .doesNotContain("<script>@example.com");
        assertThat(body).doesNotContain("Passw0rd!");
    }

    @Test
    @Tag("REQ-21001")
    void 確認を経ない登録は会員を作らず入力へ戻す() throws Exception {
        Visit visit = open();
        mvc.perform(post("/members").cookie(visit.session()).param("_csrf", visit.csrf())
            .param("email", "skip@example.com").param("password", "Passw0rd!"))
            .andExpect(status().is3xxRedirection());
        assertThat(memberCount("skip@example.com")).isZero();
    }

    @Test
    @Tag("REQ-21001")
    void CSRFトークンがない送信は拒否する() throws Exception {
        Visit visit = open();
        mvc.perform(post("/members").cookie(visit.session()).param("_csrf", "wrong"))
            .andExpect(status().isForbidden());
        assertThat(memberCount("csrf@example.com")).isZero();
    }

    @Test
    @Tag("REQ-22001")
    @Tag("S-26-001/D-15008/2")
    void 同じアドレスの同時登録は1件だけ成功しローカル部の大小は区別する() throws Exception {
        String[] variants = {"race@example.com", " race@EXAMPLE.com", "race@Example.COM ", "Race@example.com"};
        ExecutorService pool = Executors.newFixedThreadPool(variants.length);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        for (String email : variants) {
            Visit visit = open();
            Callable<Integer> task = () -> {
                start.await();
                return confirmAndRegister(visit, email).getResponse().getStatus();
            };
            results.add(pool.submit(task));
        }
        start.countDown();
        int redirects = 0;
        for (Future<Integer> f : results) {
            if (f.get() == 302) {
                redirects++;
            }
        }
        pool.shutdown();

        assertThat(redirects).isEqualTo(4);
        assertThat(memberCount("race@example.com")).isEqualTo(1);
        assertThat(memberCount("Race@example.com")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM outbound_request "
            + "WHERE payload ->> 'template' = 'M-00002' AND payload ->> 'to' = 'race@example.com'",
            Integer.class)).isEqualTo(1);
    }
}
