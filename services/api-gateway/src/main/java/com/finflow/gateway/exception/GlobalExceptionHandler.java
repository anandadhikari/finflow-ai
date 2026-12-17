package com.finflow.gateway.exception;

import com.finflow.gateway.auth.InvalidCredentialsException;
import com.finflow.gateway.auth.InvalidRefreshTokenException;
import com.finflow.gateway.auth.RevocationStoreUnavailableException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.time.Instant;
import java.util.List;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(InvalidCredentialsException.class)
    ResponseEntity<ApiErrorResponse> handleInvalidCredentials(InvalidCredentialsException exception,
                                                              HttpServletRequest request) {
        log.info("Rejected a token request from {}", request.getRemoteAddr());
        return error(HttpStatus.UNAUTHORIZED, exception.getMessage(), request, List.of());
    }

    @ExceptionHandler(InvalidRefreshTokenException.class)
    ResponseEntity<ApiErrorResponse> handleInvalidRefreshToken(InvalidRefreshTokenException exception,
                                                               HttpServletRequest request) {
        return error(HttpStatus.UNAUTHORIZED, exception.getMessage(), request, List.of());
    }

    @ExceptionHandler(RevocationStoreUnavailableException.class)
    ResponseEntity<ApiErrorResponse> handleRevocationStoreUnavailable(RevocationStoreUnavailableException exception,
                                                                      HttpServletRequest request) {
        log.warn("Revocation store is unavailable while handling {}: {}",
                request.getRequestURI(), exception.getCause() == null ? exception : exception.getCause().toString());
        return error(HttpStatus.SERVICE_UNAVAILABLE,
                "Revocation store is unavailable; retry later", request, List.of());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ApiErrorResponse> handleInvalidBody(MethodArgumentNotValidException exception,
                                                       HttpServletRequest request) {
        List<ApiErrorResponse.FieldViolation> violations = exception.getBindingResult().getFieldErrors().stream()
                .map(field -> new ApiErrorResponse.FieldViolation(field.getField(), field.getDefaultMessage()))
                .toList();
        return error(HttpStatus.BAD_REQUEST, "Validation failed", request, violations);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    ResponseEntity<ApiErrorResponse> handleInvalidParameter(ConstraintViolationException exception,
                                                            HttpServletRequest request) {
        List<ApiErrorResponse.FieldViolation> violations = exception.getConstraintViolations().stream()
                .map(violation -> new ApiErrorResponse.FieldViolation(
                        violation.getPropertyPath().toString(), violation.getMessage()))
                .toList();
        return error(HttpStatus.BAD_REQUEST, "Validation failed", request, violations);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ApiErrorResponse> handleUnreadableBody(HttpMessageNotReadableException exception,
                                                           HttpServletRequest request) {
        return error(HttpStatus.BAD_REQUEST, "Request body is missing or malformed", request, List.of());
    }

    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<ApiErrorResponse> handleUnknownPath(NoResourceFoundException exception,
                                                       HttpServletRequest request) {
        return error(HttpStatus.NOT_FOUND, "No endpoint for this path", request, List.of());
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<ApiErrorResponse> handleUnexpected(Exception exception, HttpServletRequest request) {
        log.error("Unhandled error while handling {}", request.getRequestURI(), exception);
        return error(HttpStatus.INTERNAL_SERVER_ERROR, "Unexpected server error", request, List.of());
    }

    private static ResponseEntity<ApiErrorResponse> error(HttpStatus status,
                                                          String message,
                                                          HttpServletRequest request,
                                                          List<ApiErrorResponse.FieldViolation> fieldErrors) {
        return ResponseEntity.status(status).body(new ApiErrorResponse(
                Instant.now(),
                status.value(),
                status.getReasonPhrase(),
                message,
                request.getRequestURI(),
                fieldErrors));
    }
}
