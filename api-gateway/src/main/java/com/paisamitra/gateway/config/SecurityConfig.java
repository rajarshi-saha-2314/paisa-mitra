package com.paisamitra.gateway.config;

import com.paisamitra.common.security.JwtClaims;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.oauth2.server.resource.authentication.ReactiveJwtAuthenticationConverterAdapter;

import com.paisamitra.common.error.ErrorCode;
import com.paisamitra.gateway.error.ProblemWriter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.ServerAuthenticationEntryPoint;
import org.springframework.security.web.server.authorization.ServerAccessDeniedHandler;
import org.springframework.security.web.server.context.NoOpServerSecurityContextRepository;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsConfigurationSource;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;

import java.time.Duration;
import java.util.List;

/**
 * Edge authentication: verify the RS256 access token (identity's JWKS, issuer, expiry) and reject bad tokens
 * before they reach any service. Role-based authorisation stays in the services, which know their own rules.
 */
@Configuration
@EnableWebFluxSecurity
public class SecurityConfig {

    /** Identity's anonymous endpoints (login, refresh, logout, customer MPIN flows). */
    static final String[] PUBLIC_POST = {
            "/api/v1/auth/login", "/api/v1/auth/refresh", "/api/v1/auth/logout",
            "/api/v1/auth/customer/login", "/api/v1/auth/customer/mpin/otp", "/api/v1/auth/customer/mpin"
    };

    @Bean
    public SecurityWebFilterChain securityWebFilterChain(ServerHttpSecurity http, ProblemWriter problems) {
        ServerAuthenticationEntryPoint unauthenticated = (exchange, ex) ->
                problems.write(exchange, ErrorCode.UNAUTHENTICATED, "A valid access token is required");
        ServerAccessDeniedHandler denied = (exchange, ex) ->
                problems.write(exchange, ErrorCode.ACCESS_DENIED, "Access denied");

        return http
                .csrf(ServerHttpSecurity.CsrfSpec::disable)          // bearer tokens, no cookies: CSRF n/a
                .httpBasic(ServerHttpSecurity.HttpBasicSpec::disable)
                .formLogin(ServerHttpSecurity.FormLoginSpec::disable)
                .logout(ServerHttpSecurity.LogoutSpec::disable)
                .securityContextRepository(NoOpServerSecurityContextRepository.getInstance())   // stateless
                .cors(Customizer.withDefaults())
                .authorizeExchange(a -> a
                        .pathMatchers(HttpMethod.OPTIONS, "/**").permitAll()   // CORS preflight
                        .pathMatchers(HttpMethod.POST, PUBLIC_POST).permitAll()
                        .pathMatchers(HttpMethod.GET, "/.well-known/jwks.json", "/actuator/health", "/actuator/prometheus").permitAll()
                        // Demo chaos controls proxy to mock-billers, which has no auth: the edge is the only check.
                        .pathMatchers("/api/v1/ops/**").hasAnyRole("OPS", "ADMIN")
                        .anyExchange().authenticated())
                .oauth2ResourceServer(o -> o.jwt(j -> j.jwtAuthenticationConverter(roleConverter())).authenticationEntryPoint(unauthenticated))
                .exceptionHandling(e -> e.authenticationEntryPoint(unauthenticated).accessDeniedHandler(denied))
                .build();
    }

    /** The {@code role} claim becomes {@code ROLE_<role>} (used only by the edge rule for /api/v1/ops/**). */
    static ReactiveJwtAuthenticationConverterAdapter roleConverter() {
        JwtGrantedAuthoritiesConverter roles = new JwtGrantedAuthoritiesConverter();
        roles.setAuthoritiesClaimName(JwtClaims.ROLE);
        roles.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(roles);
        return new ReactiveJwtAuthenticationConverterAdapter(converter);
    }

    @Bean
    public ReactiveJwtDecoder reactiveJwtDecoder(GatewayProperties props) {
        NimbusReactiveJwtDecoder decoder = NimbusReactiveJwtDecoder
                .withJwkSetUri(props.identityUri() + "/.well-known/jwks.json").build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(props.jwtIssuer()));
        return decoder;
    }

    /** Browser apps (web dashboard on Vite/Vercel) may call the API; no cookies, so no credentials mode. */
    @Bean
    public CorsConfigurationSource corsConfigurationSource(GatewayProperties props) {
        CorsConfiguration cors = new CorsConfiguration();
        cors.setAllowedOrigins(props.corsAllowedOrigins());
        cors.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        // ngrok-skip-browser-warning: the free ngrok tier otherwise answers browser requests with an HTML warning page.
        cors.setAllowedHeaders(List.of("Authorization", "Content-Type", "Idempotency-Key", "ngrok-skip-browser-warning"));
        cors.setExposedHeaders(List.of("Location", "Retry-After", "Idempotent-Replayed"));
        cors.setAllowCredentials(false);
        cors.setMaxAge(Duration.ofHours(1));
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", cors);
        return source;
    }
}
