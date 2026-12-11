package com.example.infrastructure.log;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.joran.JoranConfigurator;
import ch.qos.logback.classic.util.LogbackMDCAdapter;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.joran.spi.JoranException;
import ch.qos.logback.core.rolling.RollingFileAppender;
import ch.qos.logback.core.rolling.SizeAndTimeBasedFileNamingAndTriggeringPolicy;
import ch.qos.logback.core.rolling.SizeAndTimeBasedRollingPolicy;
import ch.qos.logback.core.status.Status;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LogbackConfigurationTest {

    @TempDir
    Path directory;

    @Test
    @DisplayName("アプリケーションログと操作ログを設定先の別ファイルへ出し、標準出力へ出さない")
    void routesLogsToSeparateFilesWithoutConsoleAppender() throws IOException, JoranException {
        String oldDirectory = System.getProperty("APP_LOG_DIR");
        System.setProperty("APP_LOG_DIR", directory.toString());
        LoggerContext context = new LoggerContext();
        context.setMDCAdapter(new LogbackMDCAdapter());
        try {
            context.start();
            JoranConfigurator configurator = new JoranConfigurator();
            configurator.setContext(context);
            try (var input = getClass().getResourceAsStream("/logback-spring.xml")) {
                configurator.doConfigure(input);
            }

            Logger app = context.getLogger("app");
            Logger operation = context.getLogger("operation");
            RollingFileAppender<?> appender = (RollingFileAppender<?>) app.getAppender("APP_LOG");
            RollingFileAppender<?> operationAppender = (RollingFileAppender<?>) operation.getAppender("OPERATION_LOG");
            assertThat(appender.getFile()).isEqualTo(directory.resolve("application.log").toString());
            assertThat(operationAppender.getFile()).isEqualTo(directory.resolve("operation.log").toString());
            assertRetentionPolicy(appender);
            assertRetentionPolicy(operationAppender);
            assertThat(appender.isStarted()).isTrue();
            assertThat(operationAppender.isStarted()).isTrue();
            assertThat(appenders(context.getLogger(Logger.ROOT_LOGGER_NAME)))
                .noneMatch(appenderRef -> appenderRef.getClass().getName().contains("ConsoleAppender"));

            app.info("application event");
            operation.info("operation event");
            assertThat(context.getStatusManager().getCopyOfStatusList())
                .noneMatch(status -> status.getLevel() >= Status.ERROR);
            context.stop();

            assertThat(Files.readString(directory.resolve("application.log"))).contains("application event")
                .doesNotContain("operation event");
            assertThat(Files.readString(directory.resolve("operation.log"))).contains("operation event")
                .doesNotContain("application event");
        } finally {
            context.stop();
            if (oldDirectory == null) {
                System.clearProperty("APP_LOG_DIR");
            } else {
                System.setProperty("APP_LOG_DIR", oldDirectory);
            }
        }
    }

    private static List<Appender<?>> appenders(Logger logger) {
        List<Appender<?>> result = new ArrayList<>();
        logger.iteratorForAppenders().forEachRemaining(result::add);
        return result;
    }

    private static void assertRetentionPolicy(RollingFileAppender<?> appender) {
        SizeAndTimeBasedRollingPolicy<?> policy =
            (SizeAndTimeBasedRollingPolicy<?>) appender.getRollingPolicy();
        assertThat(policy.getMaxHistory()).isEqualTo(90);
        assertThat(policy.getFileNamePattern()).contains("yyyy-MM-dd,Asia/Tokyo", ".%i.log.gz");
        assertThat(policy.getTimeBasedFileNamingAndTriggeringPolicy())
            .isInstanceOf(SizeAndTimeBasedFileNamingAndTriggeringPolicy.class);
        assertThat(policy.getContext().getStatusManager().getCopyOfStatusList())
            .extracting(Status::getMessage)
            .contains("Archive files will be limited to [1 GB] each.", "Roll-over at midnight.");
    }
}
