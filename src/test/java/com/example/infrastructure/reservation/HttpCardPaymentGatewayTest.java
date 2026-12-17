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
    @DisplayName("IF-31 adapter rejects routable non-test endpoints")
    void realProviderEndpointIsNotAllowed() {
        assertThat(org.assertj.core.api.Assertions.catchThrowable(() ->
            new HttpCardPaymentGateway(new ObjectMapper(), "https://payments.example.com/v1/", "")))
            .isInstanceOf(IllegalArgumentException.class);
        assertThat(org.assertj.core.api.Assertions.catchThrowable(() ->
            new HttpCardPaymentGateway(new ObjectMapper(), "http://api.payment.invalid/v1/", "")))
            .isInstanceOf(IllegalArgumentException.class);
        assertThat(new HttpCardPaymentGateway(new ObjectMapper(), "https://api.payment.invalid/v1/", ""))
            .isNotNull();
    }

    @Test
    @DisplayName("IF-31 adapter treats remote and malformed responses as unknown")
    void remoteErrorsRemainUnknown() throws IOException {
        AtomicInteger callCount = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/", exchange -> {
            int status = callCount.incrementAndGet() == 1 ? 503 : 200;
            byte[] bytes = "not-json".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        try {
            CardPaymentGateway gateway = new HttpCardPaymentGateway(new ObjectMapper(),
                "http://127.0.0.1:" + server.getAddress().getPort() + "/v1/", "");
            assertThat(gateway.inquire("order-unknown").status()).isEqualTo(CardPaymentGateway.Status.UNKNOWN);
            assertThat(gateway.inquire("order-malformed").status()).isEqualTo(CardPaymentGateway.Status.UNKNOWN);
        } finally {
            server.stop(0);
        }
    }
}
