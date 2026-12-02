package com.xucheng.api.dto;

public record ApiError(ErrorBody error) {

    public record ErrorBody(String code, String message, String traceId) {
    }

    public static ApiError of(String code, String message, String traceId) {
        return new ApiError(new ErrorBody(code, message, traceId));
    }
}