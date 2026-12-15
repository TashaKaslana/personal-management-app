package com.example.personal_management_app.media.core.scheduling;

import com.example.personal_management_app.media.core.service.MediaCleanupService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;

@Slf4j
@DisallowConcurrentExecution
@RequiredArgsConstructor
public class MediaCleanupJob implements Job {

    private final MediaCleanupService cleanupService;

    @Override
    public void execute(JobExecutionContext context) {
        try {
            cleanupService.cleanupExpiredAndOrphaned();
        } catch (RuntimeException ex) {
            log.warn("Media cleanup job failed: {}", ex.getMessage());
        }
    }
}
