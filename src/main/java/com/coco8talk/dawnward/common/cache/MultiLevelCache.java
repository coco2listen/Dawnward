package com.coco8talk.dawnward.common.cache;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

import lombok.extern.slf4j.Slf4j;

import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.locks.ReentrantLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Supplier;

/**
 * 两级缓存(Caffeine 本地 + {@link CacheStore} 远端)+ 缓存三大问题防护:
 * <ul>
 *   <li><b>穿透</b>:回源为空时用哨兵 {@code NULL_SENTINEL} 缓存空值,避免反复打库。</li>
 *   <li><b>击穿</b>:回源按 key 互斥 + 双检,同 key 并发未命中只回源一次,不同 key 互不阻塞
 *       (跨实例热点击穿由 Task 20 的 Redisson 锁加固)。</li>
 *   <li><b>雪崩</b>:远端 TTL 叠加 {@code [0, jitterRatio)} 随机抖动,打散集中失效。</li>
 *   <li><b>回填保护</b>:每个 key 维护失效代次,失效之前开始的加载不得在失效之后写回本地或远端
 *       (仅单实例内成立,见 ADR 0002)。</li>
 *   <li><b>远端删除失败</b>:提交后失效时远端删除失败会把该 key 标记为"远端值不可信",读路径不读远端旧值,
 *       先重试删除,回源写回新值后清除标记;标记按远端最长 TTL 过期。</li>
 * </ul>
 * 并发协调对象({@link Coordination})按 key 引用计数:任一调用方持有期间同 key 共用同一个对象,
 * 全部释放即回收,因此数量只与当前活动的 key 数相关,不随历史 key 增长。
 * 本类是无状态可复用模板(非 Spring Bean),由配置类装配为 Bean 注入到各读路径。
 *
 * @author coco8talk
 */
@Slf4j
public class MultiLevelCache {

    /** 空值哨兵:缓存"查无此项",防穿透。用罕见字面量避免与真实值碰撞。 */
    private static final String NULL_SENTINEL = "\0NULL\0";

    private final CacheStore remote;
    private final long baseTtlMillis;
    private final double jitterRatio;
    private final Cache<String, String> local;
    /** 活动 key 的协调对象;引用计数归零即移除,创建与回收都只在 {@link ConcurrentHashMap#compute} 内完成。 */
    private final ConcurrentHashMap<String, Coordination> coordinations = new ConcurrentHashMap<>();
    /** 远端删除失败的 key("远端值不可信"),按远端最长 TTL 过期,保证有界。 */
    private final Cache<String, Boolean> remoteUntrusted;

    /**
     * 单个 key 的协调对象。
     * <ul>
     *   <li>{@code rw}:驱逐与缓存读写的同步协议。{@link #evict} 持写锁(递增代次 + 清本地 + 删远端);
     *       远端读 + 本地回填整体持读锁,读者不可能在驱逐删除远端之前读到旧远端值后于驱逐完成时回填本地。
     *       只包住缓存读写,不包住回源。</li>
     *   <li>{@code loadLock}:合并回源,同 key 同一时刻只有一个调用方回源。</li>
     *   <li>{@code generation}:失效代次,仅在写锁内递增,读取在读/写锁内;加载开始前取值,写回前比较。</li>
     *   <li>{@code refs}:持有者数量,只在 {@link #acquire}/{@link #release} 的 compute 内读写。</li>
     * </ul>
     */
    private static final class Coordination {
        final ReentrantReadWriteLock rw = new ReentrantReadWriteLock();
        final ReentrantLock loadLock = new ReentrantLock();
        long generation;
        int refs;
    }

    public MultiLevelCache(CacheStore remote, long localMaxSize, long baseTtlMillis, double jitterRatio) {
        this.remote = remote;
        this.baseTtlMillis = baseTtlMillis;
        this.jitterRatio = jitterRatio;
        this.local = Caffeine.newBuilder()
            .maximumSize(localMaxSize)
            .expireAfterWrite(Duration.ofMillis(baseTtlMillis))
            .build();
        this.remoteUntrusted = Caffeine.newBuilder()
            .expireAfterWrite(Duration.ofMillis(baseTtlMillis + (long) Math.ceil(baseTtlMillis * jitterRatio)))
            .build();
    }

    /**
     * 读缓存:本地 → 远端 → 回源(互斥)。回源结果(含 null)都会被缓存。
     *
     * @param key    缓存键
     * @param loader 回源函数(缓存未命中时调用,返回 null 表示查无此项)
     * @param type   值类型(String 直存,其它经 JSON 编解码)
     */
    public <T> T get(String key, Supplier<T> loader, Class<T> type) {
        String localVal = local.getIfPresent(key);
        if (localVal != null) {
            return decode(localVal, type);
        }
        String remoteVal = readRemoteAndFillLocal(key);
        if (remoteVal != null) {
            return decode(remoteVal, type);
        }
        return loadWithMutex(key, loader, type);
    }

