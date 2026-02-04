package com.fortress;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class FortressApplication {

    public static void main(String[] args) {
        SpringApplication.run(FortressApplication.class, args);
    }
}
