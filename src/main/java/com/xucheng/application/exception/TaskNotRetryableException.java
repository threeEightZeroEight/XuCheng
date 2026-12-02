package com.xucheng.application.exception;

public class TaskNotRetryableException extends RuntimeException {

    public TaskNotRetryableException(String message) {
        super(message);
    }
}