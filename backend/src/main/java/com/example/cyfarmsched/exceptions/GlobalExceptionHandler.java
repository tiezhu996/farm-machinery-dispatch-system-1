package com.example.cyfarmsched.exceptions;

import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DeadlockLoserDataAccessException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

@RestControllerAdvice
public class GlobalExceptionHandler {

    /** 冲突类错误返回 409，其余业务错误返回 400，统一携带错误码与消息。 */
    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<Map<String, Object>> handleBusiness(BusinessException ex) {
        HttpStatus status = switch (ex.getCode()) {
            case "MACHINE_CONFLICT", "DRIVER_CONFLICT", "DUPLICATE_REQUEST", "RESOURCE_BUSY",
                 "PLAN_CONFLICT", "PLAN_STALE", "PLAN_EXPIRED", "PLAN_STARTED" -> HttpStatus.CONFLICT;
            case "TASK_NOT_FOUND", "PLAN_NOT_FOUND" -> HttpStatus.NOT_FOUND;
            default -> HttpStatus.BAD_REQUEST;
        };
        return ResponseEntity.status(status).body(Map.of(
                "code", ex.getCode(),
                "message", ex.getMessage()));
    }

    /**
     * 数据库死锁 / 锁等待超时 / 悲观锁获取失败：事务已整体回滚（状态一致），
     * 统一翻译为稳定的业务冲突 409 RESOURCE_BUSY，避免把底层异常暴露给前端。
     */
    @ExceptionHandler({DeadlockLoserDataAccessException.class, CannotAcquireLockException.class,
            PessimisticLockingFailureException.class})
    public ResponseEntity<Map<String, Object>> handleLockConflict(Exception ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of(
                "code", "RESOURCE_BUSY",
                "message", "资源正被其它调度操作占用，请稍后重试"));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> handleOther(Exception ex) {
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(Map.of(
                "code", "INTERNAL_ERROR",
                "message", ex.getMessage() == null ? "服务器内部错误" : ex.getMessage()));
    }
}
