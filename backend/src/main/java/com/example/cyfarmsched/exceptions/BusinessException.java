package com.example.cyfarmsched.exceptions;

public class BusinessException extends RuntimeException {
    private final String code;

    public BusinessException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String getCode() {
        return code;
    }

    public static BusinessException notFound(String message) {
        return new BusinessException("NOT_FOUND", message);
    }

    public static BusinessException conflict(String message) {
        return new BusinessException("CONFLICT", message);
    }

    public static BusinessException invalidState(String message) {
        return new BusinessException("INVALID_STATE", message);
    }

    public static BusinessException invalidParam(String message) {
        return new BusinessException("INVALID_PARAM", message);
    }

    public static BusinessException duplicate(String message) {
        return new BusinessException("DUPLICATE", message);
    }
}
