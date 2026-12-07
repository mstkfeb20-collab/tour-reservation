package com.example.infrastructure.log;

import com.example.application.log.LogSink;
import com.example.domain.log.LogLevel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** 共通ロガー（SLF4J）への出力。保存90日などの出力先の設定は運用側（S-13-001/D-10007/1）。 */
public final class Slf4jLogSink implements LogSink {

    private static final Logger LOG = LoggerFactory.getLogger("app");

    @Override
    public void write(LogLevel level, String line) {
        switch (level) {
            case ERROR -> LOG.error("{}", line);
            case WARN -> LOG.warn("{}", line);
            case INFO -> LOG.info("{}", line);
            case DEBUG -> LOG.debug("{}", line);
        }
    }
}
