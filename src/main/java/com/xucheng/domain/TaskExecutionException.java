package com.xucheng.domain;

public class TaskExecutionException extends Exception {

    private final String errorCode;
    private final ErrorCategory category;

    public TaskExecutionException(String errorCode, ErrorCategory category, String message) {
        super(message);
        this.errorCode = errorCode;
        this.category = category;
    }

    public TaskExecutionException(String errorCode, ErrorCategory category, String message, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
        this.category = category;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public ErrorCategory getCategory() {
        return category;
    }

    public boolean isRetryable() {
        return category == ErrorCategory.RETRYABLE;
    }
}