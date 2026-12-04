package com.coco8talk.dawnward.interaction;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.coco8talk.dawnward.AbstractIntegrationTest;
import com.coco8talk.dawnward.interaction.model.entity.UserFavourite;
import com.coco8talk.dawnward.interaction.mapper.UserFavouriteMapper;
import com.coco8talk.dawnward.interaction.model.entity.UserThumb;
import com.coco8talk.dawnward.interaction.mapper.UserThumbMapper;
import com.coco8talk.dawnward.question.model.entity.Question;
import com.coco8talk.dawnward.question.mapper.QuestionMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 点赞、收藏（含取消）提交后失效题目详情缓存：先预热详情缓存，再走 HTTP 变更计数，
 * 下一次读取详情必须看到新计数，并用 mapper 断言数据库最终状态。
 *
 * <p>错误响应同时断言 HTTP 状态码与 {@code ApiResponse.code}。每个用例使用唯一题目与账号，并在结束时清理其缓存键。
 */
@AutoConfigureMockMvc
class InteractionCountCacheInvalidationTest extends AbstractIntegrationTest {

    private static final String USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";
    private static final String SA_TOKEN_NAME = "dawnward";
    private static final int APPROVED = 1;

    @Autowired
    MockMvc mockMvc;
    @MockitoSpyBean
    QuestionMapper questionMapper;
    @Autowired
    UserThumbMapper userThumbMapper;
    @Autowired
    UserFavouriteMapper userFavouriteMapper;
    @MockitoSpyBean
    StringRedisTemplate redis;

    private final List<Long> seededQuestionIds = new ArrayList<>();

    @AfterEach
    void evictSeededKeys() {
        for (Long id : seededQuestionIds) {
            redis.delete(List.of(detailKey(id), "dawnward:question:view:delta:" + id));
        }
    }

