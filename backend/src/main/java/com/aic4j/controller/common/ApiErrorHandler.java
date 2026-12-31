package com.aic4j.controller.common;

import com.aic4j.service.AccessRateLimitException;
import com.aic4j.service.MemoryAccessDeniedException;
import org.springframework.dao.DuplicateKeyException;
import com.aic4j.service.MemoryConflictException;
import com.aic4j.service.ConsoleAccessDeniedException;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

/** 将可预期错误转换为前端可读的消息。 */
@RestControllerAdvice
public class ApiErrorHandler {
    /** 已核实的第三方请求超限时只返回等待时间，避免泄漏其他凭据的计数。 */
    @ExceptionHandler(AccessRateLimitException.class)
    public ResponseEntity<Map<String, String>> rateLimit(AccessRateLimitException error) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header("Retry-After", String.valueOf(error.retryAfter()))
                .body(Map.of("code", "RateLimitExceeded", "message", error.getMessage()));
    }

    /** 唯一约束负责并发下的最终裁决，禁止将 SQL、参数或内部表名返回给调用者。 */
    @ExceptionHandler(DuplicateKeyException.class)
    public ResponseEntity<Map<String, String>> duplicate(DuplicateKeyException error) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(Map.of("message", "名称或标识已存在，请刷新后检查重复项"));
    }

    /**
     * 在进入上传控制器前识别容器抛出的大小限制异常。
     * <p>超过限制需要用户缩小文件。如果直接交给底层状态异常处理，会误报服务不可用，
     * 导致客户端反复发送同一个超限文件。响应不包含临时路径或上传文件名。
     *
     * @param error Spring 解析 multipart 请求时发现的大小限制异常
     * @return HTTP 413 和可直接展示的中文提示
     */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Map<String, String>> uploadTooLarge(MaxUploadSizeExceededException error) {
        return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE)
                .body(Map.of("message", "上传内容超过大小限制，请缩小文件后重试。知识库单文件最大 32 MB。"));
    }

    /** 将无权访问记忆资源的异常转换为统一响应。
     * @param error 错误对象。
     * @return 返回包含接口数据和 HTTP 状态码的响应对象。
     */
    @ExceptionHandler(MemoryAccessDeniedException.class)
    public ResponseEntity<Map<String, String>> forbidden(MemoryAccessDeniedException error) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Map.of("message", error.getMessage()));
    }

    /**
     * 处理禁止控制台相关数据，并返回处理结果。
     * @param error 错误对象。
     * @return 返回包含接口数据和 HTTP 状态码的响应对象。
     */
    @ExceptionHandler(ConsoleAccessDeniedException.class)
    public ResponseEntity<Map<String, String>> forbiddenConsole(ConsoleAccessDeniedException error) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", error.getMessage()));
    }

    /** 将并发冲突异常转换为统一响应。
     * @param error 错误对象。
     * @return 返回包含接口数据和 HTTP 状态码的响应对象。
     */
    @ExceptionHandler(MemoryConflictException.class)
    public ResponseEntity<Map<String, String>> conflict(MemoryConflictException error) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(Map.of("message", error.getMessage()));
    }

    /** 将认证失败异常转换为统一响应。
     * @param error 错误对象。
     * @return 返回包含接口数据和 HTTP 状态码的响应对象。
     */
    @ExceptionHandler(SecurityException.class)
    public ResponseEntity<Map<String, String>> unauthorized(SecurityException error) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(Map.of("message", error.getMessage()));
    }

    /** 将参数错误转换为统一响应。
     * @param error 错误对象。
     * @return 返回包含接口数据和 HTTP 状态码的响应对象。
     */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> invalid(IllegalArgumentException error) {
        return ResponseEntity.badRequest().body(Map.of("message", error.getMessage()));
    }

    /** 将资源或服务不可用异常转换为统一响应。
     * @param error 错误对象。
     * @return 返回包含接口数据和 HTTP 状态码的响应对象。
     */
    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, String>> unavailable(IllegalStateException error) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(Map.of("message", error.getMessage()));
    }
}
