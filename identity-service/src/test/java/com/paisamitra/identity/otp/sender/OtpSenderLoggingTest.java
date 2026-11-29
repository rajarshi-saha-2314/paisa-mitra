package com.paisamitra.identity.otp.sender;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Profile;

import static org.assertj.core.api.Assertions.assertThat;

/** Review change 5: OTP codes may appear in logs ONLY under the dev profile. */
@ExtendWith(OutputCaptureExtension.class)
class OtpSenderLoggingTest {

    private static final String SMS = "PaisaMitra: OTP 482913 to WITHDRAW Rs 500.00";

    @Test
    void devSenderLogsTheOtpAndIsBoundToTheDevProfileOnly(CapturedOutput output) {
        new DevLoggingOtpSender().send("+919812345678", SMS);
        assertThat(output).contains("482913");
        assertThat(DevLoggingOtpSender.class.getAnnotation(Profile.class).value()).containsExactly("dev");
    }

    @Test
    void nonDevSenderNeverLogsTheOtpOrFullPhone(CapturedOutput output) {
        new WithheldOtpSender().send("+919812345678", SMS);
        assertThat(output).doesNotContain("482913").doesNotContain("9812345678").contains("+91******5678");
        assertThat(WithheldOtpSender.class.getAnnotation(Profile.class).value()).containsExactly("!dev");
    }
}
