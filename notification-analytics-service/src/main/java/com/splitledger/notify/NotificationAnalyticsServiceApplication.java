package com.splitledger.notify;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.web.client.RestClient;

import java.time.ZoneId;
import java.util.TimeZone;

@SpringBootApplication
public class NotificationAnalyticsServiceApplication {

    @Value("${app.timezone:Asia/Kolkata}")
    private String appTimezone;

    @PostConstruct
    public void initTimezone() {
        TimeZone.setDefault(TimeZone.getTimeZone(ZoneId.of(appTimezone)));
    }

    @Bean
    public RestClient restClient() {
        return RestClient.create();
    }

    public static void main(String[] args) {
        SpringApplication.run(NotificationAnalyticsServiceApplication.class, args);
    }
}
