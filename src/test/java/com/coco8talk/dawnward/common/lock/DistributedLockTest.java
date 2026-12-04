package com.coco8talk.dawnward.common.lock;

import com.coco8talk.dawnward.common.exception.BusinessException;
import com.coco8talk.dawnward.common.exception.ErrorCode;
import com.redis.testcontainers.RedisContainer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.redisson.Redisson;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.testcontainers.utility.DockerImageName;

import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DistributedLockTest {

    private static final long LEASE_MILLIS = 30_000;
    private static final RedisContainer REDIS = new RedisContainer(DockerImageName.parse("redis:7.2"));

    private static RedissonClient redisson;
    private static DistributedLock lock;

    @BeforeAll
    static void startRedis() {
        REDIS.start();
        Config config = new Config().setThreads(2).setNettyThreads(2);
        config.useSingleServer().setAddress(REDIS.getRedisURI()).setConnectionMinimumIdleSize(1);
        redisson = Redisson.create(config);
        lock = new DistributedLock(redisson);
    }

    @AfterAll
    static void stopRedis() {
        try {
            if (redisson != null) {
                redisson.shutdown();
            }
        } finally {
            REDIS.stop();
        }
    }

    @ParameterizedTest
    @CsvSource({"TOO_MANY_REQUESTS, 429", "CONFLICT, 409"})
    void contendingCallerReceivesConfiguredTimeoutCode(ErrorCode errorCode, int expectedCode) {
        String key = "lock:custom-timeout";
        BusinessException failure = contend(key, () -> catchThrowableOfType(
            BusinessException.class,
            () -> lock.runExclusive(key, 50, LEASE_MILLIS, errorCode,
                () -> fail("争锁超时不应执行临界区"))));

        assertThat(failure).isNotNull();
        assertThat(failure.getCode()).isEqualTo(expectedCode);
    }

    @Test
    void busyLockSkipsNonBlockingAction() {
        boolean executed = contend("lock:skip", () -> lock.tryRunExclusive("lock:skip", LEASE_MILLIS,
            () -> fail("争锁失败不应执行临界区")));

        assertThat(executed).isFalse();
    }

    @Test
    void idleLockExecutesNonBlockingActionAndReleasesLock() {
        String key = "lock:idle";
        AtomicBoolean actionRan = new AtomicBoolean();

        assertThat(lock.tryRunExclusive(key, LEASE_MILLIS, () -> actionRan.set(true))).isTrue();
        assertThat(actionRan).isTrue();
        String result = onAnotherThread(() -> lock.runExclusive(key, 0, LEASE_MILLIS, () -> "acquired"));
        assertThat(result).isEqualTo("acquired");
    }

    @Test
    void failedActionPropagatesItsExceptionAndReleasesLock() {
        String key = "lock:failed-action";
        IllegalStateException actionFailure = new IllegalStateException("临界区失败");

        assertThatThrownBy(() -> lock.runExclusive(key, 0, LEASE_MILLIS, ErrorCode.TOO_MANY_REQUESTS, () -> {
            throw actionFailure;
        })).isSameAs(actionFailure);

        String result = onAnotherThread(() -> lock.runExclusive(key, 0, LEASE_MILLIS, () -> "acquired"));
        assertThat(result).isEqualTo("acquired");
    }

    @Test
    void legacyCallerReceivesActionResult() {
        String result = lock.runExclusive("lock:legacy-result", 0, LEASE_MILLIS, () -> "acquired");

        assertThat(result).isEqualTo("acquired");
    }

    @Test
    void legacyCallerReceivesBadRequestOnTimeout() {
        String key = "lock:legacy-timeout";
        BusinessException failure = contend(key, () -> catchThrowableOfType(
            BusinessException.class,
            () -> lock.runExclusive(key, 50, LEASE_MILLIS, () -> fail("争锁超时不应执行临界区"))));

        assertThat(failure).hasMessage("操作太频繁,请稍后再试");
        assertThat(failure.getCode()).isEqualTo(400);
    }

    @Test
    void interruptedLegacyCallerReceivesServerErrorAndRetainsInterruptStatus() throws InterruptedException {
        String key = "lock:legacy-interrupt";
        RedissonClient interruptedClient = mock(RedissonClient.class);
        RLock interruptedLock = mock(RLock.class);
        when(interruptedClient.getLock(key)).thenReturn(interruptedLock);
        when(interruptedLock.tryLock(100, LEASE_MILLIS, TimeUnit.MILLISECONDS)).thenThrow(new InterruptedException());
        DistributedLock interrupted = new DistributedLock(interruptedClient);

        onAnotherThread(() -> {
            BusinessException failure = catchThrowableOfType(
                BusinessException.class,
                () -> interrupted.runExclusive(key, 100, LEASE_MILLIS, () -> fail("争锁中断不应执行临界区")));

            assertThat(failure).hasMessage("获取锁被中断");
            assertThat(failure.getCode()).isEqualTo(500);
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
            return null;
        });
    }

    private static <T> T contend(String key, Callable<T> contender) {
        return lock.runExclusive(key, 0, LEASE_MILLIS, () -> onAnotherThread(contender));
    }

    private static <T> T onAnotherThread(Callable<T> action) {
        FutureTask<T> task = new FutureTask<>(action);
        Thread thread = new Thread(task, "distributed-lock-test-contender");
        thread.setDaemon(true);
        thread.start();
        try {
            return task.get(5, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new AssertionError("争锁线程没有正常返回", e);
        } finally {
            task.cancel(true);
        }
    }
}
