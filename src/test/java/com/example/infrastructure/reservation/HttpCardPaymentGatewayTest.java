package com.example.infrastructure.reservation;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.domain.reservation.CardPaymentGateway;
import com.example.infrastructure.client.HttpCardPaymentGateway;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

@Tag("S-26-006/D-15001/10")
class HttpCardPaymentGatewayTest {

    @Test
    @DisplayName("IF-31 adapter uses the configured local endpoint and secret without sending card data")
    void configuredEndpointUsesTokenAndBearerSecret() throws IOException {
        List<String> requests = new ArrayList<>();
        List<String> credentials = new ArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            requests.add(exchange.getRequestMethod() + " " + exchange.getRequestURI() + " " + body);
            credentials.add(exchange.getRequestHeaders().getFirst("Authorization"));
            String response = exchange.getRequestURI().getPath().endsWith("/charges")
                ? "{\"status\":\"FAILED\",\"errorCode\":\"DECLINED\"}"
                : exchange.getRequestURI().getPath().endsWith("/cancellations")
                    ? "{\"status\":\"CANCELLED\"}"
                    : "{\"status\":\"SUCCEEDED\",\"cardPaymentNo\":\"fake-payment\"}";
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1/";
            CardPaymentGateway gateway = new HttpCardPaymentGateway(new ObjectMapper(), base, "test-secret");
            assertThat(gateway.charge("order-1", 2500, "JPY", "temporary-token").status())
                .isEqualTo(CardPaymentGateway.Status.FAILED);
            assertThat(gateway.inquire("order-1").cardPaymentNo()).isEqualTo("fake-payment");
            assertThat(gateway.cancel("order-1", "fake-payment", 2500).status())
                .isEqualTo(CardPaymentGateway.Status.CANCELLED);
            assertThat(requests).hasSize(3);
            assertThat(requests.getFirst()).contains("\"token\":\"temporary-token\"")
                .doesNotContain("cardNumber", "securityCode");
            assertThat(credentials).hasSize(3);
            assertThat(credentials.getFirst()).startsWith("Bearer ");
        } finally {
            server.stop(0);
        }
    }

    @Test
    @Tag("S-24-001/D-07009/1")
    @DisplayName("IF-31 adapter rejects routable non-test endpoints")
    void realProviderEndpointIsNotAllowed() {
        assertThat(org.assertj.core.api.Assertions.catchThrowable(() ->
            new HttpCardPaymentGateway(new ObjectMapper(), "https://payments.example.com/v1/", "")))
            .isInstanceOf(IllegalArgumentException.class);
        assertThat(org.assertj.core.api.Assertions.catchThrowable(() ->
            new HttpCardPaymentGateway(new ObjectMapper(), "http://api.payment.invalid/v1/", "")))
            .isInstanceOf(IllegalArgumentException.class);
        assertThat(org.assertj.core.api.Assertions.catchThrowable(() ->
            new HttpCardPaymentGateway(new ObjectMapper(), "https://user@api.payment.invalid/v1/", "")))
            .isInstanceOf(IllegalArgumentException.class);
        assertThat(org.assertj.core.api.Assertions.catchThrowable(() ->
            new HttpCardPaymentGateway(new ObjectMapper(), "ftp://localhost/v1/", "")))
            .isInstanceOf(IllegalArgumentException.class);
        assertThat(new HttpCardPaymentGateway(new ObjectMapper(), "https://api.payment.invalid/v1/", ""))
            .isNotNull();
        assertThat(new HttpCardPaymentGateway(new ObjectMapper(), "https://localhost/v1/", ""))
            .isNotNull();
        assertThat(new HttpCardPaymentGateway(new ObjectMapper(), "https://api.payment.invalid/v1", ""))
            .isNotNull();
        assertThat(new HttpCardPaymentGateway(new ObjectMapper(), "http://localhost/v1/", ""))
            .isNotNull();
        assertThat(new HttpCardPaymentGateway(new ObjectMapper(), "http://[::1]/v1/", ""))
            .isNotNull();
        assertThat(org.assertj.core.api.Assertions.catchThrowable(() ->
            new HttpCardPaymentGateway(new ObjectMapper(), "file:/v1/", "")))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("IF-31 adapter treats remote and malformed responses as unknown")
    void remoteErrorsRemainUnknown() throws IOException {
        AtomicInteger callCount = new AtomicInteger();
        List<String> paths = new ArrayList<>();
        List<String> credentials = new ArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/", exchange -> {
            int call = callCount.incrementAndGet();
            paths.add(exchange.getRequestURI().toASCIIString());
            credentials.add(exchange.getRequestHeaders().getFirst("Authorization"));
            int status = call == 1 ? 503 : 200;
            String body = call == 2 ? "not-json" : "{\"status\":\"NOT_A_STATUS\"}";
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        try {
            CardPaymentGateway gateway = new HttpCardPaymentGateway(new ObjectMapper(),
                "http://127.0.0.1:" + server.getAddress().getPort() + "/v1/", null);
            assertThat(gateway.inquire("order-unknown").status()).isEqualTo(CardPaymentGateway.Status.UNKNOWN);
            assertThat(gateway.inquire("order-malformed").status()).isEqualTo(CardPaymentGateway.Status.UNKNOWN);
            assertThat(gateway.inquire("order /invalid-status").status())
                .isEqualTo(CardPaymentGateway.Status.UNKNOWN);
            assertThat(paths.getLast()).isEqualTo("/v1/orders/order%20%2Finvalid-status");
            assertThat(credentials).containsOnlyNulls();
        } finally {
            server.stop(0);
        }
    }

    @Test
    @Tag("S-24-001/D-07006/1")
    @DisplayName("IF-31接続障害や割り込みは結果不明として扱う")
    void connectionFailureAndInterruptRemainUnknown() {
        CardPaymentGateway gateway = new HttpCardPaymentGateway(new ObjectMapper(), "http://127.0.0.1:1/v1/", "");
        assertThat(gateway.inquire("order-offline").status()).isEqualTo(CardPaymentGateway.Status.UNKNOWN);

        Thread.currentThread().interrupt();
        try {
            CardPaymentGateway.Result result = gateway.inquire("order-interrupted");
            assertThat(result.status()).isEqualTo(CardPaymentGateway.Status.UNKNOWN);
            assertThat(result.errorCode()).isEqualTo("INTERRUPTED");
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    @Tag("S-24-001/D-07005/1")
    @DisplayName("IF-31結果区分は必須")
    void paymentResultRequiresStatus() {
        assertThat(org.assertj.core.api.Assertions.catchThrowable(() ->
            new CardPaymentGateway.Result(null, null, null)))
            .isInstanceOf(IllegalArgumentException.class);
    }
}
