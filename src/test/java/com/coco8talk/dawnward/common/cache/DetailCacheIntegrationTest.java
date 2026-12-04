package com.coco8talk.dawnward.common.cache;

import com.coco8talk.dawnward.AbstractIntegrationTest;
import com.coco8talk.dawnward.common.exception.BusinessException;
import com.coco8talk.dawnward.common.lock.DistributedLock;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

import static com.coco8talk.dawnward.RedisTestSupport.spyValueOperations;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;

class DetailCacheIntegrationTest extends AbstractIntegrationTest {

    private static final AtomicLong IDS = new AtomicLong(1_000);
    private static final Details OLD = new Details(LocalDateTime.of(2026, 12, 4, 10, 30), new Creator(10L));
    private static final Details LATEST = new Details(OLD.createdAt(), new Creator(20L));

    @Autowired
    private DetailReader reader;

    @MockitoSpyBean
    private StringRedisTemplate redis;

    @Autowired
    private DistributedLock lock;

    @Autowired
    private QuestionCacheFence fence;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private CacheManager cacheManager;

    @Test
    void usesTheLoadedValueToChooseItsTtl() {
        long present = IDS.incrementAndGet();
        long absent = IDS.incrementAndGet();

        reader.bank(present, () -> OLD);
        assertThat(reader.bank(absent, () -> null)).isNull();
        assertThat(reader.bank(absent, () -> {
            throw new AssertionError("应命中空值缓存");
        })).isNull();

        assertThat(redis.getExpire("dawnward:cache:questionBank:detail:" + present, TimeUnit.MILLISECONDS))
            .isBetween(299_000L, 360_000L);
        assertThat(redis.getExpire("dawnward:cache:questionBank:detail:" + absent, TimeUnit.MILLISECONDS))
            .isBetween(29_000L, 30_000L);
    }

    @Test
    void returnsCachedDetailWithExactLongAndNestedRecord() {
        long id = IDS.incrementAndGet();
        Details loaded = new Details(LocalDateTime.of(2026, 12, 4, 10, 30), new Creator(9_007_199_254_740_993L));

        assertThat(reader.bank(id, () -> loaded)).isEqualTo(loaded);
        assertThat(reader.bank(id, () -> null)).isEqualTo(loaded).isNotSameAs(loaded);
    }

