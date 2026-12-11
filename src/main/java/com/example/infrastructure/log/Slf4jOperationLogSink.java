package com.example.infrastructure.log;

import com.example.application.log.OperationLogSink;
import com.example.application.log.OperationLogWriteException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Writes audit events through the dedicated Logback operation-log appender. */
public final class Slf4jOperationLogSink implements OperationLogSink {

    private static final Logger LOG = LoggerFactory.getLogger("operation");

    @Override
    public void write(String line) {
        try (var write = LogbackStatusListener.beginOperationWrite()) {
            LOG.info("{}", line.replaceAll("[\r\n]", "_"));
            if (write.failed()) {
                throw new OperationLogWriteException();
            }
        }
    }
}
