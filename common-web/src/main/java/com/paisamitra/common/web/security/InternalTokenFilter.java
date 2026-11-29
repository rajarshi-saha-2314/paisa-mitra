package com.paisamitra.common.web.security;

import com.paisamitra.common.security.InternalApi;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;

/**
 * Authenticates service-to-service calls on {@code /internal/**} with a shared secret header.
 *
 * <p>Defence in depth: the api-gateway never routes {@code /internal/**} (it denies it explicitly), so
 * these endpoints are unreachable from the internet; the token additionally stops anything else on the
 * Docker network from calling them.
 */
public class InternalTokenFilter extends OncePerRequestFilter {

    public static final String INTERNAL_ROLE = "INTERNAL_SERVICE";

    private final byte[] expectedToken;

    public InternalTokenFilter(String expectedToken) {
        this.expectedToken = expectedToken.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String presented = request.getHeader(InternalApi.TOKEN_HEADER);
        // MessageDigest.isEqual is constant-time: comparison time doesn't reveal how many leading bytes matched.
        if (presented != null && MessageDigest.isEqual(expectedToken, presented.getBytes(StandardCharsets.UTF_8))) {
            var auth = new UsernamePasswordAuthenticationToken("internal-service", null,
                    List.of(new SimpleGrantedAuthority("ROLE_" + INTERNAL_ROLE)));
            SecurityContextHolder.getContext().setAuthentication(auth);
        }
        // No/invalid token: stay unauthenticated; the authorization rule then answers 401.
        chain.doFilter(request, response);
    }
}
