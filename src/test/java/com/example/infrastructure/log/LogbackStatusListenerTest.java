package com.example.infrastructure.log;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AppenderBase;
import ch.qos.logback.core.status.ErrorStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class LogbackStatusListenerTest {

    @Test
    @DisplayName("操作ログAppenderの書込失敗を操作ログ呼出元へ伝える")
    void marksOperationAppenderFailure() {
        LogbackStatusListener listener = new LogbackStatusListener();
        AppenderBase<ILoggingEvent> appender = new AppenderBase<>() {
            @Override
            protected void append(ILoggingEvent event) {
            }
        };
        appender.setName("OPERATION_LOG");

        try (var write = LogbackStatusListener.beginOperationWrite()) {
            listener.addStatusEvent(new ErrorStatus("IO failure in appender", appender));

            assertThat(write.failed()).isTrue();
        } finally {
            appender.stop();
        }
    }

    @Test
    @DisplayName("アプリケーションログの状態は操作ログ書込失敗として扱わない")
    void doesNotMarkApplicationAppenderFailureAsOperationFailure() {
        LogbackStatusListener listener = new LogbackStatusListener();
        AppenderBase<ILoggingEvent> appender = new AppenderBase<>() {
            @Override
            protected void append(ILoggingEvent event) {
            }
        };
        appender.setName("APP_LOG");

        try (var write = LogbackStatusListener.beginOperationWrite()) {
            listener.addStatusEvent(new ErrorStatus("IO failure in appender", appender));

            assertThat(write.failed()).isFalse();
        } finally {
            appender.stop();
        }
    }
}
