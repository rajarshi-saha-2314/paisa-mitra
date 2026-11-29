package com.paisamitra.common.web;

import com.paisamitra.common.error.ErrorCode;
import com.paisamitra.common.error.PaisaMitraException;
import com.paisamitra.common.web.error.GlobalExceptionHandler;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The one error format every service shares (review change 10: RFC 7807 Problem Details everywhere). */
class GlobalExceptionHandlerTest {

    @RestController
    static class TestController {
        @GetMapping("/otp")
        void otp() {
            throw new PaisaMitraException(ErrorCode.OTP_INVALID, "The OTP is incorrect", Map.of("attemptsRemaining", 2));
        }

        @GetMapping("/busy")
        void busy() {
            throw new PaisaMitraException(ErrorCode.IDEMPOTENCY_IN_PROGRESS, "still running");
        }

        @GetMapping("/boom")
        void boom() {
            throw new IllegalStateException("db password is hunter2");
        }

        @PostMapping("/body")
        void body(@Valid @RequestBody Body body) {
        }

        record Body(@NotBlank String name) {
        }
    }

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new TestController())
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    void businessErrorsBecomeProblemDetailsWithCodeAndExtras() throws Exception {
        mvc.perform(get("/otp")).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.status").value(422))
                .andExpect(jsonPath("$.title").value("Invalid OTP"))
                .andExpect(jsonPath("$.detail").value("The OTP is incorrect"))
                .andExpect(jsonPath("$.code").value("OTP_INVALID"))
                .andExpect(jsonPath("$.attemptsRemaining").value(2));
    }

    @Test
    void retryableConflictsCarryRetryAfter() throws Exception {
        mvc.perform(get("/busy")).andExpect(status().isConflict()).andExpect(header().string("Retry-After", "1"));
    }

    @Test
    void unexpectedErrorsNeverLeakInternals() throws Exception {
        mvc.perform(get("/boom")).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("hunter2"))));
    }

    @Test
    void validationAndMalformedBodiesAreProblemDetailsToo() throws Exception {
        mvc.perform(post("/body").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("name"));
        mvc.perform(post("/body").contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }
}
