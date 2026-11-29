package com.paisamitra.biller;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling   // reconciliation poller
public class BillerApplication {

    public static void main(String[] args) {
        SpringApplication.run(BillerApplication.class, args);
    }
}
