package com.xucheng.domain;

public class TaskExecutionException extends Exception {

    private final ErrorCode errorCode;
    private final ErrorCategory category;

    public TaskExecutionException(ErrorCode errorCode, ErrorCategory category, String message) {
        super(message);
        this.errorCode = errorCode;
        this.category = category;
    }

    public TaskExecutionException(ErrorCode errorCode, ErrorCategory category, String message, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
        this.category = category;
    }

    public String getErrorCode() {
        return errorCode.code();
    }

    public ErrorCategory getCategory() {
        return category;
    }

    public boolean isRetryable() {
        return category == ErrorCategory.RETRYABLE;
    }
}