package com.coco8talk.dawnward.interaction;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.coco8talk.dawnward.AbstractIntegrationTest;
import com.coco8talk.dawnward.interaction.internal.persistence.UserFavourite;
import com.coco8talk.dawnward.interaction.internal.persistence.UserFavouriteMapper;
import com.coco8talk.dawnward.interaction.internal.persistence.UserThumb;
import com.coco8talk.dawnward.interaction.internal.persistence.UserThumbMapper;
import com.coco8talk.dawnward.question.internal.persistence.Question;
import com.coco8talk.dawnward.question.internal.persistence.QuestionMapper;
import com.coco8talk.dawnward.common.cache.MultiLevelCache;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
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
    @Autowired
    QuestionMapper questionMapper;
    @Autowired
    UserThumbMapper userThumbMapper;
    @Autowired
    UserFavouriteMapper userFavouriteMapper;
    @Autowired
    MultiLevelCache questionDetailCache;

    private final List<Long> seededQuestionIds = new ArrayList<>();

    @AfterEach
    void evictSeededKeys() {
        seededQuestionIds.forEach(id -> questionDetailCache.evict(detailKey(id)));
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

        send(post("/thumbs/questions/{id}", id.toString()), cookie)
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(409));

        readDetail(id).andExpect(status().isOk()).andExpect(jsonPath("$.data.thumbNum").value(1));
        assertThat(questionMapper.selectById(id).getThumbNum()).isEqualTo(1);
        assertThat(userThumbMapper.selectCount(new LambdaQueryWrapper<UserThumb>()
            .eq(UserThumb::getQuestionId, id))).isEqualTo(1L);
    }

    // ========== helpers ==========

    private static String detailKey(Long id) {
        return "question:detail:" + id;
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
