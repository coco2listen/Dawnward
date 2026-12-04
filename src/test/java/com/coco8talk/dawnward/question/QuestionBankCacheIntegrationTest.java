package com.coco8talk.dawnward.question;

import com.coco8talk.dawnward.question.mapper.QuestionBankMapper;
import com.coco8talk.dawnward.question.model.entity.QuestionBank;
import com.coco8talk.dawnward.user.model.entity.User;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class QuestionBankCacheIntegrationTest extends AbstractQuestionBankRelationTest {

    @MockitoSpyBean
    QuestionBankMapper questionBankMapperSpy;

    @Autowired
    StringRedisTemplate redis;

    @Autowired
    PlatformTransactionManager transactionManager;

    @Test
    void cachedDetailsPreserveCreatorAndTimestamps() throws Exception {
        User admin = insertAdmin();
        QuestionBank bank = new QuestionBank();
        bank.setTitle("cache-bank-" + UUID.randomUUID());
        bank.setCreateUserId(admin.getId());
        bank.setCreateTime(LocalDateTime.of(2026, 5, 12, 8, 30));
        bank.setUpdateTime(LocalDateTime.of(2026, 5, 15, 15, 45));
        questionBankMapper.insert(bank);

        for (int i = 0; i < 2; i++) {
            read(bank.getId(), false)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.id").value(bank.getId().toString()))
                .andExpect(jsonPath("$.data.userVO.id").value(admin.getId().toString()))
                .andExpect(jsonPath("$.data.userVO.userName").value(admin.getUserName()))
                .andExpect(jsonPath("$.data.userVO.createTime").isString())
                .andExpect(jsonPath("$.data.createTime").value("2026-05-12T08:30:00"))
                .andExpect(jsonPath("$.data.updateTime").value("2026-05-15T15:45:00"));
        }

        assertThat(redis.hasKey("dawnward:cache:questionBank:detail:" + bank.getId())).isTrue();
        verify(questionBankMapperSpy, times(1)).selectById(bank.getId());
    }

    @Test
    void missingBankIsCachedForThirtySeconds() throws Exception {
        long id = Long.MAX_VALUE;
        for (int i = 0; i < 2; i++) {
            assertThat(getBankDetail(id)).isEqualTo(new Outcome(400, 400, "题库不存在"));
        }

        assertThat(redis.getExpire("dawnward:cache:questionBank:detail:" + id, TimeUnit.MILLISECONDS))
            .isBetween(29_000L, 30_000L);
        verify(questionBankMapperSpy, times(1)).selectById(id);
    }

    @ParameterizedTest
    @ValueSource(strings = {" ", "abc", "0", "-1"})
    void invalidBankIdIsRejectedBeforeLoading(String id) throws Exception {
        mockMvc.perform(get("/question-banks/{id}", id))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value(400));
        verifyNoInteractions(questionBankMapperSpy);
    }

    @Test
    void listIsFreshAndOnlyPresentWhenRequested() throws Exception {
        User admin = insertAdmin();
        Cookie cookie = login(admin);
        long bankId = seedBank(admin);
        long first = seedQuestion(admin);
        long second = seedQuestion(admin);
        assertThat(addBatch(cookie, bankId, first).code()).isEqualTo(200);
        read(bankId, true)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.questionPageVO.current").value(1))
            .andExpect(jsonPath("$.data.questionPageVO.records[0].id").value(Long.toString(first)));
        read(bankId, false)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.questionPageVO").doesNotExist());

        assertThat(addBatch(cookie, bankId, second).code()).isEqualTo(200);
        read(bankId, true)
            .andExpect(jsonPath("$.data.questionPageVO.total").value(2));
        assertThat(removeBatch(cookie, bankId, first).code()).isEqualTo(200);
        read(bankId, true)
            .andExpect(jsonPath("$.data.questionPageVO.total").value(1))
            .andExpect(jsonPath("$.data.questionPageVO.records[0].id").value(Long.toString(second)));
    }

    @Test
    void editAndDeleteAreVisibleOnNextRead() throws Exception {
        User admin = insertAdmin();
        Cookie cookie = login(admin);
        long bankId = seedBank(admin);
        read(bankId, false).andExpect(status().isOk());

        edit(cookie, bankId).andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
        read(bankId, false).andExpect(jsonPath("$.data.description").value("更新后的简介"));

        assertThat(deleteBank(cookie, bankId).code()).isEqualTo(200);
        clearInvocations(questionBankMapperSpy);
        assertThat(getBankDetail(bankId)).isEqualTo(new Outcome(400, 400, "题库不存在"));
        assertThat(getBankDetail(bankId)).isEqualTo(new Outcome(400, 400, "题库不存在"));
        verify(questionBankMapperSpy, times(1)).selectById(bankId);
    }

    @Test
    void cannotDeleteBankWithQuestionsAndItsDetailRemainsCached() throws Exception {
        User admin = insertAdmin();
        Cookie cookie = login(admin);
        long bankId = seedBank(admin);
        assertThat(addBatch(cookie, bankId, seedQuestion(admin)).code()).isEqualTo(200);
        read(bankId, false).andExpect(status().isOk());

        assertThat(deleteBank(cookie, bankId))
            .isEqualTo(new Outcome(400, 400, "题库中有题目不允许删除题库"));
        clearInvocations(questionBankMapperSpy);
        read(bankId, false).andExpect(status().isOk());
        verifyNoInteractions(questionBankMapperSpy);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void rolledBackWriteKeepsTheCachedDetail(boolean delete) throws Exception {
        User admin = insertAdmin();
        Cookie cookie = login(admin);
        long bankId = seedBank(admin);
        read(bankId, false).andExpect(status().isOk());

        new TransactionTemplate(transactionManager).executeWithoutResult(transaction -> {
            try {
                if (delete) {
                    assertThat(deleteBank(cookie, bankId).code()).isEqualTo(200);
                } else {
                    edit(cookie, bankId).andExpect(status().isOk());
                }
            } catch (Exception e) {
                throw new AssertionError(e);
            }
            transaction.setRollbackOnly();
        });

        clearInvocations(questionBankMapperSpy);
        read(bankId, false)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.data.description").value("desc"));
        verifyNoInteractions(questionBankMapperSpy);
    }

    @Test
    void secondRequestGets429WhileTheFirstLoadIsBlocked() throws Exception {
        QuestionBank bank = new QuestionBank();
        bank.setId(Long.MAX_VALUE - 1);
        bank.setTitle("阻塞查询的题库");
        long bankId = bank.getId();
        CountDownLatch queryStarted = new CountDownLatch(1);
        CountDownLatch resumeQuery = new CountDownLatch(1);
        doAnswer(invocation -> {
            queryStarted.countDown();
            assertThat(resumeQuery.await(8, TimeUnit.SECONDS)).isTrue();
            return bank;
        }).when(questionBankMapperSpy).selectById(bankId);

        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            Future<Outcome> first = worker.submit(() -> getBankDetail(bankId));
            assertThat(queryStarted.await(5, TimeUnit.SECONDS)).isTrue();
            read(bankId, false)
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value(429));
            resumeQuery.countDown();
            assertThat(first.get(5, TimeUnit.SECONDS).code()).isEqualTo(200);
            verify(questionBankMapperSpy, times(1)).selectById(bankId);
        } finally {
            resumeQuery.countDown();
            worker.shutdownNow();
        }
    }

    private ResultActions read(long bankId, boolean includeQuestions) throws Exception {
        return mockMvc.perform(get("/question-banks/{id}", bankId)
            .param("needQueryQuestionList", Boolean.toString(includeQuestions)));
    }

    private ResultActions edit(Cookie cookie, long bankId) throws Exception {
        return mockMvc.perform(put("/question-banks/admin")
            .cookie(cookie)
            .contentType(MediaType.APPLICATION_JSON)
            .content("""
                {"id":"%d","description":"更新后的简介"}
                """.formatted(bankId)));
    }
}
