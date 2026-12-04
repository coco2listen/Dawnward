package com.coco8talk.dawnward.common.cache;

import com.coco8talk.dawnward.common.exception.ErrorCode;
import com.coco8talk.dawnward.common.lock.DistributedLock;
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
import java.util.function.Supplier;

@Component
@Slf4j
public class QuestionCacheFence {

    private static final String FENCE_PREFIX = DetailCaches.PREFIX + "fence:question:";
    private static final String RESERVATION_PREFIX = DetailCaches.PREFIX + "fill:question:";
    private static final long WATCHDOG_LEASE = -1;
    private static final Duration FENCE_TTL = Duration.ofSeconds(360);
    private static final Duration RESERVATION_TTL = Duration.ofMillis(DetailRedisCacheManager.LOAD_LEASE_MILLIS);

    private final StringRedisTemplate redis;
    private final DistributedLock lock;

    public QuestionCacheFence(StringRedisTemplate redis, DistributedLock lock) {
        this.redis = redis;
        this.lock = lock;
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
                coordinate(id, () -> {
                    Set<String> owners = fenceOwners(id);
                    owners.add(owner);
                    redis.opsForValue().set(FENCE_PREFIX + id, String.join(",", owners), FENCE_TTL);
                    redis.delete(RESERVATION_PREFIX + id);
                    return null;
                });
            }

            @Override
            public void afterCommit() {
                try {
                    coordinate(id, () -> {
                        // 事务同步仍处于活跃状态，直接删除 Redis 键才能立即失效。
                        redis.delete(DetailCaches.PREFIX + DetailCaches.QUESTION + ":" + id);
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
                        coordinate(id, () -> {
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

    String reserveFill(String id) {
        return coordinate(id, () -> {
            if (isActive(id)) {
                return null;
            }
            String reservation = UUID.randomUUID().toString();
            redis.opsForValue().set(RESERVATION_PREFIX + id, reservation, RESERVATION_TTL);
            return reservation;
        });
    }

    boolean publishFill(String id, String reservation, Runnable publish) {
        return coordinate(id, () -> {
            if (isActive(id) || !reservation.equals(redis.opsForValue().get(RESERVATION_PREFIX + id))) {
                return false;
            }
            publish.run();
            return true;
        });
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

    private <T> T coordinate(String id, Supplier<T> action) {
        // 仅在 Redis 操作期间持锁并使用 Redisson 自动续约，数据库回源期间允许写事务撤回回填资格。
        return lock.runExclusive("lock:cache:fence:question:" + id,
            DetailRedisCacheManager.LOAD_WAIT_MILLIS, WATCHDOG_LEASE, ErrorCode.TOO_MANY_REQUESTS, action);
    }
}
