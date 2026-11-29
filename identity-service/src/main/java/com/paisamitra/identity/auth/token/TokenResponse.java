package com.paisamitra.identity.auth.token;

import com.paisamitra.common.security.Role;

import java.util.UUID;

/** Login/refresh response. toString() hides both tokens so they can never leak into logs. */
public record TokenResponse(
        String accessToken,
        String tokenType,
        long expiresIn,
        String refreshToken,
        long refreshExpiresIn,
        UserSummary user) {

    public record UserSummary(UUID id, Role role, String fullName) {
    }

    @Override
    public String toString() {
        return "TokenResponse[accessToken=***, refreshToken=***, expiresIn=" + expiresIn + ", user=" + user + "]";
    }
}
