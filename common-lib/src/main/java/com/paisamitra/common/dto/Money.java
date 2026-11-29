package com.paisamitra.common.dto;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Helpers for money, which PaisaMitra ALWAYS represents as a {@code long} number of paise
 * (1 rupee = 100 paise).
 *
 * <p>Why not double? Binary floating point can't represent 0.10 exactly, so sums drift
 * (0.1 + 0.2 != 0.3). In a ledger that means journals that don't balance. Integers are exact.
 * {@link BigDecimal} appears only at the edges, to parse or format human-readable rupee strings.
 */
public final class Money {

    public static final long PAISE_PER_RUPEE = 100L;

    private Money() {
    }

    /** Converts whole rupees to paise, failing loudly on overflow instead of wrapping around. */
    public static long rupeesToPaise(long rupees) {
        return Math.multiplyExact(rupees, PAISE_PER_RUPEE);
    }

    /**
     * Parses a rupee amount like {@code "500"} or {@code "500.50"} into paise.
     * Rejects more than 2 decimal places rather than silently rounding someone's money.
     */
    public static long parseRupees(String rupees) {
        if (rupees == null || rupees.isBlank()) {
            throw new IllegalArgumentException("Amount is required");
        }
        BigDecimal value;
        try {
            value = new BigDecimal(rupees.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Not a valid amount: " + rupees, e);
        }
        if (value.scale() > 2 && value.stripTrailingZeros().scale() > 2) {
            throw new IllegalArgumentException("Amount has more than 2 decimal places: " + rupees);
        }
        // longValueExact throws if the value doesn't fit in a long, instead of truncating.
        return value.movePointRight(2).setScale(0, RoundingMode.UNNECESSARY).longValueExact();
    }

    /** Formats paise for display, e.g. {@code 50050 -> "Rs 500.50"} (ASCII-safe for SMS). */
    public static String formatRupees(long paise) {
        return "Rs " + toRupeeString(paise);
    }

    /** Plain rupee string with exactly two decimals, e.g. {@code -1234 -> "-12.34"}. */
    public static String toRupeeString(long paise) {
        return BigDecimal.valueOf(paise).movePointLeft(2).setScale(2, RoundingMode.UNNECESSARY).toPlainString();
    }

    /** Guards for amounts that must be strictly positive (every transaction amount). */
    public static long requirePositive(long paise, String fieldName) {
        if (paise <= 0) {
            throw new IllegalArgumentException(fieldName + " must be greater than 0 paise, was " + paise);
        }
        return paise;
    }
}
