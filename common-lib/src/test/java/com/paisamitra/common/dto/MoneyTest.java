package com.paisamitra.common.dto;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MoneyTest {

    @ParameterizedTest
    @CsvSource({
            "500, 50000",
            "500.5, 50050",
            "500.50, 50050",
            "0.01, 1",
            "'  12.30 ', 1230",
            "500.500, 50050"   // trailing zeros beyond 2 places are harmless
    })
    void parsesRupeeStringsIntoExactPaise(String rupees, long expectedPaise) {
        assertThat(Money.parseRupees(rupees)).isEqualTo(expectedPaise);
    }

    @ParameterizedTest
    @ValueSource(strings = {"500.555", "0.001", "abc", "", "   "})
    void rejectsAmountsThatWouldNeedRoundingOrAreNotNumbers(String rupees) {
        assertThatThrownBy(() -> Money.parseRupees(rupees)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsAmountsTooLargeForALong() {
        assertThatThrownBy(() -> Money.parseRupees("999999999999999999999"))
                .isInstanceOf(ArithmeticException.class);
        assertThatThrownBy(() -> Money.rupeesToPaise(Long.MAX_VALUE / 10))
                .isInstanceOf(ArithmeticException.class);
    }

    @Test
    void formatsPaiseWithExactlyTwoDecimals() {
        assertThat(Money.formatRupees(50000)).isEqualTo("Rs 500.00");
        assertThat(Money.formatRupees(50050)).isEqualTo("Rs 500.50");
        assertThat(Money.formatRupees(1)).isEqualTo("Rs 0.01");
        assertThat(Money.toRupeeString(-1234)).isEqualTo("-12.34");
    }

    @Test
    void integerPaiseAvoidTheFloatingPointDrift() {
        // The reason Money exists: 0.1 + 0.2 != 0.3 in double, but 10 + 20 == 30 in paise.
        assertThat(0.1 + 0.2).isNotEqualTo(0.3);
        assertThat(Money.parseRupees("0.1") + Money.parseRupees("0.2")).isEqualTo(Money.parseRupees("0.3"));
    }

    @Test
    void requirePositiveRejectsZeroAndNegative() {
        assertThat(Money.requirePositive(1, "amountPaise")).isEqualTo(1);
        assertThatThrownBy(() -> Money.requirePositive(0, "amountPaise"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("amountPaise");
        assertThatThrownBy(() -> Money.requirePositive(-5, "amountPaise"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
