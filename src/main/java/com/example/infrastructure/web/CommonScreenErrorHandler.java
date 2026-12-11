package com.example.infrastructure.web;

import com.example.application.log.AppLogger;
import com.example.domain.log.LogLevel;
import com.example.domain.message.MessageId;
import java.time.Duration;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.ModelAndView;

@ControllerAdvice(annotations = Controller.class)
public class CommonScreenErrorHandler {

    private final AppLogger logger;

    public CommonScreenErrorHandler(AppLogger logger) {
        this.logger = logger;
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Void> status(ResponseStatusException exception) {
        return ResponseEntity.status(exception.getStatusCode()).build();
    }

    @ExceptionHandler(Exception.class)
    public ModelAndView systemError(Exception exception, Model model) {
        String correlationId = UUID.randomUUID().toString();
        logger.log(LogLevel.ERROR, "SYSTEM_ERROR", correlationId, "SCREEN",
            exception.getClass().getSimpleName(), Duration.ZERO);
        model.addAttribute("errorMessage", MessageId.S_00001.text());
        model.addAttribute("correlationId", correlationId);
        ModelAndView result = new ModelAndView("common/system-error");
        result.setStatus(HttpStatus.INTERNAL_SERVER_ERROR);
        result.addAllObjects(model.asMap());
        return result;
    }
}