    @Test
    void concurrentMissesShareOneLoad() throws Exception {
        long id = IDS.incrementAndGet();
        CountDownLatch firstLoadStarted = new CountDownLatch(1);
        CountDownLatch resume = new CountDownLatch(1);
        CountDownLatch secondRequestStarted = new CountDownLatch(1);
        AtomicInteger loadCount = new AtomicInteger();
        ExecutorService workers = Executors.newFixedThreadPool(2);
        try {
            Future<Details> first = workers.submit(() -> reader.bank(id, () -> {
                loadCount.incrementAndGet();
                firstLoadStarted.countDown();
                await(resume);
                return OLD;
            }));
            await(firstLoadStarted);
            Future<Details> second = workers.submit(() -> {
                secondRequestStarted.countDown();
                return reader.bank(id, () -> {
                    loadCount.incrementAndGet();
                    return LATEST;
                });
            });
            await(secondRequestStarted);
            assertThatThrownBy(() -> second.get(200, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
            resume.countDown();
            assertThat(first.get(5, TimeUnit.SECONDS)).isEqualTo(OLD);
            assertThat(second.get(5, TimeUnit.SECONDS)).isEqualTo(OLD);
            assertThat(loadCount).hasValue(1);
        } finally {
            resume.countDown();
            workers.shutdownNow();
        }
    }

    @Test
    void hitsIgnoreAnOccupiedLoadLockAndMissesTimeOutWith429() throws Exception {
        long id = IDS.incrementAndGet();
        long absent = IDS.incrementAndGet();
        reader.bank(id, () -> OLD);
        CountDownLatch occupied = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            Future<?> lockHolder = worker.submit(() -> lock.runExclusive("lock:cache:questionBank:detail:" + id,
                0, 10_000, () -> lock.runExclusive("lock:cache:questionBank:detail:" + absent, 0, 10_000, () -> {
                    occupied.countDown();
                    await(release);
                    return null;
                })));
            await(occupied);
            assertThat(reader.bank(id, () -> LATEST)).isEqualTo(OLD);
            assertThatThrownBy(() -> reader.bank(absent, () -> LATEST))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getCode()).isEqualTo(429));
            release.countDown();
            lockHolder.get(5, TimeUnit.SECONDS);
        } finally {
            release.countDown();
            worker.shutdownNow();
        }
    }

    @Test
    void aLiveLoadBlocksCompetingMissesAfterItsFixedLeaseExpiresAndCannotPublish() throws Exception {
        long bankId = IDS.incrementAndGet();
        long questionId = IDS.incrementAndGet();
        CountDownLatch selected = new CountDownLatch(2);
        CountDownLatch resume = new CountDownLatch(1);
        Supplier<Details> slowRead = () -> {
            selected.countDown();
            await(resume, 25);
            return OLD;
        };
        ExecutorService workers = Executors.newFixedThreadPool(2);
        try {
            Future<Details> bank = workers.submit(() -> reader.bank(bankId, slowRead));
            Future<Details> question = workers.submit(() -> reader.question(questionId, slowRead));
            await(selected);
            lock.runExclusive("lock:cache:questionBank:detail:" + bankId, 12_000, 10_000, () -> null);
            lock.runExclusive("lock:cache:question:detail:" + questionId, 3_000, 10_000, () -> null);
            Supplier<Details> unexpectedLoad = () -> {
                throw new AssertionError("正在回源时不应再次查库");
            };
            assertThatThrownBy(() -> reader.bank(bankId, unexpectedLoad))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getCode()).isEqualTo(429));
            assertThatThrownBy(() -> reader.question(questionId, unexpectedLoad))
                .isInstanceOfSatisfying(BusinessException.class, e -> assertThat(e.getCode()).isEqualTo(429));
            resume.countDown();
            bank.get(5, TimeUnit.SECONDS);
            question.get(5, TimeUnit.SECONDS);

            assertThat(reader.bank(bankId, () -> LATEST)).isEqualTo(LATEST);
            assertThat(reader.question(questionId, () -> LATEST)).isEqualTo(LATEST);
        } finally {
            resume.countDown();
            workers.shutdownNow();
        }
    }

    @Test
    void ordinaryEvictionFollowsTheWriteTransaction() {
        long id = IDS.incrementAndGet();
        reader.bank(id, () -> OLD);
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            cacheManager.getCache("questionBank:detail").evict(id);
            assertThat(reader.bank(id, () -> LATEST)).isEqualTo(OLD);
            status.setRollbackOnly();
        });
        assertThat(reader.bank(id, () -> LATEST)).isEqualTo(OLD);
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            cacheManager.getCache("questionBank:detail").evict(id);
            assertThat(reader.bank(id, () -> LATEST)).isEqualTo(OLD);
        });
        assertThat(reader.bank(id, () -> LATEST)).isEqualTo(LATEST);
    }

    @Test
    void committedBankEvictionDiscardsAnInFlightLoad() throws Exception {
        long id = IDS.incrementAndGet();
        AtomicReference<Details> current = new AtomicReference<>(OLD);
        CountDownLatch oldValueSelected = new CountDownLatch(1);
        CountDownLatch resume = new CountDownLatch(1);
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            Future<Details> paused = worker.submit(() -> reader.bank(id, () -> {
                Details selected = current.get();
                if (selected.equals(OLD)) {
                    oldValueSelected.countDown();
                    await(resume);
                }
                return selected;
            }));
            await(oldValueSelected);
            new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                current.set(LATEST);
                reader.evictBank(id);
            });
            resume.countDown();
            paused.get(5, TimeUnit.SECONDS);

            assertThat(reader.bank(id, current::get)).isEqualTo(LATEST);
        } finally {
            resume.countDown();
            worker.shutdownNow();
        }
    }

    @Test
    void rollbackAfterFenceInstallationPreservesTheOriginalCache() {
        long id = IDS.incrementAndGet();
        reader.question(id, () -> OLD);
        assertThatThrownBy(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            fence.protect(id);
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void beforeCommit(boolean readOnly) {
                    assertThat(redis.getExpire(fenceKey(id), TimeUnit.MILLISECONDS)).isBetween(359_000L, 360_000L);
                    assertThat(reader.question(id, () -> LATEST)).isEqualTo(LATEST);
                    throw new IllegalStateException("回滚测试事务");
                }
            });
        })).isInstanceOf(IllegalStateException.class).hasMessage("回滚测试事务");

        assertThat(redis.hasKey(fenceKey(id))).isFalse();
        assertThat(reader.question(id, () -> LATEST)).isEqualTo(OLD);
    }

    @Test
    void successfulCommitEvictsTheOldDetailAndClearsTheFence() {
        long id = IDS.incrementAndGet();
        reader.question(id, () -> OLD);

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> fence.protect(id));

        assertThat(redis.hasKey(detailKey(id))).isFalse();
        assertThat(redis.hasKey(fenceKey(id))).isFalse();
        assertThat(reader.question(id, () -> LATEST)).isEqualTo(LATEST);
    }

    @Test
    void fenceWriteFailureAbortsTheTransaction() {
        long id = IDS.incrementAndGet();
        reader.question(id, () -> OLD);
        ValueOperations<String, String> values = spyValueOperations(redis);
        doThrow(new RedisConnectionFailureException("围栏写入失败"))
            .when(values).set(eq(fenceKey(id)), anyString(), eq(Duration.ofSeconds(360)));
        AtomicBoolean committed = new AtomicBoolean();
        assertThatThrownBy(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            fence.protect(id);
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    committed.set(true);
                }
            });
        })).isInstanceOf(RedisConnectionFailureException.class).hasMessage("围栏写入失败");

        assertThat(committed).isFalse();
        assertThat(reader.question(id, () -> LATEST)).isEqualTo(OLD);
    }

    @Test
    void failedEvictionStillBypassesOldDetailAfterAnotherWriterRollsBack() {
        long id = IDS.incrementAndGet();
        reader.question(id, () -> OLD);
        doThrow(new RedisConnectionFailureException("提交后详情删除失败")).when(redis).delete(detailKey(id));

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> fence.protect(id));
        assertThatThrownBy(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            fence.protect(id);
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void beforeCommit(boolean readOnly) {
                    throw new IllegalStateException("回滚后续写入");
                }
            });
        })).isInstanceOf(IllegalStateException.class).hasMessage("回滚后续写入");

        assertThat(redis.hasKey(detailKey(id))).isTrue();
        assertThat(redis.hasKey(fenceKey(id))).isTrue();
        assertThat(reader.question(id, () -> LATEST)).isEqualTo(LATEST);
    }

    @Test
    void aCommittedWriterCannotClearAnotherWritersPendingFence() throws Exception {
        long id = IDS.incrementAndGet();
        CountDownLatch firstWriterFenced = new CountDownLatch(1);
        CountDownLatch allowFirstRollback = new CountDownLatch(1);
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            Future<?> first = worker.submit(() ->
                assertThatThrownBy(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                    fence.protect(id);
                    TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                        @Override
                        public void beforeCommit(boolean readOnly) {
                            firstWriterFenced.countDown();
                            await(allowFirstRollback);
                            throw new IllegalStateException("回滚第一个写事务");
                        }
                    });
                })).isInstanceOf(IllegalStateException.class).hasMessage("回滚第一个写事务"));
            await(firstWriterFenced);

            new TransactionTemplate(transactionManager).executeWithoutResult(status -> fence.protect(id));

            assertThat(redis.hasKey(fenceKey(id))).isTrue();
            assertThat(reader.question(id, () -> LATEST)).isEqualTo(LATEST);
            assertThat(redis.hasKey(detailKey(id))).isFalse();
            allowFirstRollback.countDown();
            first.get(5, TimeUnit.SECONDS);
            assertThat(redis.hasKey(fenceKey(id))).isFalse();
        } finally {
            allowFirstRollback.countDown();
            worker.shutdownNow();
        }
    }

    @Test
    void aReadStartedAfterCommitCannotReturnAnOldValueDuringCleanup() throws Exception {
        long id = IDS.incrementAndGet();
        reader.question(id, () -> OLD);
        CountDownLatch databaseCommitted = new CountDownLatch(1);
        CountDownLatch allowCleanup = new CountDownLatch(1);
        CountDownLatch readerCheckingFence = new CountDownLatch(1);
        CountDownLatch allowFenceRead = new CountDownLatch(1);
        doAnswer(call -> {
            readerCheckingFence.countDown();
            await(allowFenceRead);
            return call.callRealMethod();
        }).when(redis).hasKey(fenceKey(id));

        ExecutorService workers = Executors.newFixedThreadPool(2);
        try {
            Future<?> writer = workers.submit(() -> new TransactionTemplate(transactionManager)
                .executeWithoutResult(status -> {
                    TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                            databaseCommitted.countDown();
                            await(allowCleanup);
                        }
                    });
                    fence.protect(id);
                }));
            await(databaseCommitted);
            Future<Details> response = workers.submit(() -> reader.question(id, () -> LATEST));
            await(readerCheckingFence);
            allowCleanup.countDown();
            writer.get(5, TimeUnit.SECONDS);
            allowFenceRead.countDown();

            assertThat(response.get(5, TimeUnit.SECONDS)).isEqualTo(LATEST);
        } finally {
            allowCleanup.countDown();
            allowFenceRead.countDown();
            workers.shutdownNow();
        }
    }

    @Test
    void transactionalMissDoesNotPublishUncommittedDetail() {
        long id = IDS.incrementAndGet();
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            assertThat(reader.question(id, () -> OLD)).isEqualTo(OLD);
            status.setRollbackOnly();
        });

        assertThat(reader.question(id, () -> LATEST)).isEqualTo(LATEST);
    }

    @Test
    void aCommitCanFinishWhileAnOldLoadIsPausedWithoutAllowingStaleRefill() throws Exception {
        long id = IDS.incrementAndGet();
        AtomicReference<Details> current = new AtomicReference<>(OLD);
        CountDownLatch oldValueSelected = new CountDownLatch(1);
        CountDownLatch resume = new CountDownLatch(1);
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            Future<Details> paused = worker.submit(() -> reader.question(id, () -> {
                Details selected = current.get();
                if (selected.equals(OLD)) {
                    oldValueSelected.countDown();
                    await(resume);
                }
                return selected;
            }));
            await(oldValueSelected);
            new TransactionTemplate(transactionManager).executeWithoutResult(status -> fence.protect(id));
            current.set(LATEST);
            resume.countDown();
            assertThat(paused.get(5, TimeUnit.SECONDS)).isEqualTo(LATEST);
            assertThat(reader.question(id, current::get)).isEqualTo(LATEST);
            assertThat(reader.question(id, () -> OLD)).isEqualTo(LATEST);
        } finally {
            resume.countDown();
            worker.shutdownNow();
        }
    }

    private static void await(CountDownLatch latch) {
        await(latch, 8);
    }

    private static void await(CountDownLatch latch, int timeoutSeconds) {
        try {
            assertThat(latch.await(timeoutSeconds, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError(e);
        }
    }

    private static String detailKey(long id) {
        return "dawnward:cache:question:detail:" + id;
    }

    private static String fenceKey(long id) {
        return "dawnward:cache:fence:question:" + id;
    }

    record Details(LocalDateTime createdAt, Creator creator) {
    }

    record Creator(@JsonSerialize(using = ToStringSerializer.class) Long id) {
    }

    static class DetailReader {
        @Cacheable(cacheNames = "question:detail", key = "#p0", sync = true)
        public Details question(long id, Supplier<Details> load) {
            return load.get();
        }

        @CacheEvict(cacheNames = "questionBank:detail")
        public void evictBank(long id) {
        }

        @Cacheable(cacheNames = "questionBank:detail", key = "#p0", sync = true)
        public Details bank(long id, Supplier<Details> load) {
            return load.get();
        }
    }

    @TestConfiguration
    static class Configuration {
        @Bean
        DetailReader detailReader() {
            return new DetailReader();
        }
    }
}
