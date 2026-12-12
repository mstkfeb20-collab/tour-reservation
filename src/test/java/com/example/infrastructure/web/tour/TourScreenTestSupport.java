package com.example.infrastructure.web.tour;

import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;

abstract class TourScreenTestSupport {

    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");
    private static final AtomicInteger SEQUENCE = new AtomicInteger();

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

    LocalDate today() {
        return LocalDate.now(java.time.ZoneId.of("Asia/Tokyo"));
    }

    String destination() {
        return "T" + String.format("%06d", SEQUENCE.incrementAndGet());
    }

    long tour(String destination, String name, String type) {
        return jdbc.queryForObject("""
            INSERT INTO tour (tour_name, destination, days, tour_type, itinerary, inclusions, created_by, updated_by)
            VALUES (?, ?, 2, ?, '行程', '含まれるもの', 'tour-test', 'tour-test')
            RETURNING tour_id
            """, Long.class, name, destination, type);
    }

    long departure(long tourId, LocalDate date, int adultPrice, int childPrice, int remainingSeats, String status) {
        return jdbc.queryForObject("""
            INSERT INTO departure (tour_id, departure_date, capacity, remaining_seats, adult_price, child_price,
                                   min_participants, status, created_by, updated_by)
            VALUES (?, ?, 20, ?, ?, ?, 1, ?, 'tour-test', 'tour-test')
            RETURNING departure_id
            """, Long.class, tourId, date, remainingSeats, adultPrice, childPrice, status);
    }
}
