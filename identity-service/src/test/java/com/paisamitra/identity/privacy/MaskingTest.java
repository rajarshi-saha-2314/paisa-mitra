package com.paisamitra.identity.privacy;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MaskingTest {

    @Test
    void masksNamesPhonesAndAadhaar() {
        assertThat(Masking.maskName("Sita Devi")).isEqualTo("S*** D***");
        assertThat(Masking.maskName("  Ramesh   Kumar Yadav ")).isEqualTo("R*** K*** Y***");
        assertThat(Masking.maskPhone("+919812345678")).isEqualTo("+91******5678");
        assertThat(Masking.maskPhone("123")).isEqualTo("******");
        assertThat(Masking.maskAadhaar("1234")).isEqualTo("XXXX XXXX 1234");
        assertThat(Masking.maskAadhaar(null)).isNull();
    }
}
