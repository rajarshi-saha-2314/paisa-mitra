package com.paisamitra.common.error;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ErrorCodeTest {

    @Test
    void everyCodeMapsToAnErrorHttpStatusAndHasATitle() {
        assertThat(ErrorCode.values()).allSatisfy(code -> {
            assertThat(code.httpStatus()).isBetween(400, 599);
            assertThat(code.title()).isNotBlank();
        });
    }

    @Test
    void expiredAndAlreadyUsedOtpAreDistinguishable() {
        // Rajarshi's review change 9: clients must be able to tell these apart.
        assertThat(ErrorCode.OTP_EXPIRED.httpStatus()).isEqualTo(410);
        assertThat(ErrorCode.OTP_ALREADY_USED.httpStatus()).isEqualTo(409);
        assertThat(Arrays.stream(ErrorCode.values()).map(Enum::name)).doesNotHaveDuplicates();
    }

    @Test
    void exceptionCarriesCodeDetailAndImmutableProperties() {
        var ex = new PaisaMitraException(ErrorCode.OTP_INVALID, "Wrong OTP", Map.of("attemptsRemaining", 2));

        assertThat(ex.code()).isEqualTo(ErrorCode.OTP_INVALID);
        assertThat(ex.getMessage()).isEqualTo("Wrong OTP");
        assertThat(ex.properties()).containsEntry("attemptsRemaining", 2);
        assertThatThrownBy(() -> ex.properties().put("x", 1)).isInstanceOf(UnsupportedOperationException.class);
    }
}
