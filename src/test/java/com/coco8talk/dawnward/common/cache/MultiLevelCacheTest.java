package com.coco8talk.dawnward.common.cache;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link MultiLevelCache} 纯单元测试:用内存版 {@link FakeRedis} 替代真实 Redis,
 * 验证三大问题防护中的"穿透(空值缓存)"与基本命中语义,以及非 String 类型的 JSON 往返。
 */
class MultiLevelCacheTest {

    @Test
    void penetration_nullResultCachedAndLoaderCalledOnce() {
        AtomicInteger loaderCalls = new AtomicInteger();
        MultiLevelCache cache = new MultiLevelCache(new FakeRedis(), 100, 60_000, 0.2);

        cache.get("q:404", () -> { loaderCalls.incrementAndGet(); return null; }, String.class);
        cache.get("q:404", () -> { loaderCalls.incrementAndGet(); return null; }, String.class);

        assertEquals(1, loaderCalls.get(), "空值应被缓存,回源只一次");
    }

    @Test
    void hit_servesFromLocalWithoutLoader() {
        AtomicInteger loaderCalls = new AtomicInteger();
        MultiLevelCache cache = new MultiLevelCache(new FakeRedis(), 100, 60_000, 0.2);

        cache.get("q:1", () -> { loaderCalls.incrementAndGet(); return "v1"; }, String.class);
        String v = cache.get("q:1", () -> { loaderCalls.incrementAndGet(); return "v99"; }, String.class);

        assertEquals("v1", v);
        assertEquals(1, loaderCalls.get(), "命中本地缓存不应再回源");
    }

    @Test
    void remoteHit_populatesLocalAndDecodes() {
        AtomicInteger loaderCalls = new AtomicInteger();
        FakeRedis redis = new FakeRedis();
        MultiLevelCache first = new MultiLevelCache(redis, 100, 60_000, 0.2);
        // 第一个实例回源并写入远端
        first.get("q:7", () -> { loaderCalls.incrementAndGet(); return "remote"; }, String.class);

        // 新实例(空本地缓存)应从远端命中,不回源
        MultiLevelCache second = new MultiLevelCache(redis, 100, 60_000, 0.2);
        String v = second.get("q:7", () -> { loaderCalls.incrementAndGet(); return "wrong"; }, String.class);

        assertEquals("remote", v);
        assertEquals(1, loaderCalls.get(), "远端命中不应再回源");
    }

    @Test
    void evict_dropsLocalAndRemote() {
        AtomicInteger loaderCalls = new AtomicInteger();
        MultiLevelCache cache = new MultiLevelCache(new FakeRedis(), 100, 60_000, 0.2);

        cache.get("q:9", () -> { loaderCalls.incrementAndGet(); return "a"; }, String.class);
        cache.evict("q:9");
        cache.get("q:9", () -> { loaderCalls.incrementAndGet(); return "b"; }, String.class);

        assertEquals(2, loaderCalls.get(), "失效后应重新回源");
    }

    @AfterEach
    void clearTransactionSynchronization() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void evict_beforeSlowLoaderFinishes_oldValueIsNotWrittenToLocalOrRemote() throws Exception {
        FakeRedis redis = new FakeRedis();
        MultiLevelCache cache = new MultiLevelCache(redis, 100, 60_000, 0.2);
        CountDownLatch loaderStarted = new CountDownLatch(1);
        CountDownLatch releaseLoader = new CountDownLatch(1);

        // 旧加载开始:读到旧值后卡在屏障上
        CompletableFuture<String> staleLoad = CompletableFuture.supplyAsync(() -> cache.get("q:1", () -> {
            loaderStarted.countDown();
            await(releaseLoader);
            return "old";
        }, String.class));
        assertTrue(loaderStarted.await(5, TimeUnit.SECONDS));

        // 提交并驱逐:不得被在途加载阻塞
        CompletableFuture.runAsync(() -> cache.evict("q:1")).get(5, TimeUnit.SECONDS);
        releaseLoader.countDown();
        assertEquals("old", staleLoad.get(5, TimeUnit.SECONDS), "在途加载自己的调用方仍拿到加载结果");

        assertNull(redis.get("q:1"), "旧值不得写回远端");
        AtomicInteger loaderCalls = new AtomicInteger();
        String afterwards = cache.get("q:1", () -> { loaderCalls.incrementAndGet(); return "new"; }, String.class);
        assertEquals("new", afterwards, "旧值不得写回本地");
        assertEquals(1, loaderCalls.get());
    }

