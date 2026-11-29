package com.paisamitra.biller.strategy;

import com.paisamitra.common.error.ErrorCode;
import com.paisamitra.common.error.PaisaMitraException;
import com.paisamitra.common.events.BillerType;

/**
 * Strategy pattern: each biller type validates its account reference its own way. Catching a typo here, before
 * any money is blocked, beats a FAILED + reversal round-trip through the biller.
 */
public interface BillerValidationStrategy {

    BillerType type();

    void validate(String accountRef);

    default PaisaMitraException invalid(String what) {
        return new PaisaMitraException(ErrorCode.INVALID_ACCOUNT_REF, what);
    }
}
