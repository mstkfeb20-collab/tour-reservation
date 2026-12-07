package com.example;

import com.example.domain.time.BusinessTime;
import java.util.TimeZone;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class Application {

    public static void main(String[] args) {
        TimeZone.setDefault(TimeZone.getTimeZone(BusinessTime.JST));
        SpringApplication.run(Application.class, args);
    }
}
