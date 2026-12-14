package com.example.personal_management_app.note.realtime.config;

import com.example.personal_management_app.note.realtime.gateway.AblyGateway;
import com.example.personal_management_app.note.realtime.gateway.DefaultAblyGateway;

import tools.jackson.databind.ObjectMapper;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(AblyProperties.class)
public class AblyRealtimeConfig {

    @Bean
    public AblyGateway ablyGateway(AblyProperties properties, ObjectMapper objectMapper) {
        return new DefaultAblyGateway(properties, objectMapper);
    }
}
