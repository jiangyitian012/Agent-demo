package com.aic4j.controller.common;

import com.aic4j.service.MemoryAccessDeniedException;
import com.aic4j.service.MemoryConflictException;
import com.aic4j.service.ConsoleAccessDeniedException;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** 将可预期错误转换为前端可读的消息。 */
@RestControllerAdvice
public class ApiErrorHandler {
    /** 将无权访问记忆资源的异常转换为统一响应。 */
    @ExceptionHandler(MemoryAccessDeniedException.class)
    public ResponseEntity<Map<String, String>> forbidden(MemoryAccessDeniedException error) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Map.of("message", error.getMessage()));
    }

    @ExceptionHandler(ConsoleAccessDeniedException.class)
    public ResponseEntity<Map<String, String>> forbiddenConsole(ConsoleAccessDeniedException error) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", error.getMessage()));
    }

    /** 将并发冲突异常转换为统一响应。 */
    @ExceptionHandler(MemoryConflictException.class)
    public ResponseEntity<Map<String, String>> conflict(MemoryConflictException error) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(Map.of("message", error.getMessage()));
    }

    /** 将认证失败异常转换为统一响应。 */
    @ExceptionHandler(SecurityException.class)
    public ResponseEntity<Map<String, String>> unauthorized(SecurityException error) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(Map.of("message", error.getMessage()));
    }

    /** 将参数错误转换为统一响应。 */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> invalid(IllegalArgumentException error) {
        return ResponseEntity.badRequest().body(Map.of("message", error.getMessage()));
    }

    /** 将资源或服务不可用异常转换为统一响应。 */
    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, String>> unavailable(IllegalStateException error) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(Map.of("message", error.getMessage()));
    }
}
