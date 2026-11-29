package com.paisamitra.ledger.idempotency;

import java.util.Map;

/**
 * What Redis remembers about one Idempotency-Key.
 *
 * @param fingerprint SHA-256 of method + path + body: the same key with a different request is rejected
 */
public record IdempotencyRecord(
        State state,
        String fingerprint,
        Integer status,
        String body,
        String errorCode,
        String errorDetail,
        Map<String, Object> errorProperties) {

    public enum State { IN_PROGRESS, COMPLETED, FAILED }

    static IdempotencyRecord inProgress(String fingerprint) {
        return new IdempotencyRecord(State.IN_PROGRESS, fingerprint, null, null, null, null, null);
    }

    static IdempotencyRecord completed(String fingerprint, int status, String body) {
        return new IdempotencyRecord(State.COMPLETED, fingerprint, status, body, null, null, null);
    }

    static IdempotencyRecord failed(String fingerprint, String code, String detail, Map<String, Object> props) {
        return new IdempotencyRecord(State.FAILED, fingerprint, null, null, code, detail, props);
    }
}
