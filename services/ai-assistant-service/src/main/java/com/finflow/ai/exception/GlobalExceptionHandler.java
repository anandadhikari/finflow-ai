package com.finflow.ai.exception;

import com.finflow.ai.facts.ExceptionFactsNotFoundException;
import com.finflow.ai.facts.ExceptionFactsUnavailableException;
import com.finflow.ai.knowledge.DuplicateKnowledgeDocumentException;
import com.finflow.ai.knowledge.InvalidKnowledgeDocumentException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

import java.time.Instant;
import java.util.List;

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

    @ExceptionHandler(InvalidKnowledgeDocumentException.class)
    ResponseEntity<ApiErrorResponse> handleInvalidDocument(InvalidKnowledgeDocumentException exception,
                                                           HttpServletRequest request) {
        List<ApiErrorResponse.FieldViolation> violations = exception.getProblems().stream()
                .map(problem -> new ApiErrorResponse.FieldViolation("file", problem))
                .toList();
        return error(HttpStatus.BAD_REQUEST, exception.getMessage(), request, violations);
    }

    @ExceptionHandler(DuplicateKnowledgeDocumentException.class)
    ResponseEntity<ApiErrorResponse> handleDuplicate(DuplicateKnowledgeDocumentException exception,
                                                      HttpServletRequest request) {
        return error(HttpStatus.CONFLICT, exception.getMessage(), request, List.of());
    }

    @ExceptionHandler(AiUnavailableException.class)
    ResponseEntity<ApiErrorResponse> handleAiUnavailable(AiUnavailableException exception,
                                                          HttpServletRequest request) {
        log.warn("AI dependency unavailable while handling {}", request.getRequestURI());
        return error(HttpStatus.SERVICE_UNAVAILABLE, exception.getMessage(), request, List.of());
    }

    @ExceptionHandler(ExceptionFactsUnavailableException.class)
    ResponseEntity<ApiErrorResponse> handleFactsUnavailable(ExceptionFactsUnavailableException exception,
                                                             HttpServletRequest request) {
        log.warn("Reconciliation facts unavailable while handling {}", request.getRequestURI());
        return error(HttpStatus.BAD_GATEWAY,
                "Exception facts could not be loaded; no investigation was attempted", request, List.of());
    }

    @ExceptionHandler({ExceptionFactsNotFoundException.class, InvestigationNotFoundException.class})
    ResponseEntity<ApiErrorResponse> handleNotFound(RuntimeException exception, HttpServletRequest request) {
        return error(HttpStatus.NOT_FOUND, exception.getMessage(), request, List.of());
    }

    @ExceptionHandler(MissingServletRequestPartException.class)
    ResponseEntity<ApiErrorResponse> handleMissingPart(MissingServletRequestPartException exception,
                                                       HttpServletRequest request) {
        return error(HttpStatus.BAD_REQUEST,
                "Required part '%s' is missing".formatted(exception.getRequestPartName()), request, List.of());
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<ApiErrorResponse> handleTooLarge(MaxUploadSizeExceededException exception,
                                                    HttpServletRequest request) {
        return error(HttpStatus.PAYLOAD_TOO_LARGE, "The document is too large", request, List.of());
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
        return ResponseEntity.status(status).body(new ApiErrorResponse(
                Instant.now(),
                status.value(),
                status.getReasonPhrase(),
                message,
                request.getRequestURI(),
                fieldErrors));
    }
}
