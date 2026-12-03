package com.xucheng.application.exception;

public class BatchNotFoundException extends RuntimeException {

    public BatchNotFoundException(String batchId) {
        super("Batch not found: " + batchId);
    }
}