package com.splitledger.ledger;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import java.time.ZoneId;
import java.util.TimeZone;

@SpringBootApplication
public class ExpenseLedgerServiceApplication {

    @Value("${app.timezone:Asia/Kolkata}")
    private String appTimezone;

    @PostConstruct
    public void initTimezone() {
        TimeZone.setDefault(TimeZone.getTimeZone(ZoneId.of(appTimezone)));
    }

    public static void main(String[] args) {
        SpringApplication.run(ExpenseLedgerServiceApplication.class, args);
    }
}
