package com.example.chat.controller;

import com.example.chat.service.LargeModelClient.ChatFailure;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;

@RestControllerAdvice
public class ApiExceptionHandler {
    public record ErrorBody(String code, String message) {}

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
