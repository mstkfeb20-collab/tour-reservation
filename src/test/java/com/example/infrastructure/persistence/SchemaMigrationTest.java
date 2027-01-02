package com.example.infrastructure.persistence;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("DDL からのデータベース作成（S-20-001/D-05020）")
class SchemaMigrationTest extends PostgresTestBase {

    private static final List<String> TABLES = List.of(
        "member", "tour", "departure", "reservation", "participant", "payment", "refund", "claim",
        "bank_deposit", "arrangement", "virtual_account", "reservation_hold", "payment_order",
        "outbound_request", "account_assignment", "job_execution", "report_output", "bank_holiday",
        "app_session", "reception_token", "registration_draft", "profile_change_draft");

    @Test
    @DisplayName("起動時に Flyway が db/schema の22テーブルをすべて作る")
    void createsAllTables() {
        List<String> created = jdbc.queryForList(
            "SELECT table_name FROM information_schema.tables WHERE table_schema = 'public'", String.class);

        assertThat(created).containsAll(TABLES);
    }

    @Test
    @DisplayName("db/schema の全ファイルがマイグレーションに入り、中身は DDL と一致する")
    void migrationsAreIdenticalToDdl() throws IOException {
        List<Path> ddl;
        try (Stream<Path> files = Files.list(Path.of("db/schema"))) {
            ddl = files.filter(p -> p.toString().endsWith(".sql")).toList();
        }
        assertThat(ddl).hasSameSizeAs(TABLES);

        List<String> versions = jdbc.queryForList("SELECT script FROM flyway_schema_history WHERE success ORDER BY installed_rank", String.class);
        assertThat(versions).hasSize(TABLES.size() + 2);

        for (Path file : ddl) {
            String table = file.getFileName().toString().replace(".sql", "");
            Path migrated = Path.of("target/classes/db/migration").resolve(
                versions.stream().filter(v -> v.endsWith("__" + table + ".sql")).findFirst().orElseThrow());
            assertThat(Files.readString(migrated)).as(table).isEqualTo(Files.readString(file));
        }
    }

    @Test
    @Tag("S-16-003/D-05001/1")
    @DisplayName("出発日の料金は税抜単価と説明される")
    void departurePriceCommentsDescribeTaxExclusiveUnitPrices() {
        List<String> comments = jdbc.queryForList("""
            SELECT col_description('departure'::regclass, ordinal_position)
            FROM information_schema.columns
            WHERE table_schema = 'public' AND table_name = 'departure'
              AND column_name IN ('adult_price', 'child_price')
            """, String.class);

        assertThat(comments).hasSize(2).allSatisfy(comment -> assertThat(comment).contains("税抜単価"));
    }

    @Test
    @Tag("S-26-006/D-15001/32")
    @DisplayName("旧送信待ちメールに予約時の税額を補い、カード予約をカード用文面に直す")
    void upgradesPendingConfirmationMail() {
        var tour = tours.saveAndFlush(tour().build());
        var departure = departures.saveAndFlush(departure(tour.getTourId()).build());
        var reservation = reservations.saveAndFlush(reservation(null, departure.getDepartureId())
            .totalPrice(33000).exclusivePrice(30000).taxAmount(3000)
            .paymentMethod("CARD").paymentDueDate(null).build());
        UUID requestId = UUID.randomUUID();
        jdbc.update("""
            INSERT INTO outbound_request (request_id, request_key, request_type, payload, created_by, updated_by)
            VALUES (?, ?, 'MAIL', jsonb_build_object('template', 'M-00003', 'reservationNo', ?), ?, ?)
            """, requestId, "migration-test:" + requestId, reservation.getReservationNo(), ACTOR, ACTOR);
        UUID existingTaxId = UUID.randomUUID();
        jdbc.update("""
            INSERT INTO outbound_request (request_id, request_key, request_type, payload, created_by, updated_by)
            VALUES (?, ?, 'MAIL', jsonb_build_object('template', 'M-00004', 'reservationNo', ?,
                    'taxAmount', 123), ?, ?)
            """, existingTaxId, "migration-test:" + existingTaxId, reservation.getReservationNo(), ACTOR, ACTOR);

        new ResourceDatabasePopulator(new ClassPathResource("db/migration/V24__confirmation_mail_tax.sql"))
            .execute(jdbc.getDataSource());

        var payload = jdbc.queryForMap("""
            SELECT payload ->> 'template' AS template, (payload ->> 'taxAmount')::integer AS tax
            FROM outbound_request WHERE request_id = ?
            """, requestId);
        assertThat(payload.get("template")).isEqualTo("M-00004");
        assertThat(payload.get("tax")).isEqualTo(3000);
        assertThat(jdbc.queryForObject("""
            SELECT (payload ->> 'taxAmount')::integer FROM outbound_request WHERE request_id = ?
            """, Integer.class, existingTaxId)).isEqualTo(123);
    }

    @Test
    @Tag("S-16-022/D-05008/1")
    @DisplayName("会員情報変更の確認待ちに期限切れ検索用の索引を作る")
    void createsProfileChangeDraftExpiryIndex() {
        List<String> indexes = jdbc.queryForList("""
            SELECT indexname FROM pg_indexes
            WHERE schemaname = 'public' AND tablename = 'profile_change_draft'
            """, String.class);

        assertThat(indexes).contains("ix_profile_change_draft_expiry");
    }

    @Test
    @DisplayName("全テーブルと全列に説明（COMMENT）が残っている")
    void commentsArePreserved() {
        Integer withoutComment = jdbc.queryForObject("""
            SELECT count(*) FROM information_schema.columns c
            WHERE c.table_schema = 'public' AND c.table_name <> 'flyway_schema_history'
              AND col_description((c.table_schema || '.' || c.table_name)::regclass, c.ordinal_position) IS NULL
            """, Integer.class);

        assertThat(withoutComment).isZero();
    }
}
