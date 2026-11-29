package com.paisamitra.identity.customer;

public enum MpinStatus {
    /** Onboarded by an agent; the customer hasn't set an MPIN yet. */
    NOT_SET,
    ACTIVE,
    /** 10 consecutive wrong MPINs: only an OTP-verified reset re-enables login. */
    BLOCKED
}
