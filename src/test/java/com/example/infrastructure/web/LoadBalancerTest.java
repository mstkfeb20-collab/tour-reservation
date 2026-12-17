package com.example.infrastructure.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.data.jpa.JpaRepositoriesAutoConfiguration;
import org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.availability.AvailabilityChangeEvent;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@SpringBootTest(classes = LoadBalancerTest.Application.class,
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "server.tomcat.remoteip.internal-proxies=127[.]0[.]0[.]1|::1|0:0:0:0:0:0:0:1")
class LoadBalancerTest {

    @LocalServerPort int port;
    @Autowired ConfigurableApplicationContext context;
    @Autowired AtomicBoolean databaseAvailable;
    private final HttpClient client = HttpClient.newHttpClient();

    HttpResponse<String> get(String path, String forwardedFor, String forwardedProto) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        if (forwardedFor != null) {
            request.header("X-Forwarded-For", forwardedFor);
        }
        if (forwardedProto != null) {
            request.header("X-Forwarded-Proto", forwardedProto);
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void 信頼する振り分け層からの元のアドレスとHTTPSを使う() throws Exception {
        assertThat(get("/probe/remote", "198.51.100.10", "https").body())
            .isEqualTo("198.51.100.10,true");
        assertThat(get("/probe/remote", "203.0.113.99, 198.51.100.10", "https").body())
            .isEqualTo("198.51.100.10,true");
    }

    @Test
    void 起動中とDB接続不能では詳細を出さず受付不可にする() throws Exception {
        try {
            HttpResponse<String> ready = get("/actuator/health/readiness", null, null);
            assertThat(ready.statusCode()).isEqualTo(200);
            assertThat(ready.body()).isEqualTo("{\"status\":\"UP\"}");

            AvailabilityChangeEvent.publish(context, ReadinessState.REFUSING_TRAFFIC);
            HttpResponse<String> starting = get("/actuator/health/readiness", null, null);
            assertThat(starting.statusCode()).isEqualTo(503);
            assertThat(starting.body()).isEqualTo("{\"status\":\"OUT_OF_SERVICE\"}");

            AvailabilityChangeEvent.publish(context, ReadinessState.ACCEPTING_TRAFFIC);
            databaseAvailable.set(false);
            HttpResponse<String> down = get("/actuator/health/readiness", null, null);
            assertThat(down.statusCode()).isEqualTo(503);
            assertThat(down.body()).isEqualTo("{\"status\":\"DOWN\"}");
            assertThat(get("/actuator/env", null, null).statusCode()).isEqualTo(404);
        } finally {
            databaseAvailable.set(true);
            AvailabilityChangeEvent.publish(context, ReadinessState.ACCEPTING_TRAFFIC);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration(exclude = {
        FlywayAutoConfiguration.class, HibernateJpaAutoConfiguration.class, JpaRepositoriesAutoConfiguration.class
    })
    @Import(ProbeController.class)
    static class Application {
        @Bean
        AtomicBoolean databaseAvailable() {
            return new AtomicBoolean(true);
        }

        @Bean
        DataSource dataSource(AtomicBoolean databaseAvailable) throws SQLException {
            DataSource dataSource = mock(DataSource.class);
            when(dataSource.getConnection()).thenAnswer(invocation -> {
                if (!databaseAvailable.get()) {
                    throw new SQLException("database unavailable");
                }
                Connection connection = mock(Connection.class);
                DatabaseMetaData metadata = mock(DatabaseMetaData.class);
                when(connection.getMetaData()).thenReturn(metadata);
                when(metadata.getDatabaseProductName()).thenReturn("test database");
                when(connection.isValid(anyInt())).thenReturn(true);
                return connection;
            });
            return dataSource;
        }

        @Bean
        ProbeLatches probeLatches() {
            return new ProbeLatches();
        }
    }

    static class ProbeLatches {
        final CountDownLatch started = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
    }

    @RestController
    static class ProbeController {
        private final ProbeLatches latches;

        ProbeController(ProbeLatches latches) {
            this.latches = latches;
        }

        @GetMapping("/probe/remote")
        String remote(HttpServletRequest request) {
            return request.getRemoteAddr() + "," + request.isSecure();
        }

        @GetMapping("/probe/block")
        String block() throws InterruptedException {
            latches.started.countDown();
            if (!latches.release.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("request timed out");
            }
            return "finished";
        }
    }
}
