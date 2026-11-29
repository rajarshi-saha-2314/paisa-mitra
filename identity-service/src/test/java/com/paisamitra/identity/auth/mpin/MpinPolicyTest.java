package com.paisamitra.identity.auth.mpin;

import com.paisamitra.common.error.ErrorCode;
import com.paisamitra.common.error.PaisaMitraException;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MpinPolicyTest {

    private static final String PHONE = "+919812345678";
    private final MpinPolicy policy = new MpinPolicy();

    @ParameterizedTest
    @ValueSource(strings = {"4829", "48291", "482913", "1357", "9020"})
    void acceptsReasonableMpins(String mpin) {
        assertThatCode(() -> policy.validate(mpin, PHONE)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"123", "1234567", "12a4", "", "0000", "111111", "1234", "3456", "123456",
            "4321", "98765", "654321", "5678", "345678"})
    void rejectsWeakOrMalformedMpins(String mpin) {
        assertThatThrownBy(() -> policy.validate(mpin, PHONE)).isInstanceOfSatisfying(PaisaMitraException.class,
                e -> assertThat(e.code()).isEqualTo(ErrorCode.WEAK_MPIN));
    }
}
