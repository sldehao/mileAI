package com.example.chat.controller;

import com.example.chat.service.LargeModelClient.ChatFailure;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;

@RestControllerAdvice
public class ApiExceptionHandler {
    public record ErrorBody(String code, String message) {}

    @ExceptionHandler(org.springframework.web.bind.support.WebExchangeBindException.class)
    public ResponseEntity<ErrorBody> reactiveValidation(org.springframework.web.bind.support.WebExchangeBindException ex) {
        return ResponseEntity.badRequest().body(new ErrorBody("INVALID_INPUT",ex.getFieldErrors().get(0).getDefaultMessage()));
    }
    @ExceptionHandler(org.springframework.web.server.ServerWebInputException.class)
    public ResponseEntity<ErrorBody> reactiveMalformed() { return malformed(); }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorBody> unexpected(Exception ex) {
        org.slf4j.LoggerFactory.getLogger(getClass()).error("Unhandled API error type={}",ex.getClass().getSimpleName());
        return ResponseEntity.status(500).body(new ErrorBody("INTERNAL_ERROR","服务暂时不可用"));
    }

    @ExceptionHandler(ChatFailure.class)
    public ResponseEntity<ErrorBody> modelError(ChatFailure ex) {
        return ResponseEntity.status(ex.status).body(new ErrorBody(ex.code, ex.getMessage()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorBody> validation(MethodArgumentNotValidException ex) {
        return ResponseEntity.badRequest().body(new ErrorBody("INVALID_INPUT",
                ex.getBindingResult().getFieldErrors().get(0).getDefaultMessage()));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorBody> malformed() {
        return ResponseEntity.badRequest().body(new ErrorBody("INVALID_JSON", "请提供有效的 JSON 请求体"));
    }
}
