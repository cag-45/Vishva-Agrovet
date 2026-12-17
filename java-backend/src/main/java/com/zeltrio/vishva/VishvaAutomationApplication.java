package com.zeltrio.vishva;

import com.zeltrio.vishva.config.VishvaProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
@EnableConfigurationProperties(VishvaProperties.class)
public class VishvaAutomationApplication {

    public static void main(String[] args) {
        SpringApplication.run(VishvaAutomationApplication.class, args);
    }
}
