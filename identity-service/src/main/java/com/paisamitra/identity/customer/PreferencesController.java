package com.paisamitra.identity.customer;

import com.paisamitra.common.error.ErrorCode;
import com.paisamitra.common.error.PaisaMitraException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * The customer's own preferences (mobile app). Today only the language of their SMS receipts, which
 * notification-service reads via the internal contact endpoint. CUSTOMER role only (SecurityConfig).
 * PUT is a full replacement, so replaying it (the app's offline queue may) is harmless.
 */
@RestController
@RequestMapping("/api/v1/me/preferences")
public class PreferencesController {

    private final CustomerProfileRepository profiles;

    public PreferencesController(CustomerProfileRepository profiles) {
        this.profiles = profiles;
    }

    public record Preferences(@NotNull Language preferredLanguage) {
    }

    @GetMapping
    @Transactional(readOnly = true)
    public Preferences get(@AuthenticationPrincipal Jwt jwt) {
        return new Preferences(profile(jwt).getPreferredLanguage());
    }

    @PutMapping
    @Transactional
    public Preferences put(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody Preferences request) {
        CustomerProfile profile = profile(jwt);
        profile.changePreferredLanguage(request.preferredLanguage());
        return new Preferences(profile.getPreferredLanguage());
    }

    private CustomerProfile profile(Jwt jwt) {
        return profiles.findById(UUID.fromString(jwt.getSubject()))
                .orElseThrow(() -> new PaisaMitraException(ErrorCode.CUSTOMER_NOT_FOUND, "Customer profile not found"));
    }
}
