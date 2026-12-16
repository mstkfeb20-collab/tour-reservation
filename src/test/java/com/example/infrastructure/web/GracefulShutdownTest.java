package com.example.infrastructure.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;

class GracefulShutdownTest {
    @Test
    void 停止時は処理中の要求が終わるのを待つ() throws Exception {
        try (ServletWebServerApplicationContext context = (ServletWebServerApplicationContext)
                new SpringApplicationBuilder(LoadBalancerTest.Application.class)
                    .run("--server.port=0", "--spring.lifecycle.timeout-per-shutdown-phase=5s")) {
            int port = context.getWebServer().getPort();
            LoadBalancerTest.ProbeLatches latches = context.getBean(LoadBalancerTest.ProbeLatches.class);
            HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/probe/block")).build();
            CompletableFuture<HttpResponse<String>> response =
                HttpClient.newHttpClient().sendAsync(request, HttpResponse.BodyHandlers.ofString());
            try {
                assertThat(latches.started.await(5, TimeUnit.SECONDS)).isTrue();
                CompletableFuture<Void> shutdown = CompletableFuture.runAsync(context::close);
                assertThatThrownBy(() -> shutdown.get(500, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
                latches.release.countDown();
                assertThat(response.get(5, TimeUnit.SECONDS).body()).isEqualTo("finished");
                shutdown.get(5, TimeUnit.SECONDS);
            } finally {
                latches.release.countDown();
            }
        }
    }
}
