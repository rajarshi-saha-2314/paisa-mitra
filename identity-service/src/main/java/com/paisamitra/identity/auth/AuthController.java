package com.paisamitra.identity.auth;

import com.paisamitra.identity.auth.mpin.CustomerMpinService;
import com.paisamitra.identity.auth.token.TokenResponse;
import com.paisamitra.identity.auth.token.TokenService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    static final String INDIAN_MOBILE = "^\\+91[6-9][0-9]{9}$";
    static final String INDIAN_MOBILE_MESSAGE = "must be a valid Indian mobile number (+91XXXXXXXXXX)";

    private final AuthService authService;
    private final TokenService tokenService;
    private final CustomerMpinService mpinService;

    public AuthController(AuthService authService, TokenService tokenService, CustomerMpinService mpinService) {
        this.authService = authService;
        this.tokenService = tokenService;
        this.mpinService = mpinService;
    }

    @PostMapping("/login")
    public TokenResponse login(@Valid @RequestBody PasswordLoginRequest request) {
        return authService.loginWithPassword(request.loginId(), request.password());
    }

    @PostMapping("/customer/login")
    public TokenResponse customerLogin(@Valid @RequestBody MpinLoginRequest request) {
        return authService.loginWithMpin(request.phone(), request.mpin());
    }

    @PostMapping("/refresh")
    public TokenResponse refresh(@Valid @RequestBody RefreshRequest request) {
        return tokenService.refresh(request.refreshToken());
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(@Valid @RequestBody RefreshRequest request) {
        tokenService.logout(request.refreshToken());
    }

    @PostMapping("/customer/mpin/otp")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Map<String, String> requestMpinOtp(@Valid @RequestBody MpinOtpRequest request) {
        mpinService.requestOtp(request.phone());
        return Map.of("message", "If this number is registered, an OTP has been sent.");
    }

    @PostMapping("/customer/mpin")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void setMpin(@Valid @RequestBody SetMpinRequest request) {
        mpinService.setMpin(request.phone(), request.otp(), request.newMpin());
    }

    // ---- request bodies (toString overridden wherever a secret is carried) ----

    public record PasswordLoginRequest(@NotBlank @Size(max = 64) String loginId,
                                       @NotBlank @Size(max = 72) String password) {
        @Override
        public String toString() {
            return "PasswordLoginRequest[loginId=" + loginId + ", password=***]";
        }
    }

    public record MpinLoginRequest(@NotBlank @Pattern(regexp = INDIAN_MOBILE, message = INDIAN_MOBILE_MESSAGE) String phone,
                                   @NotBlank @Pattern(regexp = "\\d{4,6}", message = "must be 4 to 6 digits") String mpin) {
        @Override
        public String toString() {
            return "MpinLoginRequest[phone=" + phone + ", mpin=***]";
        }
    }

    public record RefreshRequest(@NotBlank @Size(max = 128) String refreshToken) {
        @Override
        public String toString() {
            return "RefreshRequest[refreshToken=***]";
        }
    }

    public record MpinOtpRequest(@NotBlank @Pattern(regexp = INDIAN_MOBILE, message = INDIAN_MOBILE_MESSAGE) String phone) {
    }

    public record SetMpinRequest(@NotBlank @Pattern(regexp = INDIAN_MOBILE, message = INDIAN_MOBILE_MESSAGE) String phone,
                                 @NotBlank @Pattern(regexp = "\\d{6}", message = "must be 6 digits") String otp,
                                 @NotBlank String newMpin) {   // format checked by MpinPolicy -> WEAK_MPIN
        @Override
        public String toString() {
            return "SetMpinRequest[phone=" + phone + ", otp=***, newMpin=***]";
        }
    }
}
