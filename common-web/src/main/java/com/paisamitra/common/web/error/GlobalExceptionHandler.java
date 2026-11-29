package com.paisamitra.common.web.error;

import com.paisamitra.common.error.ErrorCode;
import com.paisamitra.common.error.PaisaMitraException;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.util.List;
import java.util.Map;

/**
 * Turns every error into an RFC 7807 Problem Details body with a stable {@code code} field.
 *
 * <p>Extending {@link ResponseEntityExceptionHandler} gives Problem Details for all of Spring MVC's
 * own exceptions (bad JSON, 404, 405, ...); we only add our {@code code} to them.
 * Security failures from the filter chain are routed here too (see {@code ProblemDetailSecurityHandler}),
 * so there is exactly one error format.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(PaisaMitraException.class)
    public ResponseEntity<ProblemDetail> handleBusiness(PaisaMitraException ex) {
        ResponseEntity<ProblemDetail> response = problem(ex.code(), ex.getMessage(), ex.properties());
        if (ex.code() == ErrorCode.IDEMPOTENCY_IN_PROGRESS || ex.code() == ErrorCode.CONCURRENT_UPDATE) {
            // Tell clients when to retry (with the SAME Idempotency-Key).
            return ResponseEntity.status(response.getStatusCode()).header(HttpHeaders.RETRY_AFTER, "1")
                    .body(response.getBody());
        }
        return response;
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ProblemDetail> handleAccessDenied(AccessDeniedException ex) {
        return problem(ErrorCode.ACCESS_DENIED, "You are not allowed to perform this action", Map.of());
    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ProblemDetail> handleAuthentication(AuthenticationException ex) {
        return problem(ErrorCode.UNAUTHENTICATED, "A valid access token is required", Map.of());
    }

    /** @Validated query/path parameters, e.g. {@code ?phone=} with a bad format. */
    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ProblemDetail> handleConstraintViolation(ConstraintViolationException ex) {
        List<Map<String, String>> errors = ex.getConstraintViolations().stream()
                .map(v -> Map.of("field", lastPathNode(v.getPropertyPath().toString()), "message", v.getMessage()))
                .toList();
        return problem(ErrorCode.VALIDATION_FAILED, "Request validation failed", Map.of("errors", errors));
    }

    /** Last resort: log the real cause, return a generic 500 (never leak internals to clients). */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handleUnexpected(Exception ex) {
        log.error("Unhandled exception", ex);
        return problem(ErrorCode.INTERNAL_ERROR, "Something went wrong. Please try again.", Map.of());
    }

    /** Invalid @Valid request bodies: list every failing field. */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
                                                                  HttpHeaders headers, HttpStatusCode status,
                                                                  WebRequest request) {
        List<Map<String, String>> errors = ex.getBindingResult().getFieldErrors().stream()
                .map(fe -> Map.of("field", fe.getField(),
                        "message", fe.getDefaultMessage() == null ? "invalid" : fe.getDefaultMessage()))
                .toList();
        return ResponseEntity.status(ErrorCode.VALIDATION_FAILED.httpStatus())
                .body(build(ErrorCode.VALIDATION_FAILED, "Request validation failed", Map.of("errors", errors)));
    }

    /** Method-level validation on controller parameters (Spring 6.1+). */
    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(HandlerMethodValidationException ex,
                                                                            HttpHeaders headers,
                                                                            HttpStatusCode status,
                                                                            WebRequest request) {
        List<Map<String, String>> errors = ex.getParameterValidationResults().stream()
                .flatMap(r -> r.getResolvableErrors().stream().map(e -> Map.of(
                        "field", r.getMethodParameter().getParameterName() == null
                                ? "parameter" : r.getMethodParameter().getParameterName(),
                        "message", e.getDefaultMessage() == null ? "invalid" : e.getDefaultMessage())))
                .toList();
        return ResponseEntity.status(ErrorCode.VALIDATION_FAILED.httpStatus())
                .body(build(ErrorCode.VALIDATION_FAILED, "Request validation failed", Map.of("errors", errors)));
    }

    /** Adds our {@code code} to the Problem Details Spring builds for its own exceptions. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
                                                             HttpStatusCode statusCode, WebRequest request) {
        ResponseEntity<Object> response = super.handleExceptionInternal(ex, body, headers, statusCode, request);
        if (response != null && response.getBody() instanceof ProblemDetail pd
                && (pd.getProperties() == null || !pd.getProperties().containsKey("code"))) {
            pd.setProperty("code", codeFor(statusCode).name());
        }
        return response;
    }

    private static ErrorCode codeFor(HttpStatusCode status) {
        return switch (status.value()) {
            case 400 -> ErrorCode.MALFORMED_REQUEST;
            case 401 -> ErrorCode.UNAUTHENTICATED;
            case 403 -> ErrorCode.ACCESS_DENIED;
            case 404 -> ErrorCode.NOT_FOUND;
            case 405 -> ErrorCode.METHOD_NOT_ALLOWED;
            default -> status.is4xxClientError() ? ErrorCode.MALFORMED_REQUEST : ErrorCode.INTERNAL_ERROR;
        };
    }

    private static ResponseEntity<ProblemDetail> problem(ErrorCode code, String detail, Map<String, Object> props) {
        return ResponseEntity.status(code.httpStatus()).body(build(code, detail, props));
    }

    private static ProblemDetail build(ErrorCode code, String detail, Map<String, Object> props) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(HttpStatusCode.valueOf(code.httpStatus()), detail);
        pd.setTitle(code.title());
        pd.setProperty("code", code.name());
        props.forEach(pd::setProperty);
        return pd;
    }

    private static String lastPathNode(String path) {
        int dot = path.lastIndexOf('.');
        return dot >= 0 ? path.substring(dot + 1) : path;
    }
}
