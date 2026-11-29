package com.paisamitra.identity.security;

import com.paisamitra.common.security.JwtClaims;
import com.paisamitra.identity.config.IdentityProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;

/**
 * Two filter chains:
 * <ol>
 *   <li>{@code /internal/**}: service-to-service only, authenticated by the X-Internal-Token header.</li>
 *   <li>everything else: public API, authenticated by our own RS256 access tokens (resource server).</li>
 * </ol>
 * Both are stateless (no HTTP session, so CSRF protection isn't needed: there is no cookie to ride on).
 * Per-endpoint role rules live next to the endpoints as {@code @PreAuthorize}.
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    static final String[] PUBLIC_POST_ENDPOINTS = {
            "/api/v1/auth/login",
            "/api/v1/auth/refresh",
            "/api/v1/auth/logout",
            "/api/v1/auth/customer/login",
            "/api/v1/auth/customer/mpin/otp",
            "/api/v1/auth/customer/mpin"
    };

    @Bean
    @Order(1)
    public SecurityFilterChain internalApiChain(HttpSecurity http, IdentityProperties props,
                                                ProblemDetailSecurityHandler errors) throws Exception {
        http.securityMatcher("/internal/**")
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(new InternalTokenFilter(props.internal().apiToken()), AnonymousAuthenticationFilter.class)
                .authorizeHttpRequests(a -> a.anyRequest().hasRole(InternalTokenFilter.INTERNAL_ROLE))
                .exceptionHandling(e -> e.authenticationEntryPoint(errors).accessDeniedHandler(errors));
        return http.build();
    }

    @Bean
    @Order(2)
    public SecurityFilterChain publicApiChain(HttpSecurity http, ProblemDetailSecurityHandler errors)
            throws Exception {
        http.csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a
                        .requestMatchers(HttpMethod.POST, PUBLIC_POST_ENDPOINTS).permitAll()
                        .requestMatchers(HttpMethod.GET, "/.well-known/jwks.json", "/actuator/health").permitAll()
                        // URL-level role rules run BEFORE body validation, so unauthorised callers get 403,
                        // never a 400 that reveals the endpoint's validation rules. @PreAuthorize stays as a 2nd layer.
                        .requestMatchers(HttpMethod.POST, "/api/v1/agents").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/v1/customers", "/api/v1/customers/*/kyc/biometric")
                        .hasRole("AGENT")
                        .requestMatchers("/error").permitAll()
                        .anyRequest().authenticated())
                .oauth2ResourceServer(o -> o
                        .jwt(j -> j.jwtAuthenticationConverter(jwtAuthenticationConverter()))
                        .authenticationEntryPoint(errors)
                        .accessDeniedHandler(errors))
                .exceptionHandling(e -> e.authenticationEntryPoint(errors).accessDeniedHandler(errors));
        return http.build();
    }

    /** Maps the JWT {@code role} claim (e.g. "AGENT") to the Spring authority "ROLE_AGENT". */
    @Bean
    public JwtAuthenticationConverter jwtAuthenticationConverter() {
        var authorities = new JwtGrantedAuthoritiesConverter();
        authorities.setAuthoritiesClaimName(JwtClaims.ROLE);
        authorities.setAuthorityPrefix("ROLE_");
        var converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(authorities);
        return converter;
    }

    /** BCrypt (cost 10): deliberately slow, salted hashing for passwords and MPINs. */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