    @Test
    void evict_beforeSlowNullLoaderFinishes_nullSentinelIsNotCached() throws Exception {
        FakeRedis redis = new FakeRedis();
        MultiLevelCache cache = new MultiLevelCache(redis, 100, 60_000, 0.2);
        CountDownLatch loaderStarted = new CountDownLatch(1);
        CountDownLatch releaseLoader = new CountDownLatch(1);

        CompletableFuture<String> staleLoad = CompletableFuture.supplyAsync(() -> cache.get("q:2", () -> {
            loaderStarted.countDown();
            await(releaseLoader);
            return null;
        }, String.class));
        assertTrue(loaderStarted.await(5, TimeUnit.SECONDS));
        cache.evict("q:2");
        releaseLoader.countDown();
        assertNull(staleLoad.get(5, TimeUnit.SECONDS));

        assertNull(redis.get("q:2"), "旧的空值哨兵不得写回远端");
        assertEquals("new", cache.get("q:2", () -> "new", String.class), "旧的空值哨兵不得写回本地");
    }

    @Test
    void loadStartedAfterEvict_isCachedNormally() {
        FakeRedis redis = new FakeRedis();
        MultiLevelCache cache = new MultiLevelCache(redis, 100, 60_000, 0.2);
        cache.get("q:3", () -> "old", String.class);
        cache.evict("q:3");

        cache.get("q:3", () -> "new", String.class);

        assertEquals("new", redis.get("q:3"));
        assertEquals("new", cache.get("q:3", () -> "guard", String.class));
    }

    @Test
    void evictOfOtherKey_doesNotDiscardInFlightLoad() throws Exception {
        FakeRedis redis = new FakeRedis();
        MultiLevelCache cache = new MultiLevelCache(redis, 100, 60_000, 0.2);
        CountDownLatch loaderStarted = new CountDownLatch(1);
        CountDownLatch releaseLoader = new CountDownLatch(1);

        CompletableFuture<String> load = CompletableFuture.supplyAsync(() -> cache.get("q:4", () -> {
            loaderStarted.countDown();
            await(releaseLoader);
            return "v";
        }, String.class));
        assertTrue(loaderStarted.await(5, TimeUnit.SECONDS));
        cache.evict("q:other");
        releaseLoader.countDown();
        load.get(5, TimeUnit.SECONDS);

        assertEquals("v", redis.get("q:4"));
    }

