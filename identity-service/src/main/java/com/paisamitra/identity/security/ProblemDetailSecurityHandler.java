package com.paisamitra.identity.security;

import com.paisamitra.common.error.ErrorCode;
import com.paisamitra.common.error.PaisaMitraException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * 401/403 decisions made by the security filter chain happen BEFORE Spring MVC, so @RestControllerAdvice
 * never sees them. We hand them to MVC's exception resolver, which routes them to
 * {@code GlobalExceptionHandler}: one error format for the whole service, no hand-written JSON.
 */
@Component
public class ProblemDetailSecurityHandler implements AuthenticationEntryPoint, AccessDeniedHandler {

    private final HandlerExceptionResolver resolver;

    public ProblemDetailSecurityHandler(@Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolver) {
        this.resolver = resolver;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException authException) {
        boolean internal = request.getRequestURI().startsWith(request.getContextPath() + "/internal/");
        PaisaMitraException ex = internal
                ? new PaisaMitraException(ErrorCode.INVALID_INTERNAL_TOKEN, "Missing or invalid X-Internal-Token")
                : new PaisaMitraException(ErrorCode.UNAUTHENTICATED, "A valid access token is required");
        resolver.resolveException(request, response, null, ex);
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response,
                       AccessDeniedException accessDeniedException) {
        resolver.resolveException(request, response, null, accessDeniedException);
    }
}
