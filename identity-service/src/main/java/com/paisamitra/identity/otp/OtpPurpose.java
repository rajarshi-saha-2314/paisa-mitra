package com.paisamitra.identity.otp;

public enum OtpPurpose {
    /** Customer consent for an agent cash-out; bound to the transaction reference and amount. */
    CASH_OUT,
    /** Customer sets or resets their own MPIN for the mobile app. */
    MPIN_SETUP
}
