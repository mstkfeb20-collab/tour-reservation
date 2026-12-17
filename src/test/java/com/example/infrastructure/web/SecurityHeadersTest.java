package com.example.infrastructure.web;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * 全画面の応答に、Cookie の Secure・HttpOnly・SameSite と HSTS が効いていることを確かめる共通のテスト。
 * 画面が増えても、登録された全ての GET の経路・エラー応答・ヘルスチェックを順に確かめる。
 * 手前の TLS 終端は X-Forwarded-Proto で表す（証明書と終端は基盤の範囲）。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
        "app.security.csrf-secret=0123456789abcdef0123456789abcdef",
        "server.tomcat.remoteip.internal-proxies=127[.]0[.]0[.]1|::1|0:0:0:0:0:0:0:1"
    })
@Import(CookieProbeController.class)
class SecurityHeadersTest {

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

    @LocalServerPort int port;
    @Autowired @Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping mappings;

    private final HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();

    private HttpResponse<String> get(String path, boolean https) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        if (https) {
            request.header("X-Forwarded-Proto", "https");
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private List<String> paths() {
        List<String> paths = new ArrayList<>(List.of("/no-such-page", "/actuator/health"));
        for (RequestMappingInfo info : mappings.getHandlerMethods().keySet()) {
            if (info.getMethodsCondition().getMethods().isEmpty()
                || info.getMethodsCondition().getMethods().stream().anyMatch(m -> m.name().equals("GET"))) {
                for (String pattern : info.getPathPatternsCondition().getPatternValues()) {
                    if (!pattern.contains("{") && !pattern.contains("*") && !pattern.equals("/error")) {
                        paths.add(pattern);
                    }
                }
            }
        }
        return paths;
    }

    private static void assertCookiesHardened(HttpResponse<String> response) {
        for (String cookie : response.headers().allValues("Set-Cookie")) {
            assertThat(Set.of(cookie.split(";\\s*"))).as(cookie).contains("Secure", "HttpOnly");
            assertThat(cookie).as(cookie).contains("SameSite=Lax").doesNotContain("SameSite=None");
        }
    }

    @Test
    @Tag("S-14-001/D-11007/2")
    void 転送ヘッダーのHTTPSでは全ての応答にHSTSが付き全てのCookieが保護される() throws Exception {
        List<String> paths = paths();
        assertThat(paths).contains("/probe/cookies", "/probe/error", "/probe/session");
        for (String path : paths) {
            HttpResponse<String> response = get(path, true);
            assertThat(response.headers().firstValue("Strict-Transport-Security")).as(path)
                .contains("max-age=31536000; includeSubDomains");
            assertCookiesHardened(response);
        }
    }

    @Test
    @Tag("S-14-001/D-11007/2")
    void アプリが付ける三通りのCookieとセッションCookieが全て保護される() throws Exception {
        HttpResponse<String> response = get("/probe/cookies", true);
        assertThat(response.headers().allValues("Set-Cookie")).hasSize(3);
        assertCookiesHardened(response);
        HttpResponse<String> session = get("/probe/session", true);
        assertThat(session.headers().allValues("Set-Cookie")).anyMatch(c -> c.startsWith("JSESSIONID="));
        assertCookiesHardened(session);
    }

    @Test
    @Tag("S-14-001/D-11007/2")
    void 転送ヘッダーを信用してHTTPSの要求として扱う() throws Exception {
        assertThat(get("/probe/secure", true).body()).isEqualTo("true");
        assertThat(get("/probe/secure", false).body()).isEqualTo("false");
    }

    @Test
    @Tag("S-14-001/D-11007/2")
    void HTTPの要求にはHSTSを付けないがCookieは保護する() throws Exception {
        HttpResponse<String> response = get("/probe/cookies", false);
        assertThat(response.headers().firstValue("Strict-Transport-Security")).isEmpty();
        assertCookiesHardened(response);
    }

    @Test
    @Tag("S-14-001/D-11007/2")
    void 異常終了の応答にもHSTSが付く() throws Exception {
        HttpResponse<String> response = get("/probe/error", true);
        assertThat(response.statusCode()).isEqualTo(500);
        assertThat(response.headers().firstValue("Strict-Transport-Security")).isPresent();
    }

    @Test
    @Tag("S-32-001/D-16001/1")
    void ヘルスチェックだけを公開し詳細は出さない() throws Exception {
        HttpResponse<String> health = get("/actuator/health", true);
        assertThat(health.statusCode()).isEqualTo(200);
        assertThat(health.body()).contains("UP").doesNotContain("components");
        assertThat(get("/actuator/env", true).statusCode()).isEqualTo(404);
        assertThat(get("/actuator/beans", true).statusCode()).isEqualTo(404);
    }
}

/** テスト専用の経路。Cookie を付ける三通りの方法と、異常終了を作る。 */
@RestController
class CookieProbeController {

    @GetMapping("/probe/cookies")
    String cookies(HttpServletResponse response) {
        response.addCookie(new Cookie("plain", "1"));
        Cookie weak = new Cookie("weak", "1");
        weak.setAttribute("SameSite", "None");
        response.addCookie(weak);
        response.addHeader("Set-Cookie", "raw=1; Path=/; SameSite=None");
        return "ok";
    }

    @GetMapping("/probe/session")
    String session(HttpServletRequest request) {
        HttpSession session = request.getSession();
        return session.getId();
    }

    @GetMapping("/probe/secure")
    String secure(HttpServletRequest request) {
        return String.valueOf(request.isSecure());
    }

    @GetMapping("/probe/error")
    String error() {
        throw new IllegalStateException("boom");
    }
}
