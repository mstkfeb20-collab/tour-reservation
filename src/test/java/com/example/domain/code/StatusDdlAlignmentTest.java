package com.example.domain.code;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("DDL の状態値と domain の定義")
class StatusDdlAlignmentTest {

    private static final Pattern STATUS_CONSTRAINT =
        Pattern.compile("CONSTRAINT\\s+(ck_[a-z0-9_]+_status)\\s+CHECK", Pattern.CASE_INSENSITIVE);
    private static final Pattern STATUS_VALUES =
        Pattern.compile("CONSTRAINT\\s+%s\\s+CHECK\\s*\\(\\s*status\\s+IN\\s*\\(([^)]*)\\)\\)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern VALUE = Pattern.compile("'([^']*)'");

    private record Definition(String ddlFile, String constraint, Class<? extends Enum<?>> type) {
    }

    private static final List<Definition> DEFINITIONS = List.of(
        new Definition("app_session.sql", "ck_app_session_status", SessionStatus.class),
        new Definition("arrangement.sql", "ck_arrangement_status", ArrangementStatus.class),
        new Definition("departure.sql", "ck_departure_status", DepartureStatus.class),
        new Definition("job_execution.sql", "ck_job_execution_status", JobExecutionStatus.class),
        new Definition("member.sql", "ck_member_status", MemberStatus.class),
        new Definition("outbound_request.sql", "ck_outbound_request_status", OutboundRequestStatus.class),
        new Definition("payment.sql", "ck_payment_status", PaymentStatus.class),
        new Definition("payment_order.sql", "ck_payment_order_status", PaymentOrderStatus.class),
        new Definition("refund.sql", "ck_refund_status", RefundStatus.class),
        new Definition("report_output.sql", "ck_report_output_status", ReportOutputStatus.class),
        new Definition("reservation.sql", "ck_reservation_status", ReservationStatus.class),
        new Definition("reservation_hold.sql", "ck_reservation_hold_status", HoldStatus.class),
        new Definition("virtual_account.sql", "ck_virtual_account_status", VirtualAccountStatus.class));

    @Test
    @Tag("S-11-001/D-14013/9")
    @DisplayName("すべての status CHECK 値が domain の永続化状態と一致する")
    void statusChecksMatchDomainDefinitions() throws IOException {
        Set<String> ddlConstraints;
        try (Stream<Path> files = Files.list(Path.of("db/schema"))) {
            ddlConstraints = files.filter(path -> path.toString().endsWith(".sql"))
                .flatMap(path -> {
                    try {
                        Matcher matcher = STATUS_CONSTRAINT.matcher(Files.readString(path));
                        return matcher.results().map(match -> match.group(1));
                    } catch (IOException e) {
                        throw new java.io.UncheckedIOException(e);
                    }
                }).collect(Collectors.toSet());
        }
        assertThat(ddlConstraints).containsExactlyInAnyOrderElementsOf(
            DEFINITIONS.stream().map(Definition::constraint).toList());

        for (Definition definition : DEFINITIONS) {
            String ddl = Files.readString(Path.of("db/schema", definition.ddlFile()));
            Matcher statusCheck = Pattern.compile(STATUS_VALUES.pattern().formatted(
                Pattern.quote(definition.constraint())), STATUS_VALUES.flags()).matcher(ddl);
            assertThat(statusCheck.find()).as(definition.constraint()).isTrue();
            Matcher values = VALUE.matcher(statusCheck.group(1));
            Set<String> ddlValues = values.results().map(match -> match.group(1)).collect(Collectors.toSet());
            Set<String> domainValues = Arrays.stream(definition.type().getEnumConstants())
                .map(value -> (Coded) value).filter(Coded::persisted).map(Coded::code)
                .collect(Collectors.toSet());
            assertThat(ddlValues).as(definition.constraint()).containsExactlyInAnyOrderElementsOf(domainValues);
        }
    }
}
