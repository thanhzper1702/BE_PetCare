package com.petcare.o2o.common.exception;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ApiErrorResponse> handleApiException(ApiException ex) {
        return ResponseEntity.status(ex.getStatus())
            .body(new ApiErrorResponse(ex.getStatus().value(), ex.getMessage(), Instant.now(), null));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiErrorResponse> handleValidation(MethodArgumentNotValidException ex) {
        Map<String, String> errors = new LinkedHashMap<>();
        for (FieldError fe : ex.getBindingResult().getFieldErrors()) {
            errors.putIfAbsent(fe.getField(), fe.getDefaultMessage());
        }
        String firstMsg = errors.values().stream().findFirst().orElse("Dữ liệu đầu vào không hợp lệ.");
        return ResponseEntity.badRequest()
            .body(new ApiErrorResponse(HttpStatus.BAD_REQUEST.value(), firstMsg, Instant.now(), errors));
    }

    @ExceptionHandler({
        HttpMessageNotReadableException.class,
        MethodArgumentTypeMismatchException.class,
        MissingServletRequestParameterException.class,
        DateTimeParseException.class
    })
    public ResponseEntity<ApiErrorResponse> handleBadRequestFramework(Exception ex) {
        return ResponseEntity.badRequest()
            .body(new ApiErrorResponse(
                HttpStatus.BAD_REQUEST.value(),
                "Định dạng tham số hoặc dữ liệu gửi lên không hợp lệ.",
                Instant.now(),
                null
            ));
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiErrorResponse> handleMethodNotAllowed(HttpRequestMethodNotSupportedException ex) {
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED)
            .body(new ApiErrorResponse(
                HttpStatus.METHOD_NOT_ALLOWED.value(),
                "Phương thức HTTP không được hỗ trợ cho endpoint này.",
                Instant.now(),
                null
            ));
    }

    @ExceptionHandler({ OptimisticLockingFailureException.class, DataIntegrityViolationException.class })
    public ResponseEntity<ApiErrorResponse> handleConflict(Exception ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
            .body(new ApiErrorResponse(
                HttpStatus.CONFLICT.value(),
                "Dữ liệu xung đột hoặc vừa được cập nhật bởi giao dịch khác, vui lòng thử lại.",
                Instant.now(),
                null
            ));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiErrorResponse> handleNoResourceFound(NoResourceFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
            .body(new ApiErrorResponse(
                HttpStatus.NOT_FOUND.value(),
                "Không tìm thấy tài nguyên yêu cầu.",
                Instant.now(),
                null
            ));
    }

    @ExceptionHandler({ AccessDeniedException.class, AuthenticationException.class })
    public void rethrowSecurityExceptions(RuntimeException ex) {
        throw ex;
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiErrorResponse> handleUnexpected(Exception ex) {
        log.error("Unhandled server exception", ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
            .body(new ApiErrorResponse(
                HttpStatus.INTERNAL_SERVER_ERROR.value(),
                "Đã xảy ra lỗi hệ thống, vui lòng thử lại sau.",
                Instant.now(),
                null
            ));
    }
}
