package com.coco8talk.dawnward.common.cache;

import com.coco8talk.dawnward.common.exception.ErrorCode;
import com.coco8talk.dawnward.common.lock.DistributedLock;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

@Component
public class DetailCacheWrites {

    private static final long WATCHDOG_LEASE = -1;
    private static final Duration RESERVATION_TTL = Duration.ofMillis(DetailRedisCacheManager.LOAD_LEASE_MILLIS);

    private final StringRedisTemplate redis;
    private final DistributedLock lock;

    public DetailCacheWrites(StringRedisTemplate redis, DistributedLock lock) {
        this.redis = redis;
        this.lock = lock;
    }

    /**
     * 立即失效。事务调用方应在提交后执行。
     */
    public void evict(String cacheName, String id) {
        coordinate(cacheName, id, () -> {
            revokeFill(cacheName, id);
            deleteDetail(cacheName, id);
            return null;
        });
    }

    String reserveFill(String cacheName, String id, BooleanSupplier canReserve) {
        return coordinate(cacheName, id, () -> {
            if (!canReserve.getAsBoolean()) {
                return null;
            }
            String reservation = UUID.randomUUID().toString();
            redis.opsForValue().set(reservationKey(cacheName, id), reservation, RESERVATION_TTL);
            return reservation;
        });
    }

    boolean publishFill(String cacheName, String id, String reservation, BooleanSupplier canPublish, Runnable publish) {
        return coordinate(cacheName, id, () -> {
            if (!reservation.equals(redis.opsForValue().get(reservationKey(cacheName, id)))
                || !canPublish.getAsBoolean()) {
                return false;
            }
            publish.run();
            return true;
        });
    }

    void revokeFill(String cacheName, String id) {
        redis.delete(reservationKey(cacheName, id));
    }

    void deleteDetail(String cacheName, String id) {
        redis.delete(DetailCaches.PREFIX + cacheName + ":" + id);
    }

    <T> T coordinate(String cacheName, String id, Supplier<T> action) {
        // 只在 Redis 操作期间持锁，数据库回源期间允许写事务撤回回填资格。
        return lock.runExclusive("lock:cache:write:" + cacheName + ":" + id,
            DetailRedisCacheManager.LOAD_WAIT_MILLIS, WATCHDOG_LEASE, ErrorCode.TOO_MANY_REQUESTS, action);
    }

    private String reservationKey(String cacheName, String id) {
        return DetailCaches.PREFIX + "fill:" + cacheName + ":" + id;
    }
}
