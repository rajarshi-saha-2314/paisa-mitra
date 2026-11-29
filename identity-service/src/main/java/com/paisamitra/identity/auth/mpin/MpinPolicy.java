package com.paisamitra.identity.auth.mpin;

import com.paisamitra.common.error.ErrorCode;
import com.paisamitra.common.error.PaisaMitraException;
import org.springframework.stereotype.Component;

/**
 * Rejects MPINs that are short or easy to guess. A handful of patterns (0000, 1234, ...) account for a large
 * share of real-world PINs, so blocking them matters more than the length itself.
 */
@Component
public class MpinPolicy {

    public void validate(String mpin, String phone) {
        if (mpin == null || !mpin.matches("\\d{4,6}")) {
            throw weak("MPIN must be 4 to 6 digits");
        }
        if (mpin.chars().distinct().count() == 1) {
            throw weak("MPIN can't be a single repeated digit");
        }
        if (isStraightRun(mpin)) {
            throw weak("MPIN can't be a straight sequence like 1234 or 4321");
        }
        if (phone != null && phone.endsWith(mpin)) {
            throw weak("MPIN can't be the last digits of your phone number");
        }
    }

    /** 1234, 3456, 98765, ...: every digit is exactly +1 (or exactly -1) from the previous one. */
    private static boolean isStraightRun(String digits) {
        int step = digits.charAt(1) - digits.charAt(0);
        if (step != 1 && step != -1) {
            return false;
        }
        for (int i = 2; i < digits.length(); i++) {
            if (digits.charAt(i) - digits.charAt(i - 1) != step) {
                return false;
            }
        }
        return true;
    }

    private static PaisaMitraException weak(String detail) {
        return new PaisaMitraException(ErrorCode.WEAK_MPIN, detail);
    }
}
