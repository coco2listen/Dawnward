package com.coco8talk.dawnward.common.cache;

import com.coco8talk.dawnward.common.exception.ErrorCode;
import com.coco8talk.dawnward.common.lock.DistributedLock;
import org.springframework.data.redis.cache.RedisCache;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.cache.RedisCacheWriter;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.concurrent.Callable;

/**
 * 同步加载在业务键锁内二次检查并回填，题目额外校验访问控制围栏。
 */
public class DetailRedisCacheManager extends RedisCacheManager {

    static final long LOAD_WAIT_MILLIS = 3_000;
    static final long LOAD_LEASE_MILLIS = 10_000;

    private final DistributedLock lock;
    private final QuestionCacheFence fence;

    public DetailRedisCacheManager(RedisCacheWriter writer, RedisCacheConfiguration configuration,
                                   DistributedLock lock, QuestionCacheFence fence) {
        super(writer, configuration, false, DetailCaches.QUESTION, DetailCaches.QUESTION_BANK);
        setTransactionAware(true);
        this.lock = lock;
        this.fence = fence;
    }

    @Override
    protected RedisCache createRedisCache(String name, RedisCacheConfiguration configuration) {
        return new DetailRedisCache(name, configuration);
    }

    private class DetailRedisCache extends RedisCache {

        private DetailRedisCache(String name, RedisCacheConfiguration configuration) {
            super(name, DetailRedisCacheManager.this.getCacheWriter(), configuration);
        }

        @Override
        protected Object lookup(Object key) {
            String id = convertKey(key);
            if (isFenced(id)) {
                return null;
            }
            Object cached = super.lookup(key);
            return cached != null && isFenced(id) ? null : cached;
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> T get(Object key, Callable<T> loader) {
            String id = convertKey(key);
            if (isFenced(id)) {
                return loadCacheValue(key, loader);
            }
            Object cached = super.lookup(key);
            // 防止在查缓存的间隙新安装的围栏被漏掉。
            if (isFenced(id)) {
                return loadCacheValue(key, loader);
            }
            if (cached != null) {
                return (T) fromStoreValue(cached);
            }
            if (TransactionSynchronizationManager.isActualTransactionActive()) {
                // 同步加载回填需在锁内立即完成。活跃事务的回源值可能尚未提交。
                return loadCacheValue(key, loader);
            }

            return lock.runExclusive("lock:cache:" + getName() + ":" + id,
                LOAD_WAIT_MILLIS, LOAD_LEASE_MILLIS, ErrorCode.TOO_MANY_REQUESTS, () -> {
                    Object rechecked = lookup(key);
                    if (rechecked != null) {
                        return (T) fromStoreValue(rechecked);
                    }
                    if (!isQuestion()) {
                        T loaded = loadCacheValue(key, loader);
                        super.putIfAbsent(key, loaded);
                        return loaded;
                    }
                    return loadQuestion(key, id, loader);
                });
        }

        private <T> T loadQuestion(Object key, String id, Callable<T> loader) {
            String reservation = fence.reserveFill(id);
            T loaded = loadCacheValue(key, loader);
            if (reservation == null || fence.publishFill(id, reservation, () -> super.put(key, loaded))) {
                return loaded;
            }
            return loadCacheValue(key, loader);
        }

        private boolean isFenced(String id) {
            return isQuestion() && fence.isActive(id);
        }

        private boolean isQuestion() {
            return DetailCaches.QUESTION.equals(getName());
        }
    }
}
