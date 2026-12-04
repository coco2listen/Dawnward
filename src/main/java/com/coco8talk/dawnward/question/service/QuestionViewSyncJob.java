package com.coco8talk.dawnward.question.service;

import com.coco8talk.dawnward.common.lock.DistributedLock;
import com.coco8talk.dawnward.question.mapper.QuestionMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.BadSqlGrammarException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

@Slf4j
@Component
public class QuestionViewSyncJob {

    private static final String LOCK_KEY = "lock:job:question:view-sync";
    private static final String ACTIVE_LOCK_KEY = LOCK_KEY + ":active";
    private static final long WATCHDOG_LEASE = -1;
    private static final long LOCK_LEASE_MILLIS = 55_000;
    private static final int BATCH_SIZE = 100;
    private static final ScanOptions SCAN_OPTIONS = ScanOptions.scanOptions()
        .match(QuestionViewCounter.KEY_PREFIX + "*")
        .count(200)
        .build();

    private final DistributedLock lock;
    private final StringRedisTemplate redis;
    private final QuestionMapper questionMapper;
    private final QuestionViewCounter counter;
    private final TransactionTemplate autoCommitBatch;

    public QuestionViewSyncJob(DistributedLock lock, StringRedisTemplate redis, QuestionMapper questionMapper,
                               QuestionViewCounter counter, PlatformTransactionManager transactions) {
        this.lock = lock;
        this.redis = redis;
        this.questionMapper = questionMapper;
        this.counter = counter;
        // 每批独立使用数据源的自动提交连接，避免手动触发时加入调用方事务。
        this.autoCommitBatch = new TransactionTemplate(transactions);
        this.autoCommitBatch.setPropagationBehavior(TransactionDefinition.PROPAGATION_NOT_SUPPORTED);
    }

    /**
     * 同步一轮。每批浏览量由一条独立提交的 SQL 更新。
     */
    public void sync() {
        // 任务实际运行超过固定租约时，仍由自动续约锁阻止其他实例重复扫描。
        lock.tryRunExclusive(LOCK_KEY, LOCK_LEASE_MILLIS,
            () -> lock.tryRunExclusive(ACTIVE_LOCK_KEY, WATCHDOG_LEASE, this::drainAndPersist));
    }

    private void drainAndPersist() {
        Map<Long, Long> deltas = new TreeMap<>();
        try (Cursor<String> keys = redis.scan(SCAN_OPTIONS)) {
            while (keys.hasNext()) {
                collectDelta(keys.next(), deltas);
            }
        } catch (RuntimeException e) {
            log.warn("扫描题目浏览量增量失败，继续同步已经取出的增量", e);
        }

        Map<Long, Long> batch = new LinkedHashMap<>();
        for (var delta : deltas.entrySet()) {
            batch.put(delta.getKey(), delta.getValue());
            if (batch.size() == BATCH_SIZE) {
                persistBatch(batch);
                batch = new LinkedHashMap<>();
            }
        }
        if (!batch.isEmpty()) {
            persistBatch(batch);
        }
    }

    private void collectDelta(String key, Map<Long, Long> deltas) {
        String value;
        try {
            value = redis.opsForValue().getAndDelete(key);
        } catch (RuntimeException e) {
            log.warn("取出题目浏览量增量失败，键={}，继续扫描其他键", key, e);
            return;
        }
        if (value == null) {
            return;
        }
        try {
            long questionId = Long.parseLong(key.substring(QuestionViewCounter.KEY_PREFIX.length()));
            long delta = Long.parseLong(value);
            if (questionId > 0 && delta > 0 && key.equals(QuestionViewCounter.KEY_PREFIX + questionId)) {
                deltas.merge(questionId, delta, Long::sum);
            }
        } catch (NumberFormatException e) {
            log.warn("忽略非法题目浏览量增量，键={}，值={}", key, value);
        }
    }

    private void persistBatch(Map<Long, Long> batch) {
        try {
            autoCommitBatch.executeWithoutResult(status -> questionMapper.addViewDeltas(batch));
        } catch (RuntimeException e) {
            if (definitelyNotCommitted(e)) {
                log.warn("题目浏览量批次未提交，尝试退回 Redis，增量={}", batch, e);
                batch.forEach(counter::increment);
            } else {
                log.warn("题目浏览量批次提交结果不确定，增量未退回 Redis，增量={}", batch, e);
            }
        }
    }

    private boolean definitelyNotCommitted(RuntimeException failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            // 获取连接时即失败，此时即使底层原因是网络超时，更新也还没有发出。
            if (cause instanceof CannotGetJdbcConnectionException) {
                return true;
            }
            if (cause instanceof SQLException sql && statementRejected(sql)) {
                return true;
            }
            if (cause.getCause() == null && (cause instanceof PessimisticLockingFailureException
                || cause instanceof BadSqlGrammarException || cause instanceof DataIntegrityViolationException)) {
                return true;
            }
        }
        return false;
    }

    private boolean statementRejected(SQLException sql) {
        int errorCode = sql.getErrorCode();
        // MySQL 的锁等待超时 (1205) 通常返回 HY000，不能只依赖 SQLState。
        if (errorCode == 1205 || errorCode == 1213) {
            return true;
        }
        String state = sql.getSQLState();
        return state != null && (state.equals("40001") || state.startsWith("22") || state.startsWith("23")
            || state.startsWith("42"));
    }
}
