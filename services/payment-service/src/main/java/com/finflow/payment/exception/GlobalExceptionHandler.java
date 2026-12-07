package com.finflow.payment.exception;

import com.finflow.payment.gateway.GatewayUnavailableException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.time.Instant;
import java.util.List;

/** One error shape for every payment endpoint. Internal details are logged, never returned. */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ApiErrorResponse> handleInvalidBody(MethodArgumentNotValidException exception,
                                                       HttpServletRequest request) {
        List<ApiErrorResponse.FieldViolation> violations = exception.getBindingResult().getFieldErrors().stream()
                .map(error -> new ApiErrorResponse.FieldViolation(error.getField(), error.getDefaultMessage()))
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

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ApiErrorResponse> handleTypeMismatch(MethodArgumentTypeMismatchException exception,
                                                        HttpServletRequest request) {
        return error(HttpStatus.BAD_REQUEST,
                "Parameter '%s' has an invalid value".formatted(exception.getName()), request, List.of());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ApiErrorResponse> handleUnreadableBody(HttpMessageNotReadableException exception,
                                                           HttpServletRequest request) {
        return error(HttpStatus.BAD_REQUEST, "Request body is missing or malformed", request, List.of());
    }

    @ExceptionHandler(PaymentNotFoundException.class)
    ResponseEntity<ApiErrorResponse> handleNotFound(PaymentNotFoundException exception,
                                                    HttpServletRequest request) {
        return error(HttpStatus.NOT_FOUND, exception.getMessage(), request, List.of());
    }

    @ExceptionHandler(InvalidPaymentStateException.class)
    ResponseEntity<ApiErrorResponse> handleInvalidState(InvalidPaymentStateException exception,
                                                        HttpServletRequest request) {
        return error(HttpStatus.CONFLICT, exception.getMessage(), request, List.of());
    }

    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    ResponseEntity<ApiErrorResponse> handleOptimisticLock(ObjectOptimisticLockingFailureException exception,
                                                           HttpServletRequest request) {
        return error(HttpStatus.CONFLICT,
                "Payment was modified concurrently; reload it and retry", request, List.of());
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<ApiErrorResponse> handleDataIntegrity(DataIntegrityViolationException exception,
                                                          HttpServletRequest request) {
        log.warn("Data integrity violation while handling {}", request.getRequestURI());
        return error(HttpStatus.CONFLICT, "Request conflicts with existing data", request, List.of());
    }

    /**
     * The gateway circuit is open. Nothing was charged, so {@code 503} tells the caller to retry instead of
     * pretending the payment was declined — an infrastructure failure is not a financial outcome.
     */
    @ExceptionHandler(GatewayUnavailableException.class)
    ResponseEntity<ApiErrorResponse> handleGatewayUnavailable(GatewayUnavailableException exception,
                                                              HttpServletRequest request) {
        log.warn("Payment gateway unavailable while handling {}", request.getRequestURI());
        return error(HttpStatus.SERVICE_UNAVAILABLE,
                "The payment gateway is unavailable; retry shortly", request, List.of());
    }

    /** A lost database connection is {@code 503}: the request can be retried, unlike a bug. */
    @ExceptionHandler({DataAccessResourceFailureException.class, CannotCreateTransactionException.class})
    ResponseEntity<ApiErrorResponse> handleDatabaseUnavailable(Exception exception,
                                                               HttpServletRequest request) {
        log.warn("Database unavailable while handling {}", request.getRequestURI());
        return error(HttpStatus.SERVICE_UNAVAILABLE,
                "The database is unavailable; retry shortly", request, List.of());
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
        ApiErrorResponse body = new ApiErrorResponse(
                Instant.now(),
                status.value(),
                status.getReasonPhrase(),
                message,
                request.getRequestURI(),
                fieldErrors);
        return ResponseEntity.status(status).body(body);
    }
}