    /**
     * 主动失效(本地 + 远端)并推进该 key 的代次:失效之前开始的加载即使稍后完成,也不会再写入缓存。
     * 不等待在途加载。远端删除失败时标记该 key 远端不可信并抛出异常。
     */
    public void evict(String key) {
        evict(key, false);
    }

    /**
     * 事务提交后失效:有活动事务时注册到提交后回调(回滚不失效);无活动事务时立即失效。
     * 供写路径调用,使旧值在新数据对读者可见之后才被清除。提交后回调中远端删除失败不抛出
     * (事务已提交),改为标记远端不可信,由后续读取重试删除。
     */
    public void evictAfterCommit(String key) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            evict(key);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                evict(key, true);
            }
        });
    }

    private void evict(String key, boolean swallowRemoteFailure) {
        Coordination c = acquire(key);
        try {
            c.rw.writeLock().lock();
            try {
                c.generation++;
                local.invalidate(key);
                try {
                    remote.delete(key);
                    remoteUntrusted.invalidate(key);
                } catch (RuntimeException e) {
                    remoteUntrusted.put(key, Boolean.TRUE);
                    if (!swallowRemoteFailure) {
                        throw e;
                    }
                    log.error("缓存失效时远端删除失败,已标记远端不可信,后续读取将重试删除: key={}", key, e);
                }
            } finally {
                c.rw.writeLock().unlock();
            }
        } finally {
            release(key);
        }
    }

    private <T> T loadWithMutex(String key, Supplier<T> loader, Class<T> type) {
        Coordination c = acquire(key);
        try {
            c.loadLock.lock();
            try {
                // 双检:拿到锁后可能已有其它线程回源完成
                String again = local.getIfPresent(key);
                if (again != null) {
                    return decode(again, type);
                }
                // 代次必须在回源开始之前取值:之后发生的失效会使本次结果过期(不回填缓存)
                long generation = generationOf(c);
                T loaded = loader.get();
                String encoded = encode(loaded);
                long ttl = jitteredTtl();
                c.rw.writeLock().lock();
                try {
                    if (c.generation == generation) {
                        remote.set(key, encoded, ttl);
                        remoteUntrusted.invalidate(key); // 新值已覆盖远端旧值
                        local.put(key, encoded);
                    }
                } finally {
                    c.rw.writeLock().unlock();
                }
                return loaded;
            } finally {
                c.loadLock.unlock();
            }
        } finally {
            release(key);
        }
    }

    private long generationOf(Coordination c) {
        c.rw.readLock().lock();
        try {
            return c.generation;
        } finally {
            c.rw.readLock().unlock();
        }
    }

    /** 取得 key 的协调对象并加引用;同 key 在引用未归零期间必为同一个对象。 */
    private Coordination acquire(String key) {
        return coordinations.compute(key, (k, c) -> {
            Coordination current = c != null ? c : new Coordination();
            current.refs++;
            return current;
        });
    }

    /** 释放引用,归零即移除;与 {@link #acquire} 同在 compute 内,不会出现回收后同 key 并存两个对象。 */
    private void release(String key) {
        coordinations.computeIfPresent(key, (k, c) -> --c.refs == 0 ? null : c);
    }

    /** 当前存活的协调对象数,仅供同包测试断言回收。 */
    int coordinationCount() {
        return coordinations.size();
    }

    /** 当前存活的代次记录数(代次随协调对象存亡),仅供同包测试断言回收。 */
    int generationRecordCount() {
        return coordinations.size();
    }

    /** 读远端并回填本地:持读锁,与 {@link #evict} 互斥,驱逐期间读者等待,读到的是驱逐之后的远端状态。 */
    private String readRemoteAndFillLocal(String key) {
        Coordination c = acquire(key);
        try {
            c.rw.readLock().lock();
            try {
                if (remoteUntrusted.getIfPresent(key) != null) {
                    // 远端旧值可能残留:不读取,先重试删除,仍失败则继续回源
                    try {
                        remote.delete(key);
                        remoteUntrusted.invalidate(key);
                    } catch (RuntimeException e) {
                        log.warn("重试删除远端缓存失败,继续回源: key={}", key, e);
                    }
                    return null;
                }
                String remoteVal = remote.get(key);
                if (remoteVal != null) {
                    local.put(key, remoteVal);
                }
                return remoteVal;
            } finally {
                c.rw.readLock().unlock();
            }
        } finally {
            release(key);
        }
    }

    private String encode(Object value) {
        if (value == null) {
            return NULL_SENTINEL;
        }
        if (value instanceof String s) {
            return s; // String 直存,避免 JSON 双引号污染
        }
        return JsonCodec.write(value);
    }

    @SuppressWarnings("unchecked")
    private <T> T decode(String raw, Class<T> type) {
        if (NULL_SENTINEL.equals(raw)) {
            return null;
        }
        if (type == String.class) {
            return (T) raw;
        }
        return JsonCodec.read(raw, type);
    }

    private long jitteredTtl() {
        long jitter = (long) (baseTtlMillis * jitterRatio * ThreadLocalRandom.current().nextDouble());
        return baseTtlMillis + jitter;
    }
}
