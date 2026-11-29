package com.paisamitra.identity.auth;

import com.paisamitra.common.error.ErrorCode;
import com.paisamitra.common.error.PaisaMitraException;
import com.paisamitra.common.security.Role;
import com.paisamitra.identity.account.UserAccountRepository;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** The logged-in user's own profile (any role). */
@RestController
public class MeController {

    private final UserAccountRepository accounts;

    public MeController(UserAccountRepository accounts) {
        this.accounts = accounts;
    }

    @GetMapping("/api/v1/me")
    public MeResponse me(@AuthenticationPrincipal Jwt jwt) {
        return accounts.findById(UUID.fromString(jwt.getSubject()))
                .map(a -> new MeResponse(a.getId(), a.getRole(), a.getFullName(), a.getLoginId(), a.getPhone()))
                .orElseThrow(() -> new PaisaMitraException(ErrorCode.NOT_FOUND, "Account not found"));
    }

    public record MeResponse(UUID id, Role role, String fullName, String loginId, String phone) {
    }
}
