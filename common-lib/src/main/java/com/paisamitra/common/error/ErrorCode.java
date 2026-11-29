package com.paisamitra.common.error;

/**
 * Stable, machine-readable error codes shared by all services.
 *
 * <p>Each service turns these into RFC 7807/9457 Problem Details: {@code status} and {@code title}
 * come from here, and {@code code} is the enum name. Clients (web/mobile) branch on {@code code},
 * never on the human-readable {@code detail}, so wording can change without breaking apps.
 *
 * <p>The HTTP status is a plain int to keep common-lib free of any Spring dependency.
 */
public enum ErrorCode {

    // ---- generic ----
    VALIDATION_FAILED(400, "Validation failed"),
    MALFORMED_REQUEST(400, "Malformed request"),
    UNAUTHENTICATED(401, "Authentication required"),
    ACCESS_DENIED(403, "Access denied"),
    NOT_FOUND(404, "Not found"),
    METHOD_NOT_ALLOWED(405, "Method not allowed"),
    INTERNAL_ERROR(500, "Internal error"),

    // ---- gateway ----
    RATE_LIMITED(429, "Too many requests"),
    UPSTREAM_UNAVAILABLE(503, "Service unavailable"),
    UPSTREAM_TIMEOUT(504, "Service timed out"),

    // ---- auth / accounts ----
    INVALID_CREDENTIALS(401, "Invalid credentials"),
    INVALID_REFRESH_TOKEN(401, "Invalid refresh token"),
    INVALID_INTERNAL_TOKEN(401, "Invalid internal token"),
    ACCOUNT_SUSPENDED(403, "Account suspended"),
    ACCOUNT_LOCKED(423, "Account locked"),
    MPIN_BLOCKED(423, "MPIN blocked"),
    WEAK_MPIN(400, "Weak MPIN"),
    LOGIN_ID_TAKEN(409, "Login ID already registered"),

    // ---- agents / customers / KYC ----
    AGENT_NOT_FOUND(404, "Agent not found"),
    CUSTOMER_NOT_FOUND(404, "Customer not found"),
    LOOKUP_RATE_LIMITED(429, "Too many lookups"),
    ALREADY_FULL_KYC(409, "Customer already has full KYC"),
    BIOMETRIC_MISMATCH(422, "Biometric verification failed"),

    // ---- ledger / transactions ----
    INSUFFICIENT_FLOAT(422, "Insufficient agent float"),
    INSUFFICIENT_BALANCE(422, "Insufficient wallet balance"),
    KYC_LIMIT_EXCEEDED(422, "KYC limit exceeded"),
    CASH_OUT_REQUIRES_FULL_KYC(422, "Cash-out requires full KYC"),
    TXN_NOT_FOUND(404, "Transaction not found"),
    TXN_INVALID_STATE(409, "Transaction is not in a valid state for this action"),
    CONCURRENT_UPDATE(409, "Concurrent update, please retry"),
    IDENTITY_UNAVAILABLE(503, "Identity service unavailable"),

    // ---- billers ----
    BILLER_NOT_FOUND(404, "Biller not found"),
    INVALID_ACCOUNT_REF(422, "Invalid account / consumer number"),
    BILLER_SERVICE_UNAVAILABLE(503, "Biller service unavailable"),

    // ---- idempotency ----
    IDEMPOTENCY_KEY_REQUIRED(400, "Idempotency-Key header required"),
    IDEMPOTENCY_IN_PROGRESS(409, "Request with this Idempotency-Key is still in progress"),
    IDEMPOTENCY_KEY_REUSED(422, "Idempotency-Key reused with a different request"),

    // ---- OTP ----
    OTP_INVALID(422, "Invalid OTP"),
    OTP_ATTEMPTS_EXCEEDED(422, "Too many wrong OTP attempts"),
    OTP_ALREADY_USED(409, "OTP already used"),
    OTP_EXPIRED(410, "OTP expired"),
    OTP_NOT_FOUND(404, "OTP not found"),
    OTP_RESEND_TOO_SOON(429, "OTP requested too soon"),
    OTP_RATE_LIMITED(429, "Too many OTP requests");

    private final int httpStatus;
    private final String title;

    ErrorCode(int httpStatus, String title) {
        this.httpStatus = httpStatus;
        this.title = title;
    }

    public int httpStatus() {
        return httpStatus;
    }

    public String title() {
        return title;
    }
}