    @Test
    void getDuringEvictStuckInRemoteDelete_doesNotRefillLocalWithStaleRemoteValue() throws Exception {
        FakeRedis redis = new FakeRedis();
        redis.set("q:5", "old", 60_000);
        CountDownLatch deleteEntered = new CountDownLatch(1);
        CountDownLatch releaseDelete = new CountDownLatch(1);
        CountDownLatch remoteReadEntered = new CountDownLatch(1);
        // 驱逐卡在 remote.delete:此时旧远端值尚未删除
        CacheStore blockingDelete = new CacheStore() {
            @Override
            public String get(String key) {
                remoteReadEntered.countDown();
                return redis.get(key);
            }

            @Override
            public void set(String key, String value, long ttlMillis) {
                redis.set(key, value, ttlMillis);
            }

            @Override
            public void delete(String key) {
                deleteEntered.countDown();
                await(releaseDelete);
                redis.delete(key);
            }
        };
        MultiLevelCache cache = new MultiLevelCache(blockingDelete, 100, 60_000, 0.2);

        CompletableFuture<Void> evicting = CompletableFuture.runAsync(() -> cache.evict("q:5"));
        await(deleteEntered);
        CompletableFuture<String> reading = CompletableFuture.supplyAsync(
            () -> cache.get("q:5", () -> "new", String.class));
        // 读路径必须与驱逐共用锁:删除完成前读者不得触碰远端旧值(错误实现会在此处进入远端读)
        assertFalse(remoteReadEntered.await(200, TimeUnit.MILLISECONDS), "驱逐删除完成前读者不得读远端");
        releaseDelete.countDown();
        evicting.get(5, TimeUnit.SECONDS);

        assertEquals("new", reading.get(5, TimeUnit.SECONDS), "读取不得返回旧值");
        assertEquals("new", redis.get("q:5"), "远端为新值");
        assertEquals("new", cache.get("q:5", () -> "guard", String.class), "本地为新值,未被旧值回填");
    }

    @Test
    void evictAfterCommit_withoutTransaction_evictsImmediately() {
        FakeRedis redis = new FakeRedis();
        MultiLevelCache cache = new MultiLevelCache(redis, 100, 60_000, 0.2);
        cache.get("q:6", () -> "old", String.class);

        cache.evictAfterCommit("q:6");

        assertNull(redis.get("q:6"));
        assertEquals("new", cache.get("q:6", () -> "new", String.class));
    }

    @Test
    void evictAfterCommit_inTransaction_waitsForCommit() {
        FakeRedis redis = new FakeRedis();
        MultiLevelCache cache = new MultiLevelCache(redis, 100, 60_000, 0.2);
        cache.get("q:7", () -> "old", String.class);
        TransactionSynchronizationManager.initSynchronization();

        cache.evictAfterCommit("q:7");

        assertEquals("old", redis.get("q:7"), "事务未提交前不得驱逐");
        assertEquals("old", cache.get("q:7", () -> "guard", String.class));
        List<TransactionSynchronization> syncs = TransactionSynchronizationManager.getSynchronizations();
        syncs.forEach(TransactionSynchronization::afterCommit);
        assertNull(redis.get("q:7"), "提交后驱逐");
        assertEquals("new", cache.get("q:7", () -> "new", String.class));
    }

    @Test
    void evictAfterCommit_rolledBack_neverEvicts() {
        FakeRedis redis = new FakeRedis();
        MultiLevelCache cache = new MultiLevelCache(redis, 100, 60_000, 0.2);
        cache.get("q:8", () -> "old", String.class);
        TransactionSynchronizationManager.initSynchronization();

        cache.evictAfterCommit("q:8");
        TransactionSynchronizationManager.getSynchronizations()
            .forEach(sync -> sync.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));

