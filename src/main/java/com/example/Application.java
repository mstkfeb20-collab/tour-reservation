package com.example;

import com.example.domain.time.BusinessTime;
import java.util.TimeZone;
import org.springframework.boot.ExitCodeGenerator;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.ConfigurableApplicationContext;

@SpringBootApplication
public class Application {

    public static void main(String[] args) {
        TimeZone.setDefault(TimeZone.getTimeZone(BusinessTime.JST));
        ConfigurableApplicationContext context = SpringApplication.run(Application.class, args);
        if (context.getBeanNamesForType(ExitCodeGenerator.class).length > 0) {
            // バッチは終了コードでプロセスを終える（S-18-001/D-08013/1）
            System.exit(SpringApplication.exit(context));
        }
    }
}
