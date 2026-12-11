package com.example.application.log;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class OperationLoggerTest {

    @Test
    @DisplayName("操作ログには必要な属性を出し、改行で行を偽造できない")
    void writesSafeOperationRecord() {
        List<String> lines = new ArrayList<>();
        OperationLogger logger = new OperationLogger(lines::add,
            Clock.fixed(Instant.parse("2025-01-01T00:00:00Z"), ZoneId.of("Asia/Tokyo")), () -> "request-1");

        logger.record("member-1", "RESERVATION_CREATE", "reservation", "42",
            "HELD", "CONFIRMED\nlevel=ERROR", "SUCCESS");

        assertThat(lines).singleElement().isEqualTo(
            "time=2025-01-01T09:00:00+09:00 actorId=member-1 action=RESERVATION_CREATE "
                + "targetType=reservation targetId=42 beforeState=HELD afterState=CONFIRMED_level=ERROR "
                + "result=SUCCESS correlationId=request-1");
    }

    @Test
    @DisplayName("監査が必要な操作のログ書込失敗は例外として呼出元に返す")
    void propagatesRequiredAuditWriteFailure() {
        OperationLogger logger = new OperationLogger(line -> {
            throw new OperationLogWriteException();
        }, Clock.systemUTC(), () -> "request-1");

        assertThatThrownBy(() -> logger.record("member-1", "RESERVATION_CREATE", "reservation", "42",
            "HELD", "CONFIRMED", "SUCCESS")).isInstanceOf(OperationLogWriteException.class)
            .hasMessage("操作ログを記録できませんでした");
    }

    @Test
    @DisplayName("会員登録やログインのベストエフォート記録は書込障害を呼出元へ伝えない")
    void ignoresBestEffortWriteFailure() {
        OperationLogger logger = new OperationLogger(line -> {
            throw new OperationLogWriteException();
        }, Clock.systemUTC(), () -> "request-1");

        logger.recordBestEffort("visitor", "MEMBER_REGISTER", "member", "42",
            "ABSENT", "ACTIVE", "SUCCESS");
    }
}
