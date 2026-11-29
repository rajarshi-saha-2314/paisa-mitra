package com.paisamitra.common.web;

import com.paisamitra.common.web.error.GlobalExceptionHandler;
import com.paisamitra.common.web.security.ProblemDetailSecurityHandler;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * Gives every servlet-based PaisaMitra service the same error format (RFC 7807 Problem Details + {@code code})
 * just by depending on common-web. Registered through
 * META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports, so services don't need
 * to component-scan this package.
 */
// Must run BEFORE Boot's WebMvcAutoConfiguration: Boot registers its own ProblemDetailsExceptionHandler only when
// no ResponseEntityExceptionHandler bean exists yet. Registered later, both would exist and Boot's would win.
@AutoConfiguration(beforeName = "org.springframework.boot.webmvc.autoconfigure.WebMvcAutoConfiguration")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class CommonWebAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public GlobalExceptionHandler globalExceptionHandler() {
        return new GlobalExceptionHandler();
    }

    @Bean
    @ConditionalOnMissingBean
    public ProblemDetailSecurityHandler problemDetailSecurityHandler(
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolver) {
        return new ProblemDetailSecurityHandler(resolver);
    }
}
