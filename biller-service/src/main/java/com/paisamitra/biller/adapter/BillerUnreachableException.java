package com.paisamitra.biller.adapter;

/**
 * The payment request PROVABLY never reached the biller (connection refused, connect timeout, 503 before
 * acceptance, circuit breaker open). Only this kind of failure may be retried, because a retry can't double-pay.
 */
public class BillerUnreachableException extends RuntimeException {

    public BillerUnreachableException(String message, Throwable cause) {
        super(message, cause);
    }
}
