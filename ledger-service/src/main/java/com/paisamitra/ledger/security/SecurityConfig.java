package com.paisamitra.ledger.security;

import com.paisamitra.ledger.config.LedgerProperties;
import com.paisamitra.common.web.security.InternalTokenFilter;
import com.paisamitra.common.web.security.JwtRoles;
import com.paisamitra.common.web.security.ProblemDetailSecurityHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;

/**
 * ledger-service verifies identity-service's RS256 access tokens itself, using the public keys from identity's
 * JWKS endpoint (fetched lazily and cached). It holds no signing key, so it can verify but never mint tokens.
 * The gateway (Phase 3) also checks tokens; services re-checking is defence in depth.
 */
@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    /** settlement-service's batch postings: shared X-Internal-Token, never routed by the gateway. */
    @Bean
    @Order(1)
    public SecurityFilterChain internalChain(HttpSecurity http, LedgerProperties props,
                                             ProblemDetailSecurityHandler errors) throws Exception {
        http.securityMatcher("/internal/**")
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(new InternalTokenFilter(props.identity().internalApiToken()),
                        AnonymousAuthenticationFilter.class)
                .authorizeHttpRequests(a -> a.anyRequest().hasRole(InternalTokenFilter.INTERNAL_ROLE))
                .exceptionHandling(e -> e.authenticationEntryPoint(errors).accessDeniedHandler(errors));
        return http.build();
    }

    @Bean
    @Order(2)
    public SecurityFilterChain apiChain(HttpSecurity http, ProblemDetailSecurityHandler errors) throws Exception {
        http.csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(a -> a
                        .requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/prometheus").permitAll()
                        .requestMatchers("/error").permitAll()
                        // Role rules at URL level run BEFORE body validation: unauthorised callers get 403, not 400.
                        .requestMatchers(HttpMethod.POST, "/api/v1/ledger/float-topups").hasAnyRole("OPS", "ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/v1/ledger/cash-ins", "/api/v1/ledger/cash-outs",
                                "/api/v1/ledger/cash-outs/*/confirm", "/api/v1/ledger/bill-payments").hasRole("AGENT")
                        .requestMatchers(HttpMethod.GET, "/api/v1/ledger/agents/me/float", "/api/v1/ledger/agents/me/commission")
                                .hasRole("AGENT")
                        .requestMatchers(HttpMethod.GET, "/api/v1/ledger/customers/me/wallet").hasRole("CUSTOMER")
                        .anyRequest().authenticated())
                .oauth2ResourceServer(o -> o
                        .jwt(j -> j.jwtAuthenticationConverter(jwtAuthenticationConverter()))
                        .authenticationEntryPoint(errors)
                        .accessDeniedHandler(errors))
                .exceptionHandling(e -> e.authenticationEntryPoint(errors).accessDeniedHandler(errors));
        return http.build();
    }

    @Bean
    public JwtDecoder jwtDecoder(LedgerProperties props) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder
                .withJwkSetUri(props.identity().baseUrl() + "/.well-known/jwks.json").build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(props.identity().jwtIssuer()));
        return decoder;
    }

    @Bean
    public JwtAuthenticationConverter jwtAuthenticationConverter() {
        return JwtRoles.authenticationConverter();
    }
}
