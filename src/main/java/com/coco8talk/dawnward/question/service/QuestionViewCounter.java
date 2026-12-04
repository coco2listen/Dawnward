package com.coco8talk.dawnward.question.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * 将题目浏览量累计到 Redis，待定时任务同步。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class QuestionViewCounter {

    static final String KEY_PREFIX = "dawnward:question:view:delta:";

    private final StringRedisTemplate redis;

    public void increment(long questionId) {
        increment(questionId, 1);
    }

    void increment(long questionId, long delta) {
        try {
            redis.opsForValue().increment(KEY_PREFIX + questionId, delta);
        } catch (RuntimeException e) {
            log.error("累计题目浏览量失败，题目 ID={}，增量={}", questionId, delta, e);
        }
    }
}
