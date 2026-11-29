package com.paisamitra.ledger.it;

import com.paisamitra.common.error.ErrorCode;
import com.paisamitra.common.error.PaisaMitraException;
import com.paisamitra.common.events.BillerType;
import com.paisamitra.ledger.client.BillerClient;

import java.util.Map;

/** In-memory stand-in for biller-service's catalogue and account validation (real ones: biller-service tests). */
public class FakeBillerClient implements BillerClient {

    private static final Map<String, BillerInfo> BILLERS = Map.of(
            "BSES_DELHI", new BillerInfo("BSES_DELHI", "BSES Rajdhani Power", BillerType.ELECTRICITY, true),
            "TATA_PLAY", new BillerInfo("TATA_PLAY", "Tata Play DTH", BillerType.DTH, true),
            "JIO_PREPAID", new BillerInfo("JIO_PREPAID", "Jio Prepaid", BillerType.RECHARGE, true));

    @Override
    public BillerInfo biller(String billerCode) {
        BillerInfo b = BILLERS.get(billerCode);
        if (b == null) {
            throw new PaisaMitraException(ErrorCode.BILLER_NOT_FOUND, "Unknown biller");
        }
        return b;
    }

    @Override
    public void validateAccount(String billerCode, String accountRef) {
        if (biller(billerCode).type() == BillerType.ELECTRICITY && !accountRef.matches("\\d{10,12}")) {
            throw new PaisaMitraException(ErrorCode.INVALID_ACCOUNT_REF, "Electricity consumer number must be 10 to 12 digits");
        }
    }
}
