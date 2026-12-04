package com.coco8talk.dawnward.common.cache;

import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

@Component
@Slf4j
public class QuestionCacheFence {

    private static final String FENCE_PREFIX = DetailCaches.PREFIX + "fence:question:";
    private static final Duration FENCE_TTL = Duration.ofSeconds(360);

    private final StringRedisTemplate redis;
    private final DetailCacheWrites writes;

    public QuestionCacheFence(StringRedisTemplate redis, DetailCacheWrites writes) {
        this.redis = redis;
        this.writes = writes;
    }

    /**
     * 在当前写事务提交前安装围栏。调用方应在访问控制变更成功后调用。
     */
    public void protect(long questionId) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
            || !TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("题目访问控制围栏需要活跃的写事务");
        }

        String id = Long.toString(questionId);
        String owner = UUID.randomUUID().toString();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            private boolean attemptingFence;

            @Override
            public void beforeCommit(boolean readOnly) {
                attemptingFence = true;
                writes.coordinate(DetailCaches.QUESTION, id, () -> {
                    Set<String> owners = fenceOwners(id);
                    owners.add(owner);
                    redis.opsForValue().set(FENCE_PREFIX + id, String.join(",", owners), FENCE_TTL);
                    writes.revokeFill(DetailCaches.QUESTION, id);
                    return null;
                });
            }

            @Override
            public void afterCommit() {
                try {
                    writes.coordinate(DetailCaches.QUESTION, id, () -> {
                        // 事务同步仍处于活跃状态，直接删除 Redis 键才能立即失效。
                        writes.deleteDetail(DetailCaches.QUESTION, id);
                        removeOwner(id, owner);
                        return null;
                    });
                } catch (RuntimeException e) {
                    log.error("提交后清理题目详情缓存和围栏失败，题目 ID {}", id, e);
                }
            }

            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK && attemptingFence) {
                    try {
                        writes.coordinate(DetailCaches.QUESTION, id, () -> {
                            removeOwner(id, owner);
                            return null;
                        });
                    } catch (RuntimeException e) {
                        log.error("回滚后清理题目详情缓存围栏失败，题目 ID {}", id, e);
                    }
                }
            }
        });
    }

    boolean isActive(String id) {
        return Boolean.TRUE.equals(redis.hasKey(FENCE_PREFIX + id));
    }

    private Set<String> fenceOwners(String id) {
        String current = redis.opsForValue().get(FENCE_PREFIX + id);
        return current == null ? new LinkedHashSet<>() : new LinkedHashSet<>(Arrays.asList(current.split(",")));
    }

    private void removeOwner(String id, String owner) {
        Set<String> owners = fenceOwners(id);
        if (!owners.remove(owner)) {
            return;
        }
        if (owners.isEmpty()) {
            redis.delete(FENCE_PREFIX + id);
        } else {
            redis.opsForValue().setIfPresent(FENCE_PREFIX + id, String.join(",", owners), FENCE_TTL);
        }
    }
}
