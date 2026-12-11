package com.example.infrastructure.log;

import ch.qos.logback.core.Appender;
import ch.qos.logback.core.status.Status;
import ch.qos.logback.core.status.StatusListener;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Turns Logback file and rollover failures into monitorable WARN events without writing to a console. */
public final class LogbackStatusListener implements StatusListener {

    private static final Logger ALERT = LoggerFactory.getLogger("operations.alert");
    private static final ThreadLocal<OperationWrite> CURRENT_OPERATION_WRITE = new ThreadLocal<>();
    private static final ThreadLocal<Boolean> REPORTING = ThreadLocal.withInitial(() -> false);

    @Override
    public void addStatusEvent(Status status) {
        if (status.getLevel() < Status.WARN || REPORTING.get() || !isFileStatus(status)) {
            return;
        }

        OperationWrite currentWrite = CURRENT_OPERATION_WRITE.get();
        if (currentWrite != null && isOperationAppenderFailure(status)) {
            currentWrite.failed.set(true);
        }

        REPORTING.set(true);
        try {
            ALERT.warn("LOGGING_STATUS_WARN component={} detail={}", component(status), clean(status.getMessage()));
        } finally {
            REPORTING.remove();
        }
    }

    @Override
    public boolean isResetResistant() {
        return true;
    }

    public static OperationWrite beginOperationWrite() {
        OperationWrite write = new OperationWrite();
        CURRENT_OPERATION_WRITE.set(write);
        return write;
    }

    private static boolean isFileStatus(Status status) {
        Object origin = status.getOrigin();
        if (origin instanceof Appender<?> || origin != null
            && origin.getClass().getName().startsWith("ch.qos.logback.core.rolling.")) {
            return true;
        }
        String message = status.getMessage();
        return message != null && (message.contains("APP_LOG") || message.contains("OPERATION_LOG"));
    }

    private static boolean isOperationAppenderFailure(Status status) {
        Object origin = status.getOrigin();
        return origin instanceof Appender<?> appender && "OPERATION_LOG".equals(appender.getName())
            || status.getMessage() != null && status.getMessage().contains("OPERATION_LOG");
    }

    private static String component(Status status) {
        Object origin = status.getOrigin();
        if (origin instanceof Appender<?> appender) {
            return clean(appender.getName());
        }
        return origin == null ? "logback" : origin.getClass().getSimpleName();
    }

    private static String clean(String value) {
        if (value == null || value.isEmpty()) {
            return "-";
        }
        StringBuilder out = new StringBuilder(Math.min(value.length(), 512));
        value.codePoints().limit(512).forEach(c -> out.appendCodePoint(Character.isISOControl(c)
            || Character.isWhitespace(c) ? '_' : c));
        return out.toString();
    }

    public static final class OperationWrite implements AutoCloseable {

        private final AtomicBoolean failed = new AtomicBoolean();

        public boolean failed() {
            return failed.get();
        }

        @Override
        public void close() {
            CURRENT_OPERATION_WRITE.remove();
        }
    }
}