    @Test
    void thumbAndUnThumb_afterCacheWarm_nextDetailReadShowsNewCount() throws Exception {
        Cookie cookie = registerAndLogin();
        Long id = seedApprovedQuestion();
        readDetail(id).andExpect(status().isOk()).andExpect(jsonPath("$.data.thumbNum").value(0));

        send(post("/thumbs/questions/{id}", id.toString()), cookie)
            .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));

        readDetail(id).andExpect(status().isOk()).andExpect(jsonPath("$.data.thumbNum").value(1));
        assertThat(questionMapper.selectById(id).getThumbNum()).isEqualTo(1);
        assertThat(userThumbMapper.selectCount(new LambdaQueryWrapper<UserThumb>()
            .eq(UserThumb::getQuestionId, id))).isEqualTo(1L);

        send(delete("/thumbs/questions/{id}", id.toString()), cookie)
            .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));

        readDetail(id).andExpect(status().isOk()).andExpect(jsonPath("$.data.thumbNum").value(0));
        assertThat(questionMapper.selectById(id).getThumbNum()).isZero();
        assertThat(userThumbMapper.selectCount(new LambdaQueryWrapper<UserThumb>()
            .eq(UserThumb::getQuestionId, id))).isZero();
    }

    @Test
    void committedThumbDiscardsAnInFlightDetailLoad() throws Exception {
        Cookie cookie = registerAndLogin();
        Long id = seedApprovedQuestion();
        var selected = new CountDownLatch(1);
        var resume = new CountDownLatch(1);
        var firstSelect = new AtomicBoolean(true);
        var mapperDelegate = mockingDetails(questionMapper).getMockCreationSettings().getDefaultAnswer();
        doAnswer(invocation -> {
            Object detail = mapperDelegate.answer(invocation);
            if (firstSelect.getAndSet(false)) {
                selected.countDown();
                assertThat(resume.await(5, TimeUnit.SECONDS)).isTrue();
            }
            return detail;
        }).when(questionMapper).selectById(id);

        var worker = Executors.newSingleThreadExecutor();
        try {
            var paused = worker.submit(() -> readDetail(id).andExpect(status().isOk()));
            assertThat(selected.await(5, TimeUnit.SECONDS)).isTrue();
            send(post("/thumbs/questions/{id}", id.toString()), cookie)
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
            resume.countDown();
            paused.get(5, TimeUnit.SECONDS);

            readDetail(id).andExpect(status().isOk()).andExpect(jsonPath("$.data.thumbNum").value(1));
        } finally {
            resume.countDown();
            worker.shutdownNow();
        }
    }

    @Test
    void favouriteAndUnFavourite_afterCacheWarm_nextDetailReadShowsNewCount() throws Exception {
        Cookie cookie = registerAndLogin();
        Long id = seedApprovedQuestion();
        readDetail(id).andExpect(status().isOk()).andExpect(jsonPath("$.data.favourNum").value(0));

        send(post("/favourites/questions/{id}", id.toString()), cookie)
            .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));

        readDetail(id).andExpect(status().isOk()).andExpect(jsonPath("$.data.favourNum").value(1));
        assertThat(questionMapper.selectById(id).getFavourNum()).isEqualTo(1);
        assertThat(userFavouriteMapper.selectCount(new LambdaQueryWrapper<UserFavourite>()
            .eq(UserFavourite::getQuestionId, id))).isEqualTo(1L);

        send(delete("/favourites/questions/{id}", id.toString()), cookie)
            .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));

        readDetail(id).andExpect(status().isOk()).andExpect(jsonPath("$.data.favourNum").value(0));
        assertThat(questionMapper.selectById(id).getFavourNum()).isZero();
        assertThat(userFavouriteMapper.selectCount(new LambdaQueryWrapper<UserFavourite>()
            .eq(UserFavourite::getQuestionId, id))).isZero();
    }

    @Test
    void duplicateThumb_returns409_andCachedCountStaysCorrect() throws Exception {
        Cookie cookie = registerAndLogin();
        Long id = seedApprovedQuestion();
        send(post("/thumbs/questions/{id}", id.toString()), cookie).andExpect(status().isOk());
        readDetail(id).andExpect(jsonPath("$.data.thumbNum").value(1));

        clearInvocations(questionMapper);
        send(post("/thumbs/questions/{id}", id.toString()), cookie)
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(409));

        readDetail(id).andExpect(status().isOk()).andExpect(jsonPath("$.data.thumbNum").value(1));
        verify(questionMapper).selectById(id);
        assertThat(questionMapper.selectById(id).getThumbNum()).isEqualTo(1);
        assertThat(userThumbMapper.selectCount(new LambdaQueryWrapper<UserThumb>()
            .eq(UserThumb::getQuestionId, id))).isEqualTo(1L);
    }

    @Test
    void cancellingAbsentThumbReturns400AndKeepsCachedDetail() throws Exception {
        Cookie cookie = registerAndLogin();
        Long id = seedApprovedQuestion();
        readDetail(id).andExpect(status().isOk()).andExpect(jsonPath("$.data.thumbNum").value(0));
        clearInvocations(questionMapper);

        send(delete("/thumbs/questions/{id}", id.toString()), cookie)
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(400));

        readDetail(id).andExpect(status().isOk()).andExpect(jsonPath("$.data.thumbNum").value(0));
        verify(questionMapper).selectById(id);
    }

    @Test
    void zeroRowsUpdatedKeepsCachedDetail() throws Exception {
        Cookie cookie = registerAndLogin();
        Long id = seedApprovedQuestion();
        readDetail(id).andExpect(status().isOk()).andExpect(jsonPath("$.data.thumbNum").value(0));
        clearInvocations(questionMapper);
        doReturn(0).when(questionMapper).incrementThumbNum(id, 1);

        send(post("/thumbs/questions/{id}", id.toString()), cookie)
            .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));

        readDetail(id).andExpect(status().isOk()).andExpect(jsonPath("$.data.thumbNum").value(0));
        // 点赞操作会检查题目是否存在，下一次详情读取应继续命中缓存。
        verify(questionMapper).selectById(id);
    }

    @Test
    void cacheDeletionFailureDoesNotReportCommittedThumbAsFailed() throws Exception {
        Cookie cookie = registerAndLogin();
        Long id = seedApprovedQuestion();
        readDetail(id).andExpect(status().isOk()).andExpect(jsonPath("$.data.thumbNum").value(0));
        doThrow(new DataAccessResourceFailureException("detail deletion failed")).when(redis).delete(detailKey(id));

        send(post("/thumbs/questions/{id}", id.toString()), cookie)
            .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(200));
        send(post("/thumbs/questions/{id}", id.toString()), cookie)
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(409));
        doCallRealMethod().when(redis).delete(detailKey(id));
        redis.delete(detailKey(id));
        readDetail(id).andExpect(status().isOk()).andExpect(jsonPath("$.data.thumbNum").value(1));
    }

    private String detailKey(long id) {
        return "dawnward:cache:question:detail:" + id;
    }

    private ResultActions readDetail(Long id) throws Exception {
        return mockMvc.perform(get("/questions/{id}", id.toString()));
    }

    private ResultActions send(MockHttpServletRequestBuilder request, Cookie cookie) throws Exception {
        return mockMvc.perform(request.cookie(cookie).header(HttpHeaders.USER_AGENT, USER_AGENT));
    }

    private Cookie registerAndLogin() throws Exception {
        String account = "u" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        mockMvc.perform(post("/user/register")
                .header(HttpHeaders.USER_AGENT, USER_AGENT)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"userAccount":"%s","userPassword":"Passw0rd!","checkPassword":"Passw0rd!"}
                    """.formatted(account)))
            .andExpect(status().isOk());
        MvcResult loggedIn = mockMvc.perform(post("/user/login")
                .header(HttpHeaders.USER_AGENT, USER_AGENT)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"userAccount":"%s","userPassword":"Passw0rd!"}
                    """.formatted(account)))
            .andExpect(status().isOk())
            .andReturn();
        Cookie cookie = loggedIn.getResponse().getCookie(SA_TOKEN_NAME);
        assertThat(cookie).as("登录应下发 Sa-Token cookie").isNotNull();
        return cookie;
    }

    private Long seedApprovedQuestion() {
        Question question = new Question();
        question.setTitle("count-inval-" + UUID.randomUUID());
        question.setContent("content");
        question.setAnswer("answer");
        question.setCreateUserId(1L);
        question.setTags(List.of("count"));
        question.setDifficulty(1);
        question.setViewNum(0);
        question.setThumbNum(0);
        question.setFavourNum(0);
        question.setNeedVip(0);
        question.setReviewStatus(APPROVED);
        questionMapper.insert(question);
        seededQuestionIds.add(question.getId());
        return question.getId();
    }
}
