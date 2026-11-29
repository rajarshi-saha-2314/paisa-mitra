package com.paisamitra.identity.auth.token;

import com.paisamitra.common.error.ErrorCode;
import com.paisamitra.common.error.PaisaMitraException;
import com.paisamitra.identity.account.AccountStatus;
import com.paisamitra.identity.account.UserAccount;
import com.paisamitra.identity.account.UserAccountRepository;
import com.paisamitra.identity.auth.jwt.JwtService;
import com.paisamitra.identity.auth.jwt.JwtService.AccessToken;
import org.springframework.stereotype.Service;

/** Pairs a short-lived access token (JWT) with a long-lived, rotating refresh token. */
@Service
public class TokenService {

    private final JwtService jwtService;
    private final RefreshTokenService refreshTokens;
    private final UserAccountRepository accounts;

    public TokenService(JwtService jwtService, RefreshTokenService refreshTokens, UserAccountRepository accounts) {
        this.jwtService = jwtService;
        this.refreshTokens = refreshTokens;
        this.accounts = accounts;
    }

    public TokenResponse issueFor(UserAccount account) {
        return response(account, refreshTokens.startFamily(account.getId()));
    }

    public TokenResponse refresh(String refreshToken) {
        RefreshTokenService.Rotation rotation = refreshTokens.rotate(refreshToken);
        UserAccount account = accounts.findById(rotation.userId())
                .filter(a -> a.getStatus() == AccountStatus.ACTIVE)
                .orElse(null);
        if (account == null) {
            // Suspended/deleted since login: kill the session instead of handing out new tokens.
            refreshTokens.revokeFamily(rotation.newToken());
            throw new PaisaMitraException(ErrorCode.INVALID_REFRESH_TOKEN, "Refresh token is invalid or expired");
        }
        return response(account, rotation.newToken());
    }

    public void logout(String refreshToken) {
        refreshTokens.revokeFamily(refreshToken);
    }

    private TokenResponse response(UserAccount account, String refreshToken) {
        AccessToken access = jwtService.issue(account.getId(), account.getRole());
        return new TokenResponse(access.value(), "Bearer", access.expiresInSeconds(), refreshToken,
                refreshTokens.ttl().toSeconds(),
                new TokenResponse.UserSummary(account.getId(), account.getRole(), account.getFullName()));
    }
}
