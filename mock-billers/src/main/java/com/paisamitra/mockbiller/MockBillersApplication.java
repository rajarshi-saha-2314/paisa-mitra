package com.paisamitra.mockbiller;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Stands in for three real-world billers (an electricity board, a DTH operator, a telecom). Each speaks a
 * DIFFERENT API dialect, like real billers do, and can be made slow, flaky or ambiguous at runtime via /chaos.
 */
@SpringBootApplication
public class MockBillersApplication {

    public static void main(String[] args) {
        SpringApplication.run(MockBillersApplication.class, args);
    }
}