        assertEquals("old", redis.get("q:8"));
        assertEquals("old", cache.get("q:8", () -> "guard", String.class));
    }

    @Test
    void evictAfterCommit_remoteDeleteFails_doesNotThrowAndNeverServesStaleRemote() {
        FailingDeleteRedis redis = new FailingDeleteRedis();
        MultiLevelCache cache = new MultiLevelCache(redis, 100, 60_000, 0.2);
        cache.get("q:9", () -> "old", String.class);
        TransactionSynchronizationManager.initSynchronization();
        cache.evictAfterCommit("q:9");
        redis.failDelete = true;

        assertDoesNotThrow(() -> TransactionSynchronizationManager.getSynchronizations()
            .forEach(TransactionSynchronization::afterCommit), "提交后回调不得因远端删除失败而抛出");
        assertEquals("old", redis.get("q:9"), "远端旧值仍在(删除失败)");

        // 重试删除仍失败:不得返回旧值,按未命中回源;新值覆盖远端
        assertEquals("new", cache.get("q:9", () -> "new", String.class));
        assertEquals("new", redis.get("q:9"), "回源写回覆盖远端旧值");
        assertEquals("new", cache.get("q:9", () -> "guard", String.class));
    }

    @Test
    void evictAfterCommit_remoteDeleteFails_nextReadRetriesDelete() {
        FailingDeleteRedis redis = new FailingDeleteRedis();
        MultiLevelCache cache = new MultiLevelCache(redis, 100, 60_000, 0.2);
        cache.get("q:10", () -> "old", String.class);
        TransactionSynchronizationManager.initSynchronization();
        cache.evictAfterCommit("q:10");
        redis.failDelete = true;
        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);

        redis.failDelete = false; // 远端恢复
        assertEquals("new", cache.get("q:10", () -> "new", String.class), "读取不得返回旧值");
        assertEquals("new", redis.get("q:10"));
        // 标记已清除:远端新值可被其它实例读取
        MultiLevelCache other = new MultiLevelCache(redis, 100, 60_000, 0.2);
        assertEquals("new", other.get("q:10", () -> "guard", String.class));
    }

    @Test
    void evict_remoteDeleteFails_stillThrowsButMarksUntrusted() {
        FailingDeleteRedis redis = new FailingDeleteRedis();
        MultiLevelCache cache = new MultiLevelCache(redis, 100, 60_000, 0.2);
        cache.get("q:11", () -> "old", String.class);
        redis.failDelete = true;

        assertThrows(IllegalStateException.class, () -> cache.evict("q:11"));

        assertEquals("new", cache.get("q:11", () -> "new", String.class), "直接 evict 失败后也不得读回旧远端值");
    }

    @Test
    void generations_manyEvictsWithoutInFlightLoad_areNotRetained() {
        MultiLevelCache cache = new MultiLevelCache(new FakeRedis(), 100, 60_000, 0.2);
        for (int i = 0; i < 10_000; i++) {
            cache.evict("q:bulk:" + i);
        }
        assertEquals(0, cache.generationRecordCount());
    }

    @Test
    void generations_inFlightLoadKeepsRecordUntilLoadFinishes() throws Exception {
        FakeRedis redis = new FakeRedis();
        MultiLevelCache cache = new MultiLevelCache(redis, 100, 60_000, 0.2);
        CountDownLatch loaderStarted = new CountDownLatch(1);
        CountDownLatch releaseLoader = new CountDownLatch(1);
        CompletableFuture<String> staleLoad = CompletableFuture.supplyAsync(() -> cache.get("q:12", () -> {
            loaderStarted.countDown();
            await(releaseLoader);
            return "old";
        }, String.class));
        assertTrue(loaderStarted.await(5, TimeUnit.SECONDS));

        cache.evict("q:12");
        assertEquals(1, cache.generationRecordCount(), "有在途加载时必须保留代次");
        releaseLoader.countDown();
        staleLoad.get(5, TimeUnit.SECONDS);

        assertNull(redis.get("q:12"), "旧值仍不得写回远端");
        assertEquals(0, cache.generationRecordCount(), "加载结束后回收代次记录");
        assertEquals("new", cache.get("q:12", () -> "new", String.class));
        assertEquals(0, cache.generationRecordCount(), "正常加载结束也回收");
    }

    @Test
    void concurrentMissOnSameKey_loadsOnce_andAllCallersGetSameResult() throws Exception {
        MultiLevelCache cache = new MultiLevelCache(new FakeRedis(), 100, 60_000, 0.2);
        int threads = 16;
        AtomicInteger loaderCalls = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<String>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    await(start);
                    return cache.get("q:same", () -> {
                        loaderCalls.incrementAndGet();
                        sleepBriefly();
                        return "v";
                    }, String.class);
                }));
            }
            start.countDown();
            for (Future<String> f : futures) {
                assertEquals("v", f.get(10, TimeUnit.SECONDS));
            }
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, loaderCalls.get(), "同 key 并发未命中只回源一次");
        assertEquals(0, cache.coordinationCount());
    }

    @Test
    void slowLoadOfOneKey_doesNotBlockOtherKeys() throws Exception {
        MultiLevelCache cache = new MultiLevelCache(new FakeRedis(), 100, 60_000, 0.2);
        CountDownLatch slowStarted = new CountDownLatch(1);
        CountDownLatch releaseSlow = new CountDownLatch(1);
        CompletableFuture<String> slow = CompletableFuture.supplyAsync(() -> cache.get("q:slow", () -> {
            slowStarted.countDown();
            await(releaseSlow);
            return "slow";
        }, String.class));
        try {
            assertTrue(slowStarted.await(5, TimeUnit.SECONDS));

            String other = CompletableFuture.supplyAsync(() -> cache.get("q:fast", () -> "fast", String.class))
                .get(2, TimeUnit.SECONDS);
            assertEquals("fast", other, "慢 key 加载期间其它 key 应能回源");
            assertEquals("fast", CompletableFuture.supplyAsync(() -> cache.get("q:fast", () -> "x", String.class))
                .get(2, TimeUnit.SECONDS));
            assertFalse(slow.isDone());
        } finally {
            releaseSlow.countDown();
        }
        assertEquals("slow", slow.get(5, TimeUnit.SECONDS));
    }

    @Test
    void coordination_manyDistinctKeysAfterLoadAndEvict_areNotRetained() {
        MultiLevelCache cache = new MultiLevelCache(new FakeRedis(), 100, 60_000, 0.2);
        for (int i = 0; i < 10_000; i++) {
            cache.get("q:coord:" + i, () -> "v", String.class);
            cache.evict("q:coord:" + i);
        }
        assertEquals(0, cache.coordinationCount());
    }

    @Test
    void coordination_inFlightLoadKeepsOneObjectUntilFinished() throws Exception {
        MultiLevelCache cache = new MultiLevelCache(new FakeRedis(), 100, 60_000, 0.2);
        CountDownLatch loaderStarted = new CountDownLatch(1);
        CountDownLatch releaseLoader = new CountDownLatch(1);
        CompletableFuture<String> load = CompletableFuture.supplyAsync(() -> cache.get("q:13", () -> {
            loaderStarted.countDown();
            await(releaseLoader);
            return "v";
        }, String.class));
        assertTrue(loaderStarted.await(5, TimeUnit.SECONDS));

        cache.evict("q:13");
        cache.get("q:14", () -> "other", String.class);
        assertEquals(1, cache.coordinationCount(), "仅在途 key 保留协调对象");
        releaseLoader.countDown();
        load.get(5, TimeUnit.SECONDS);

        assertEquals(0, cache.coordinationCount());
    }

    private static void sleepBriefly() {
        try {
            Thread.sleep(50);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(5, TimeUnit.SECONDS));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    /** 内存版 CacheStore,仅用于单元测试(忽略 TTL 过期,够用)。 */
    static final class FakeRedis implements CacheStore {
        private final ConcurrentHashMap<String, String> store = new ConcurrentHashMap<>();

        @Override
        public String get(String key) {
            return store.get(key);
        }

        @Override
        public void set(String key, String value, long ttlMillis) {
            store.put(key, value);
        }

        @Override
        public void delete(String key) {
            store.remove(key);
        }
    }

    /** 可注入删除失败的内存版 CacheStore。 */
    static final class FailingDeleteRedis implements CacheStore {
        private final FakeRedis delegate = new FakeRedis();
        volatile boolean failDelete;

        @Override
        public String get(String key) {
            return delegate.get(key);
        }

        @Override
        public void set(String key, String value, long ttlMillis) {
            delegate.set(key, value, ttlMillis);
        }

        @Override
        public void delete(String key) {
            if (failDelete) {
                throw new IllegalStateException("redis down");
            }
            delegate.delete(key);
        }
    }
}
