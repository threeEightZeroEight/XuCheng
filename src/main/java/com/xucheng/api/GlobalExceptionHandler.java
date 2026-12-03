package com.xucheng.api;

import com.xucheng.api.dto.ApiError;
import com.xucheng.application.exception.BatchNotFoundException;
import com.xucheng.application.exception.DocumentNotFoundException;
import com.xucheng.application.exception.IdempotencyConflictException;
import com.xucheng.application.exception.InvalidTaskRequestException;
import com.xucheng.application.exception.TaskNotFoundException;
import com.xucheng.application.exception.TaskNotRetryableException;
import com.xucheng.domain.ErrorCode;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> handleValidation(MethodArgumentNotValidException e) {
        String message = e.getBindingResult().getFieldErrors().stream()
                .findFirst()
                .map(err -> err.getField() + " " + err.getDefaultMessage())
                .orElse("Request validation failed");
        return error(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION_ERROR, message);
    }

    @ExceptionHandler({InvalidTaskRequestException.class, HttpMessageNotReadableException.class,
            MissingRequestHeaderException.class})
    public ResponseEntity<ApiError> handleBadRequest(Exception e) {
        return error(HttpStatus.BAD_REQUEST, ErrorCode.VALIDATION_ERROR, e.getMessage());
    }

    @ExceptionHandler(IdempotencyConflictException.class)
    public ResponseEntity<ApiError> handleIdempotencyConflict(IdempotencyConflictException e) {
        return error(HttpStatus.CONFLICT, ErrorCode.IDEMPOTENCY_KEY_REUSED, e.getMessage());
    }

    @ExceptionHandler(TaskNotFoundException.class)
    public ResponseEntity<ApiError> handleNotFound(TaskNotFoundException e) {
        return error(HttpStatus.NOT_FOUND, ErrorCode.TASK_NOT_FOUND, e.getMessage());
    }

    @ExceptionHandler(TaskNotRetryableException.class)
    public ResponseEntity<ApiError> handleNotRetryable(TaskNotRetryableException e) {
        return error(HttpStatus.CONFLICT, ErrorCode.TASK_NOT_RETRYABLE, e.getMessage());
    }

    @ExceptionHandler(DocumentNotFoundException.class)
    public ResponseEntity<ApiError> handleDocumentNotFound(DocumentNotFoundException e) {
        return error(HttpStatus.NOT_FOUND, ErrorCode.DOCUMENT_NOT_FOUND, e.getMessage());
    }

    @ExceptionHandler(BatchNotFoundException.class)
    public ResponseEntity<ApiError> handleBatchNotFound(BatchNotFoundException e) {
        return error(HttpStatus.NOT_FOUND, ErrorCode.BATCH_NOT_FOUND, e.getMessage());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> handleUnexpected(Exception e) {
        log.error("Unhandled request error", e);
        return error(HttpStatus.INTERNAL_SERVER_ERROR, ErrorCode.INTERNAL_ERROR, "Unexpected server error");
    }

    private ResponseEntity<ApiError> error(HttpStatus status, ErrorCode code, String message) {
        return ResponseEntity.status(status).body(ApiError.of(code.code(), message, traceId()));
    }

    private String traceId() {
        String traceId = MDC.get("traceId");
        return traceId != null ? traceId : UUID.randomUUID().toString();
    }
}