package com.example.infrastructure.client;

import com.example.domain.reservation.CardPaymentGateway;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

/** HTTP adapter for the configured IF-31 endpoint. */
public final class HttpCardPaymentGateway implements CardPaymentGateway {

    private final HttpClient client;
    private final ObjectMapper objectMapper;
    private final URI endpoint;
    private final String credential;

    public HttpCardPaymentGateway(ObjectMapper objectMapper, String endpoint, String credential) {
        this.objectMapper = objectMapper;
        this.endpoint = allowedEndpoint(endpoint);
        this.credential = credential;
        this.client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    }

    @Override
    public Result charge(String paymentOrderNo, int amount, String currency, String token) {
        return post("charges", Map.of("paymentOrderNo", paymentOrderNo, "amount", amount,
            "currency", currency, "token", token));
    }

    @Override
    public Result inquire(String paymentOrderNo) {
        HttpRequest.Builder request = HttpRequest.newBuilder(endpoint.resolve(
            "orders/" + safePath(paymentOrderNo))).timeout(Duration.ofSeconds(10)).GET();
        return send(authorize(request).build());
    }

    @Override
    public Result cancel(String paymentOrderNo, String cardPaymentNo, int amount) {
        return post("cancellations", Map.of("paymentOrderNo", paymentOrderNo,
            "cardPaymentNo", cardPaymentNo, "amount", amount));
    }

    private Result post(String path, Map<String, ?> body) {
        try {
            String json = objectMapper.writeValueAsString(body);
            HttpRequest request = authorize(HttpRequest.newBuilder(endpoint.resolve(path))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json))).build();
            return send(request);
        } catch (IOException e) {
            return new Result(Status.UNKNOWN, null, "TRANSPORT_ERROR");
        }
    }

    private HttpRequest.Builder authorize(HttpRequest.Builder request) {
        if (credential != null && !credential.isBlank()) {
            request.header("Authorization", "Bearer " + credential);
        }
        return request;
    }

    private Result send(HttpRequest request) {
        try {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() / 100 != 2) {
                return new Result(Status.UNKNOWN, null, "REMOTE_ERROR");
            }
            GatewayResponse result = objectMapper.readValue(response.body(), GatewayResponse.class);
            return new Result(Status.valueOf(result.status()), result.cardPaymentNo(), result.errorCode());
        } catch (IOException e) {
            return new Result(Status.UNKNOWN, null, "TRANSPORT_ERROR");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Result(Status.UNKNOWN, null, "INTERRUPTED");
        } catch (RuntimeException e) {
            return new Result(Status.UNKNOWN, null, "INVALID_RESPONSE");
        }
    }

    private static String safePath(String value) {
        return java.net.URLEncoder.encode(value, java.nio.charset.StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static URI allowedEndpoint(String value) {
        URI uri = URI.create(value.endsWith("/") ? value : value + "/");
        String host = uri.getHost();
        String normalizedHost = host == null ? null : host.replace("[", "").replace("]", "");
        boolean localTest = normalizedHost != null && (normalizedHost.equals("localhost")
            || normalizedHost.equals("127.0.0.1") || normalizedHost.equals("::1"));
        boolean reservedDummy = normalizedHost != null && normalizedHost.endsWith(".invalid");
        if ((!localTest && !reservedDummy) || (localTest
            ? !("http".equals(uri.getScheme()) || "https".equals(uri.getScheme()))
            : !"https".equals(uri.getScheme())) || uri.getUserInfo() != null) {
            throw new IllegalArgumentException("決済接続先は .invalid または localhost に限ります");
        }
        return uri;
    }

    private record GatewayResponse(String status, String cardPaymentNo, String errorCode) {
    }
}
