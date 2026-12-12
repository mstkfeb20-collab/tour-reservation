package com.example.infrastructure.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.application.log.AppLogger;
import com.example.application.log.LogSink;
import com.example.domain.log.LogLevel;
import com.example.domain.message.MessageId;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.ui.ExtendedModelMap;
import org.springframework.web.servlet.ModelAndView;

@DisplayName("共通システムエラー画面")
class CommonScreenErrorHandlerTest {

    @Test
    @Tag("S-12-001/D-09003/1")
    @DisplayName("内部例外の詳細は伏せ、相関IDを画面と共通ログに記録する")
    void showsCorrelationIdWithoutExposingException() {
        List<String> logs = new ArrayList<>();
        LogSink sink = (LogLevel level, String line) -> logs.add(line);
        CommonScreenErrorHandler handler = new CommonScreenErrorHandler(
            new AppLogger(sink, Clock.systemUTC()));
        ExtendedModelMap model = new ExtendedModelMap();

        ModelAndView result = handler.systemError(new IllegalStateException("sensitive detail"), model);

        String correlationId = (String) result.getModel().get("correlationId");
        assertThat(result.getViewName()).isEqualTo("common/system-error");
        assertThat(result.getStatus().value()).isEqualTo(500);
        assertThat(correlationId).matches("^[0-9a-f-]{36}$");
        assertThat(result.getModel().get("errorMessage")).isEqualTo(MessageId.S_00001.text());
        assertThat(logs).hasSize(1);
        assertThat(logs.get(0)).contains("correlationId=" + correlationId)
            .doesNotContain("sensitive detail");
    }
}
