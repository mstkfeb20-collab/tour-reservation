package com.example.infrastructure.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

@SpringBootTest(classes = LoadBalancerTest.Application.class,
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class UntrustedProxyTest {
    @LocalServerPort int port;

    @Test
    void 直接の要求にある転送ヘッダーは無視する() throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/probe/remote"))
            .header("X-Forwarded-For", "198.51.100.10")
            .header("X-Forwarded-Proto", "https")
            .header("Forwarded", "for=198.51.100.10;proto=https")
            .build();
        HttpResponse<String> response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.body()).doesNotContain("198.51.100.10").endsWith(",false");
    }
}
