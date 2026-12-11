package com.example.application.log;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.function.Supplier;

/** 個人情報を含めずに操作の主体・対象・状態・結果を記録する。 */
public final class OperationLogger {

    private final OperationLogSink sink;
    private final Clock clock;
    private final Supplier<String> correlationIds;

    public OperationLogger(OperationLogSink sink, Clock clock, Supplier<String> correlationIds) {
        this.sink = sink;
        this.clock = clock;
        this.correlationIds = correlationIds;
    }

    public void record(String actorId, String action, String targetType, String targetId,
                       String beforeState, String afterState, String result) {
        String line = "time=" + DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(OffsetDateTime.now(clock))
            + " actorId=" + clean(actorId)
            + " action=" + clean(action)
            + " targetType=" + clean(targetType)
            + " targetId=" + clean(targetId)
            + " beforeState=" + clean(beforeState)
            + " afterState=" + clean(afterState)
            + " result=" + clean(result)
            + " correlationId=" + clean(correlationIds.get());
        sink.write(line);
    }

    public void recordBestEffort(String actorId, String action, String targetType, String targetId,
                                 String beforeState, String afterState, String result) {
        try {
            record(actorId, action, targetType, targetId, beforeState, afterState, result);
        } catch (OperationLogWriteException ignored) {
            // Login and registration are not the mandatory audited updates listed by D-10006/1.
        }
    }

    private static String clean(String value) {
        if (value == null || value.isEmpty()) {
            return "-";
        }
        StringBuilder out = new StringBuilder(value.length());
        value.codePoints().forEach(c -> out.appendCodePoint(Character.isISOControl(c) || Character.isWhitespace(c)
            ? '_' : c));
        return out.toString();
    }
}
