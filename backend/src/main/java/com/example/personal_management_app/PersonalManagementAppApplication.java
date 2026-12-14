package com.example.personal_management_app;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class PersonalManagementAppApplication {

    public static void main(String[] args) {
        SpringApplication.run(PersonalManagementAppApplication.class, args);
    }

}
