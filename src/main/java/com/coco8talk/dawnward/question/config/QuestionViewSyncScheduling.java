package com.coco8talk.dawnward.question.config;

import com.coco8talk.dawnward.question.service.QuestionViewSyncJob;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(prefix = "dawnward.question.view-sync", name = "enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
class QuestionViewSyncScheduling {

    private final QuestionViewSyncJob job;

    @Scheduled(fixedDelayString = "${dawnward.question.view-sync.fixed-delay:60s}")
    public void scheduledSync() {
        job.sync();
    }
}
