package com.paisamitra.ledger.client;

import com.paisamitra.common.events.BillerType;

/** What ledger needs from biller-service before blocking funds: does the biller exist, is the account number valid. */
public interface BillerClient {

    BillerInfo biller(String billerCode);

    /** Throws INVALID_ACCOUNT_REF (422) if the consumer/subscriber/mobile number is malformed for this biller. */
    void validateAccount(String billerCode, String accountRef);

    record BillerInfo(String code, String name, BillerType type, boolean active) {
    }
}
