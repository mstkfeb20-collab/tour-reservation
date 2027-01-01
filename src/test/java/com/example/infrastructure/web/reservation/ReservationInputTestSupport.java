package com.example.infrastructure.web.reservation;

import com.example.application.session.SharedSessions;
import com.example.infrastructure.web.VisitorSession;
import jakarta.servlet.http.Cookie;
import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

abstract class ReservationInputTestSupport {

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
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> 3);
        registry.add("spring.datasource.hikari.minimum-idle", () -> 0);
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired SharedSessions sessions;

    LocalDate today() {
        return LocalDate.now(java.time.ZoneId.of("Asia/Tokyo"));
    }

    long member() {
        return jdbc.queryForObject("""
            INSERT INTO member (last_name, first_name, last_name_kana, first_name_kana, birth_date, gender,
                                postal_code, address, phone, email, password_hash, created_by, updated_by)
            VALUES ('山田', '太郎', 'ヤマダ', 'タロウ', '1990-01-01', 'MALE',
                    '1500001', '東京都', '09012345678', ?, 'test-hash', 'reservation-test', 'reservation-test')
            RETURNING member_id
            """, Long.class, "member-" + UUID.randomUUID() + "@example.com");
    }

    Cookie session(long memberId) {
        return new Cookie(VisitorSession.COOKIE_NAME, sessions.start(memberId, "visitor"));
    }

    long departure(LocalDate date, int adultPrice, int childPrice, int remainingSeats, String status) {
        long sequence = SEQUENCE.incrementAndGet();
        for (int year : new int[] {today().getYear(), date.getYear(), date.minusYears(1).getYear()}) {
            LocalDate januaryFirst = LocalDate.of(year, 1, 1);
            jdbc.update("""
                INSERT INTO bank_holiday (holiday_date, holiday_name, created_by, updated_by)
                VALUES (?, 'テスト暦投入', 'reservation-test', 'reservation-test')
                ON CONFLICT (holiday_date) DO NOTHING
                """, januaryFirst);
        }
        long tourId = jdbc.queryForObject("""
            INSERT INTO tour (tour_name, destination, days, tour_type, itinerary, inclusions, created_by, updated_by)
            VALUES (?, ?, 2, 'OVERNIGHT', '行程', '含まれるもの', 'reservation-test', 'reservation-test')
            RETURNING tour_id
            """, Long.class, "予約テストツアー" + sequence, "TEST" + sequence);
        return jdbc.queryForObject("""
            INSERT INTO departure (tour_id, departure_date, capacity, remaining_seats, adult_price, child_price,
                                   min_participants, status, created_by, updated_by)
            VALUES (?, ?, 20, ?, ?, ?, 1, ?, 'reservation-test', 'reservation-test')
            RETURNING departure_id
            """, Long.class, tourId, date, remainingSeats, adultPrice, childPrice, status);
    }

    void availableAccount() {
        jdbc.update("""
            INSERT INTO virtual_account (account_number, created_by, updated_by)
            VALUES (?, 'reservation-test', 'reservation-test')
            """, "9" + String.format("%019d", SEQUENCE.incrementAndGet()));
    }

    void bankHoliday(LocalDate date) {
        jdbc.update("""
            INSERT INTO bank_holiday (holiday_date, holiday_name, created_by, updated_by)
            VALUES (?, 'テスト休業日', 'reservation-test', 'reservation-test')
            ON CONFLICT (holiday_date) DO NOTHING
            """, date);
    }
}
