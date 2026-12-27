package com.splitledger.gateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

import java.time.Clock;

@SpringBootApplication
public class ApiGatewayApplication {
    public static void main(String[] args) {
        SpringApplication.run(ApiGatewayApplication.class, args);
    }

    /**
     * Provides a UTC clock bean for deterministic, timezone-independent timestamps.
     */
    @Bean
    public Clock utcClock() {
        return Clock.systemUTC();
    }
}
