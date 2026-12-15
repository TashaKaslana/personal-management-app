package com.example.personal_management_app.media.core.infrastructure.config;

import com.example.personal_management_app.core.services.SchedulerService;
import com.example.personal_management_app.media.core.scheduling.MediaCleanupJob;
import org.quartz.JobDetail;
import org.quartz.Trigger;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

@Configuration
@ConditionalOnProperty(name = "app.storage.cleanup.enabled", havingValue = "true", matchIfMissing = true)
public class MediaCleanupQuartzConfig {

    @Bean
    JobDetail mediaCleanupJob() {
        return SchedulerService.recurringJob("media", "orphan-cleanup", MediaCleanupJob.class);
    }

    @Bean
    Trigger mediaCleanupTrigger(@Qualifier("mediaCleanupJob") JobDetail job,
                                @Value("${app.storage.cleanup.interval:6h}") Duration interval) {
        return SchedulerService.recurringTrigger(job, interval);
    }
}
